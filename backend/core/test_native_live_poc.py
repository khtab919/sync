"""Synthetic tests for the same session-bound live-room ticket negotiation."""
import os
from unittest.mock import patch
import jwt
from django.test import TestCase,override_settings
from . import test_live as fixtures
from .models import LiveRoomTicket,LiveAdmission,LiveSeat,FinancialOperation

@override_settings(SECURE_SSL_REDIRECT=False)
class NativeLivePocTests(TestCase):
    setUp=fixtures.LiveBroadcastTests.setUp
    request=fixtures.LiveBroadcastTests.request
    create=fixtures.LiveBroadcastTests.create
    join=fixtures.LiveBroadcastTests.join

    def exchange(self,row,ticket,user=None):
        headers={'HTTP_AUTHORIZATION':'Bearer '+self.tokens[user.pk]} if user else {}
        return self.client.post(f'/api/live/{row.pk}/room',{'ticket':ticket,'transport':'native'},**headers)

    def test_disabled_before_consuming_ticket_webview_unchanged(self):
        with patch.dict(os.environ,{'LAYALI_NATIVE_LIVE_POC':'0'}):
            row=self.create()
            ticket=self.join(row,self.owner).json()['ticket']
            self.assertEqual(self.exchange(row,ticket,self.owner).status_code,409)
            ordinary=self.client.post(f'/api/live/{row.pk}/room',{'ticket':ticket})
            self.assertEqual(ordinary.status_code,200)
            self.assertContains(ordinary,'id="config"')

    def test_exact_bearer_and_single_use_host_token(self):
        with patch.dict(os.environ,{'LAYALI_NATIVE_LIVE_POC':'1'}):
            row=self.create()
            ticket=self.join(row,self.owner).json()['ticket']
            self.assertEqual(self.exchange(row,ticket).status_code,401)
            self.assertEqual(self.exchange(row,ticket,self.viewer).status_code,403)
            response=self.exchange(row,ticket,self.owner)
            self.assertEqual(response.status_code,200,response.content)
            data=response.json()
            self.assertEqual(data['id'],str(row.pk))
            self.assertEqual(data['transport'],'native')
            self.assertEqual(data['user_id'],self.owner.pk)
            self.assertTrue(data['owner'])
            self.assertIn('microphone',data['publish_sources'])
            self.assertIn('camera',data['publish_sources'])
            self.assertEqual(response['Cache-Control'],'no-store')
            self.assertEqual(self.exchange(row,ticket,self.owner).status_code,403)
            decoded=jwt.decode(data['token'],os.environ['LIVEKIT_API_SECRET'],algorithms=['HS256'])
            self.assertEqual(decoded['video']['room'],'live-'+str(row.pk))
            self.assertFalse(decoded['video']['canPublishData'])
            self.assertFalse(decoded['video']['canUpdateOwnMetadata'])
            self.assertEqual(self.client.get('/api/live/authorize',HTTP_X_FORWARDED_URI='/rtc?access_token='+data['token']).status_code,204)

    def test_viewer_grant_and_approved_audio_seat_never_amount_change(self):
        with patch.dict(os.environ,{'LAYALI_NATIVE_LIVE_POC':'1'}):
            row=self.create(True)
            row.max_speakers=3;row.save()
            admitted=self.join(row,self.viewer)
            self.assertEqual(admitted.status_code,200)
            ticket=admitted.json()['ticket']
            operations=FinancialOperation.objects.count()
            response=self.exchange(row,ticket,self.viewer)
            self.assertEqual(response.status_code,200,response.content)
            data=response.json()
            self.assertFalse(data['owner'])
            self.assertFalse(data['can_publish'])
            self.assertEqual(data['publish_sources'],[])
            claims=jwt.decode(data['token'],os.environ['LIVEKIT_API_SECRET'],algorithms=['HS256'])
            self.assertFalse(claims['video']['canPublish'])
            self.assertEqual(FinancialOperation.objects.count(),operations)
            admission=LiveAdmission.objects.get(broadcast=row,user=self.viewer)
            LiveSeat.objects.create(admission=admission,mode='audio',status='approved',seat_number=2)
            ticket=self.join(row,self.viewer).json()['ticket']
            response=self.exchange(row,ticket,self.viewer)
            self.assertEqual(response.status_code,200,response.content)
            self.assertEqual(response.json()['publish_sources'],['microphone'])
            self.assertEqual(FinancialOperation.objects.count(),operations)

    def test_invalid_native_origin_does_not_consume_ticket(self):
        with patch.dict(os.environ,{'LAYALI_NATIVE_LIVE_POC':'1'}):
            row=self.create();ticket=self.join(row,self.owner).json()['ticket']
            with patch.dict(os.environ,{'LIVEKIT_PUBLIC_URL':'http://example.invalid'}):
                self.assertEqual(self.exchange(row,ticket,self.owner).status_code,503)
            self.assertEqual(self.exchange(row,ticket,self.owner).status_code,200)

    def test_native_audio_owner_receives_only_current_sources(self):
        with patch.dict(os.environ,{'LAYALI_NATIVE_LIVE_POC':'1','LAYALI_ROOM_AUDIO_ENABLED':'1'}):
            row=self.create();row.mode='audio';row.save(update_fields=['mode'])
            self.parts[0]['tracks']=[{'type':'AUDIO','source':'MICROPHONE','muted':False}]
            ticket=self.join(row,self.owner).json()['ticket']
            response=self.exchange(row,ticket,self.owner)
            self.assertEqual(response.status_code,200,response.content)
            self.assertEqual(response.json()['publish_sources'],['microphone','screen_share_audio'])
            token=response.json()['token']
            with patch.dict(os.environ,{'LAYALI_ROOM_AUDIO_ENABLED':'0'}):
                self.assertEqual(self.client.get('/api/live/authorize',HTTP_X_FORWARDED_URI='/rtc?access_token='+token).status_code,403)
