"""Recreated backend review tests; no actual media transport or payment."""
import json
import os
import re
from datetime import timedelta
from unittest.mock import patch

import jwt
from django.test import TestCase, override_settings
from django.utils import timezone
from . import live, test_live as fixtures
from .models import LiveAdmission, LiveBroadcast, LiveSeat, FinancialOperation, Wallet


@override_settings(SECURE_SSL_REDIRECT=False)
class AudioGrantWatchTests(TestCase):
    setUp=fixtures.LiveBroadcastTests.setUp
    request=fixtures.LiveBroadcastTests.request
    join=fixtures.LiveBroadcastTests.join

    def room(self, paid=False):
        created=self.request('/api/live', {'title':'Synthetic audio fixture','mode':'audio',
            'private':paid,'price_cents':100,'minimum_seconds':30,'max_viewers':8,'max_speakers':9})
        self.assertEqual(created.status_code,201,created.content)
        row=LiveBroadcast.objects.get(pk=created.json()['id'])
        self.join(row,self.owner)
        self.parts=[{'identity':'host-'+str(self.owner.pk),
                     'tracks':[{'type':'AUDIO','source':'MICROPHONE','muted':False}]}]
        live.synchronize(row,True)
        return row

    def token(self,row,user):
        a=LiveAdmission.objects.select_related('broadcast','session','user','operation').get(broadcast=row,user=user)
        return live.join_token(a,a.session)

    def sources(self,row,user):
        return jwt.decode(self.token(row,user),os.environ['LIVEKIT_API_SECRET'],algorithms=['HS256'])['video']['canPublishSources']

    def test_optional_audio_grant_off_and_owner_only_when_on(self):
        with patch.dict(os.environ,{'LAYALI_ROOM_AUDIO_ENABLED':'0'}):
            row=self.room()
            self.join(row,self.viewer)
            self.assertEqual(self.sources(row,self.owner),['microphone'])
        with patch.dict(os.environ,{'LAYALI_ROOM_AUDIO_ENABLED':'1'}):
            self.assertEqual(self.sources(row,self.owner),['microphone','screen_share_audio'])
            self.assertEqual(self.sources(row,self.viewer),[])
            a=LiveAdmission.objects.get(broadcast=row,user=self.viewer)
            LiveSeat.objects.create(admission=a,status='approved',mode='audio',seat_number=1)
            self.assertEqual(self.sources(row,self.viewer),['microphone'])
            admitted=self.join(row,self.owner).json()
            self.assertTrue(admitted['room_audio_enabled'])
            page=self.client.post(f'/api/live/{row.pk}/room',{'ticket':admitted['ticket']})
            self.assertContains(page,'"roomAudioEnabled": true')
            token=self.token(row,self.owner)
            self.assertEqual(self.client.get('/api/live/authorize',HTTP_X_FORWARDED_URI='/rtc?access_token='+token).status_code,204)
        with patch.dict(os.environ,{'LAYALI_ROOM_AUDIO_ENABLED':'0'}):
            self.assertEqual(self.client.get('/api/live/authorize',HTTP_X_FORWARDED_URI='/rtc?access_token='+token).status_code,403)

    def test_no_music_grant_for_video_or_forced_mic_mute(self):
        with patch.dict(os.environ,{'LAYALI_ROOM_AUDIO_ENABLED':'1'}):
            row=self.room()
            LiveAdmission.objects.filter(broadcast=row,user=self.owner).update(forced_mic_mute=True)
            self.assertEqual(self.sources(row,self.owner),[])
            LiveAdmission.objects.filter(broadcast=row,user=self.owner).update(forced_mic_mute=False)
            row.mode='video';row.save(update_fields=['mode'])
            self.assertEqual(self.sources(row,self.owner),['microphone','camera'])

    def tick(self,row,seconds=10):
        LiveBroadcast.objects.filter(pk=row.pk).update(last_checked_at=timezone.now()-timedelta(seconds=seconds))
        row.refresh_from_db();live.synchronize(row,True);row.refresh_from_db()

    def test_music_only_muted_resume_and_blind_interval_do_not_bill(self):
        with patch.dict(os.environ,{'LAYALI_ROOM_AUDIO_ENABLED':'1'}):
            row=self.room(True);self.assertEqual(self.join(row,self.viewer).status_code,200)
            a=LiveAdmission.objects.get(broadcast=row,user=self.viewer)
            self.parts.append({'identity':str(a.pk),'tracks':[]})
            live.synchronize(row,True)
            # A muted but connected host may play music; it is not paid live mic time.
            self.parts[0]['tracks']=[{'type':'AUDIO','source':'MICROPHONE','muted':True},
                                    {'type':'AUDIO','source':'SCREEN_SHARE_AUDIO','muted':False}]
            for _ in range(3):self.tick(row)
            a.refresh_from_db()
            self.assertEqual(row.status,'active');self.assertEqual(a.watched_seconds,0)
            self.assertEqual(FinancialOperation.objects.get(kind='live_entry').status,'held')
            self.parts[0]['tracks']=[{'type':'AUDIO','source':'MICROPHONE','muted':False}]
            self.tick(row);a.refresh_from_db();self.assertEqual(a.watched_seconds,0)
            self.tick(row,30);a.refresh_from_db();self.assertEqual(a.watched_seconds,0)
            for _ in range(3):self.tick(row)
            a.refresh_from_db();self.assertEqual(a.watched_seconds,30)
            op=FinancialOperation.objects.get(kind='live_entry')
            self.assertEqual((op.status,op.creator_cents,op.platform_cents),('settled',80,20))
            self.assertEqual(Wallet.objects.get(user=self.viewer).balance_cents,900)
            self.assertEqual(Wallet.objects.get(user=self.owner).balance_cents,80)

    def test_unknown_source_fails_closed_with_music_enabled_and_refunds_early_end(self):
        with patch.dict(os.environ,{'LAYALI_ROOM_AUDIO_ENABLED':'1'}):
            row=self.room(True);self.join(row,self.viewer)
            a=LiveAdmission.objects.get(broadcast=row,user=self.viewer)
            self.parts.append({'identity':str(a.pk),'tracks':[]})
            live.synchronize(row,True)
            self.parts[0]['tracks']=[{'type':'AUDIO','muted':False}]
            for _ in range(4):self.tick(row)
            a.refresh_from_db();self.assertEqual(a.watched_seconds,0)
            live.close(row)
            self.assertEqual(FinancialOperation.objects.get(kind='live_entry').status,'refunded')
            self.assertEqual(Wallet.objects.get(user=self.viewer).balance_cents,1000)

    def test_active_revoked_room_audio_source_is_removed_without_credit(self):
        with patch.dict(os.environ,{'LAYALI_ROOM_AUDIO_ENABLED':'1'}):
            row=self.room(True);self.join(row,self.viewer)
            a=LiveAdmission.objects.get(broadcast=row,user=self.viewer)
            LiveSeat.objects.create(admission=a,status='approved',mode='audio',seat_number=1)
            self.parts.append({'identity':str(a.pk),'tracks':[{'type':'AUDIO','source':'SCREEN_SHARE_AUDIO','muted':False}]})
            live.synchronize(row,True)
            self.assertTrue(any(c.args[0]=='RemoveParticipant' and c.args[1]['identity']==str(a.pk)
                                for c in self.mock.call_args_list))
            a.refresh_from_db();self.assertFalse(a.connected)
            self.parts=self.parts[:1];self.parts[0]['tracks']=[{'type':'AUDIO','source':'SCREEN_SHARE_AUDIO','muted':False}]
        with patch.dict(os.environ,{'LAYALI_ROOM_AUDIO_ENABLED':'0'}):
            live.synchronize(row,True);row.refresh_from_db()
            self.assertEqual(row.status,'reconnecting')
            self.assertTrue(any(c.args[0]=='RemoveParticipant' and c.args[1]['identity']=='host-'+str(self.owner.pk)
                                for c in self.mock.call_args_list))
            self.assertEqual(FinancialOperation.objects.get(kind='live_entry').status,'held')
