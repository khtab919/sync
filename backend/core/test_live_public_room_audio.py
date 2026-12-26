"""Schema-neutral production music rollout. Synthetic accounts and provider facts only."""
import os
from datetime import timedelta
from unittest.mock import patch
import jwt
from django.test import TestCase,override_settings
from django.utils import timezone
from . import live,test_live as fixtures
from .models import LiveAdmission,LiveBroadcast,LiveSeat,FinancialOperation,Wallet

@override_settings(SECURE_SSL_REDIRECT=False)
class PublicRoomAudioTests(TestCase):
    setUp=fixtures.LiveBroadcastTests.setUp
    request=fixtures.LiveBroadcastTests.request
    join=fixtures.LiveBroadcastTests.join

    def room(self,paid=False):
        r=self.request('/api/live',{'title':'Synthetic audio fixture','mode':'audio',
            'private':paid,'price_cents':100,'minimum_seconds':30,'max_viewers':8,'max_speakers':9})
        self.assertEqual(r.status_code,201,r.content)
        row=LiveBroadcast.objects.get(pk=r.json()['id'])
        self.assertEqual(self.join(row,self.owner).status_code,200)
        self.parts=[{'identity':'host-'+str(self.owner.pk),
                     'tracks':[{'type':'AUDIO','source':'MICROPHONE','muted':False}]}]
        live.synchronize(row,True)
        return row

    def token(self,row,user):
        a=LiveAdmission.objects.select_related('broadcast','session','user','operation').get(broadcast=row,user=user)
        return live.join_token(a,a.session)

    def sources(self,row,user):
        return jwt.decode(self.token(row,user),os.environ['LIVEKIT_API_SECRET'],algorithms=['HS256'])['video']['canPublishSources']

    def authorize(self,token):
        return self.client.get('/api/live/authorize',HTTP_X_FORWARDED_URI='/rtc?access_token='+token).status_code

    def tick(self,row,seconds=10):
        LiveBroadcast.objects.filter(pk=row.pk).update(last_checked_at=timezone.now()-timedelta(seconds=seconds))
        row.refresh_from_db();live.synchronize(row,True);row.refresh_from_db()

    def join_viewer(self,row):
        self.assertEqual(self.join(row,self.viewer).status_code,200)
        a=LiveAdmission.objects.get(broadcast=row,user=self.viewer)
        self.parts.append({'identity':str(a.pk),'tracks':[]})
        live.synchronize(row,True)
        return a

    def test_default_off_public_owner_only_on_and_gateway_revocation(self):
        with patch.dict(os.environ,{'LAYALI_ROOM_AUDIO_ENABLED':'0'}):
            row=self.room()
            self.assertEqual(self.sources(row,self.owner),['microphone'])
            self.assertFalse(self.join(row,self.owner).json()['room_audio_enabled'])
            self.assertEqual(self.join(row,self.viewer).status_code,200)
        with patch.dict(os.environ,{'LAYALI_ROOM_AUDIO_ENABLED':'1'}):
            self.assertEqual(self.sources(row,self.owner),['microphone','screen_share_audio'])
            self.assertEqual(self.sources(row,self.viewer),[])
            viewer=LiveAdmission.objects.get(broadcast=row,user=self.viewer)
            LiveSeat.objects.create(admission=viewer,status='approved',mode='audio',seat_number=1)
            self.assertEqual(self.sources(row,self.viewer),['microphone'])
            self.assertFalse(self.join(row,self.viewer).json()['room_audio_enabled'])
            admitted=self.join(row,self.owner).json()
            self.assertTrue(admitted['room_audio_enabled'])
            page=self.client.post(f'/api/live/{row.pk}/room',{'ticket':admitted['ticket']})
            self.assertContains(page,'"roomAudioEnabled": true')
            token=self.token(row,self.owner)
            self.assertEqual(self.authorize(token),204)
        with patch.dict(os.environ,{'LAYALI_ROOM_AUDIO_ENABLED':'0'}):
            self.assertEqual(self.authorize(token),403)

    def test_owner_music_availability_reason_does_not_grant_source(self):
        from .live_stage import snapshot
        with patch.dict(os.environ,{'LAYALI_ROOM_AUDIO_ENABLED':'0'}):
            row=self.room()
            self.assertEqual(snapshot(row,self.owner)['room_audio_status'],'disabled')
            self.assertNotIn('screen_share_audio',self.sources(row,self.owner))
        with patch.dict(os.environ,{'LAYALI_ROOM_AUDIO_ENABLED':'1'}):
            self.assertEqual(snapshot(row,self.owner)['room_audio_status'],'ready')
            self.join(row,self.viewer)
            self.assertEqual(snapshot(row,self.viewer)['room_audio_status'],'unavailable')
            self.assertNotIn('screen_share_audio',self.sources(row,self.viewer))
            admitted=self.join(row,self.owner).json()
            page=self.client.post(f'/api/live/{row.pk}/room',{'ticket':admitted['ticket']})
            self.assertContains(page,'"roomAudioStatus": "ready"')
            row.password_hash='synthetic-lock'
            row.save(update_fields=['password_hash'])
            self.assertEqual(snapshot(row,self.owner)['room_audio_status'],'free_public_required')
            self.assertNotIn('screen_share_audio',self.sources(row,self.owner))
            row.password_hash=''
            row.save(update_fields=['password_hash'])
            LiveAdmission.objects.filter(broadcast=row,user=self.owner).update(forced_mic_mute=True)
            self.assertEqual(snapshot(row,self.owner)['room_audio_status'],'moderation')
            self.assertNotIn('screen_share_audio',self.sources(row,self.owner))

    def test_paid_locked_invited_video_and_forced_mute_never_get_music(self):
        with patch.dict(os.environ,{'LAYALI_ROOM_AUDIO_ENABLED':'1'}):
            row=self.room()
            token=self.token(row,self.owner)
            for field,value,expected in [('private',True,['microphone']),
                    ('invite_only',True,['microphone']),('password_hash','synthetic-lock',['microphone']),
                    ('mode','video',['microphone','camera'])]:
                with self.subTest(field=field):
                    original=getattr(row,field)
                    setattr(row,field,value);row.save(update_fields=[field])
                    self.assertEqual(self.sources(row,self.owner),expected)
                    self.assertEqual(self.authorize(token),403,'stale grant must not be accepted')
                    self.assertFalse(self.join(row,self.owner).json()['room_audio_enabled'])
                    setattr(row,field,original);row.save(update_fields=[field])
            LiveAdmission.objects.filter(broadcast=row,user=self.owner).update(forced_mic_mute=True)
            self.assertEqual(self.sources(row,self.owner),[])
            self.assertEqual(self.authorize(token),403)

    def test_paid_music_only_or_mixed_unauthorized_never_bills_and_refunds(self):
        with patch.dict(os.environ,{'LAYALI_ROOM_AUDIO_ENABLED':'1'}):
            row=self.room(True);a=self.join_viewer(row)
            self.assertEqual(self.sources(row,self.owner),['microphone'])
            self.parts[0]['tracks']=[{'type':'AUDIO','source':'SCREEN_SHARE_AUDIO','muted':False}]
            for _ in range(3):self.tick(row)
            self.parts[0]['tracks'].append({'type':'AUDIO','source':'MICROPHONE','muted':False})
            self.tick(row)
            a.refresh_from_db();self.assertEqual(a.watched_seconds,0)
            self.assertEqual(FinancialOperation.objects.get(kind='live_entry').status,'held')
            self.assertEqual(row.status,'reconnecting')
            self.assertTrue(any(c.args[0]=='RemoveParticipant' and c.args[1]['identity']=='host-'+str(self.owner.pk)
                                for c in self.mock.call_args_list))
            live.close(row);self.assertEqual(FinancialOperation.objects.get(kind='live_entry').status,'refunded')
            self.assertEqual(Wallet.objects.get(user=self.viewer).balance_cents,1000)
            self.assertEqual(Wallet.objects.get(user=self.owner).balance_cents,0)

    def test_legacy_paid_mic_policy_preserved_when_music_off_and_on(self):
        # Exact existing paid settlement formula, no additional marker or schema.
        for flag in ('0','1'):
            with self.subTest(flag=flag),patch.dict(os.environ,{'LAYALI_ROOM_AUDIO_ENABLED':flag}):
                row=self.room(True);a=self.join_viewer(row)
                for _ in range(3):self.tick(row)
                a.refresh_from_db();self.assertEqual(a.watched_seconds,30)
                op=FinancialOperation.objects.get(pk=a.operation_id)
                self.assertEqual((op.status,op.creator_cents,op.platform_cents),('settled',80,20))
                live.close(row)

    def test_free_music_keeps_room_active_and_never_creates_payment(self):
        with patch.dict(os.environ,{'LAYALI_ROOM_AUDIO_ENABLED':'1'}):
            row=self.room();a=self.join_viewer(row)
            self.parts[0]['tracks']=[{'type':'AUDIO','source':'MICROPHONE','muted':True},
                                    {'type':'AUDIO','source':'SCREEN_SHARE_AUDIO','muted':False}]
            for _ in range(4):self.tick(row)
            a.refresh_from_db();self.assertEqual(a.watched_seconds,0)
            self.assertEqual(row.status,'active')
            self.assertFalse(FinancialOperation.objects.filter(kind='live_entry').exists())
            self.parts[0]['tracks'].append({'type':'AUDIO','source':'MICROPHONE','muted':False})
            self.tick(row);a.refresh_from_db();self.assertEqual(a.watched_seconds,10)

    def test_revoke_existing_host_and_approved_guest_source(self):
        with patch.dict(os.environ,{'LAYALI_ROOM_AUDIO_ENABLED':'1'}):
            row=self.room();a=self.join_viewer(row)
            LiveSeat.objects.create(admission=a,status='approved',mode='audio',seat_number=1)
            self.parts[1]['tracks']=[{'type':'AUDIO','source':'4','muted':False}]
            live.synchronize(row,True);a.refresh_from_db();self.assertFalse(a.connected)
            self.assertTrue(any(c.args[0]=='RemoveParticipant' and c.args[1]['identity']==str(a.pk)
                                for c in self.mock.call_args_list))
            self.parts=self.parts[:1];self.parts[0]['tracks']=[{'type':'AUDIO','source':'SCREEN_SHARE_AUDIO','muted':False}]
            live.synchronize(row,True);row.refresh_from_db();self.assertEqual(row.status,'active')
        with patch.dict(os.environ,{'LAYALI_ROOM_AUDIO_ENABLED':'0'}):
            live.synchronize(row,True);row.refresh_from_db();self.assertEqual(row.status,'reconnecting')
            self.assertTrue(any(c.args[0]=='RemoveParticipant' and c.args[1]['identity']=='host-'+str(self.owner.pk)
                                for c in self.mock.call_args_list))

    def test_revalidate_locked_room_state_after_provider_observation(self):
        with patch.dict(os.environ,{'LAYALI_ROOM_AUDIO_ENABLED':'1'}):
            row=self.room();self.parts[0]['tracks']=[{'type':'AUDIO','source':'SCREEN_SHARE_AUDIO','muted':False}]
            # A stale caller has the old open-room object while DB state has changed.
            LiveBroadcast.objects.filter(pk=row.pk).update(password_hash='synthetic-lock')
            self.assertEqual(row.password_hash,'')
            live.synchronize(row,True);row.refresh_from_db()
            self.assertEqual(row.status,'reconnecting')
            self.assertTrue(any(c.args[0]=='RemoveParticipant' and c.args[1]['identity']=='host-'+str(self.owner.pk)
                                for c in self.mock.call_args_list))
