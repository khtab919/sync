"""Synthetic private SFU grants and lifecycle. No production provider or users."""
import json,os,re
from datetime import timedelta
from unittest.mock import patch
import jwt
from django.contrib.auth import get_user_model
from django.core import signing
from django.test import TestCase,override_settings
from django.utils import timezone
from .admin_test_support import issue_token
from .models import InternalCall,Profile,Wallet,SessionToken
from . import calling,private_call_media as media

@override_settings(SECURE_SSL_REDIRECT=False)
class PrivateCallLiveKitTests(TestCase):
    def setUp(self):
        self.users=[get_user_model().objects.create_user('private_sfu_fixture_'+str(i),password='fixture-only-password') for i in range(3)]
        for u in self.users:Profile.objects.create(user=u);Wallet.objects.create(user=u)
        self.tokens=[issue_token(u) for u in self.users]
        self.env=patch.dict(os.environ,{'LAYALI_PRIVATE_CALL_LIVEKIT_ENABLED':'1','LAYALI_TURN_HOST':'','LAYALI_TURN_SECRET':'','LIVEKIT_PUBLIC_URL':'wss://fixture.livekit.example','LIVEKIT_INTERNAL_URL':'https://fixture.livekit.example','LIVEKIT_API_KEY':'fixture-only-key','LIVEKIT_API_SECRET':'fixture-only-secret-long-enough'})
        self.env.start();self.addCleanup(self.env.stop)
        self.provider=patch('core.live.provider',return_value={});self.mock_provider=self.provider.start();self.addCleanup(self.provider.stop)

    def post(self,index,path,payload):
        return self.client.post(path,json.dumps(payload),content_type='application/json',HTTP_AUTHORIZATION='Bearer '+self.tokens[index])

    def create(self,mode='audio'):
        r=self.post(0,'/api/calls',{'peer_id':self.users[1].pk,'mode':mode})
        self.assertEqual(r.status_code,201,r.content);return r.json()['id']

    def control(self,index,id):
        r=self.post(index,f'/api/calls/{id}/ticket',{})
        self.assertEqual(r.status_code,200,r.content)
        page=self.client.post(f'/api/calls/{id}/room',{'ticket':r.json()['ticket']})
        self.assertEqual(page.status_code,200)
        self.assertContains(page,'private-call-livekit.js')
        self.assertNotContains(page,'const queued=[],outgoingIce')
        self.assertIn('wss://fixture.livekit.example',page['Content-Security-Policy'])
        cfg=json.loads(re.search(r'<script id="config" type="application/json">(.*?)</script>',page.content.decode()).group(1))
        self.assertEqual(cfg['transport'],'livekit');self.assertEqual(cfg['iceServers'],[])
        self.assertNotIn('url',cfg);self.assertNotIn('peer',cfg) # only signed control, no SFU grant in page
        return cfg['token']

    def signal(self,id,token,kind=None):
        if kind is None:return self.client.get(f'/api/calls/{id}/signal',HTTP_X_CALL_TOKEN=token)
        return self.client.post(f'/api/calls/{id}/signal',json.dumps({'kind':kind,'data':{}}),content_type='application/json',HTTP_X_CALL_TOKEN=token)

    def test_default_off_and_missing_config_fail_closed(self):
        with patch.dict(os.environ,{'LAYALI_PRIVATE_CALL_LIVEKIT_ENABLED':'0'}):
            self.assertFalse(calling.available())
            r=self.post(0,'/api/calls',{'peer_id':self.users[1].pk,'mode':'audio'})
            self.assertEqual(r.status_code,503);self.assertEqual(r.json()['error'],'calls_setup_required')
        with patch.dict(os.environ,{'LIVEKIT_PUBLIC_URL':'wss://user:pass@fixture.livekit.example'}):
            self.assertFalse(calling.available())
        with patch.dict(os.environ,{'LAYALI_PRIVATE_CALL_LIVEKIT_ENABLED':'0','LAYALI_TURN_HOST':'turn-fixture','LAYALI_TURN_SECRET':'fixture-turn-secret'}):
            self.assertTrue(calling.available()) # unchanged legacy transport

    def test_ringing_and_outsider_denied_then_exact_pair_audio_grants(self):
        id=self.create();a=self.control(0,id)
        self.assertEqual(self.signal(id,a,'media_token').status_code,409)
        self.assertEqual(self.post(1,f'/api/calls/{id}/ticket',{}).status_code,409)
        self.assertEqual(self.post(2,f'/api/calls/{id}/ticket',{}).status_code,404)
        self.mock_provider.assert_not_called()
        self.assertEqual(self.post(1,f'/api/calls/{id}',{'action':'accept'}).status_code,200)
        b=self.control(1,id)
        for index,token in [(0,a),(1,b)]:
            r=self.signal(id,token,'media_token');self.assertEqual(r.status_code,200,r.content)
            grant=r.json();claims=jwt.decode(grant['token'],os.environ['LIVEKIT_API_SECRET'],algorithms=['HS256'])
            self.assertEqual(claims['sub'],media.identity(self.users[index].pk))
            self.assertEqual(grant['peer'],media.identity(self.users[1-index].pk))
            self.assertEqual(claims['video'],{'roomJoin':True,'room':media.room_name(id),'canPublish':True,'canSubscribe':True,'canPublishData':False,'canPublishSources':['microphone']})
            self.assertLessEqual(claims['exp']-claims['iat'],45)
            self.assertEqual(self.client.get('/api/live/authorize',HTTP_X_FORWARDED_URI='/rtc?access_token='+grant['token']).status_code,204)
        self.mock_provider.assert_any_call('CreateRoom',{'name':media.room_name(id),'empty_timeout':30,'departure_timeout':5,'max_participants':2})
        other=SessionToken.objects.get(user=self.users[2])
        forged=signing.dumps({'call':id,'user':self.users[2].pk,'session':other.pk,'transport':'livekit'},salt='internal-call')
        self.assertEqual(self.signal(id,forged,'media_token').status_code,404)

    def test_video_termination_rejects_regrant_and_deletes_room(self):
        id=self.create('video');self.post(1,f'/api/calls/{id}',{'action':'accept'});a=self.control(0,id)
        access=self.signal(id,a,'media_token').json()['token']
        claims=jwt.decode(access,os.environ['LIVEKIT_API_SECRET'],algorithms=['HS256'])
        self.assertEqual(claims['video']['canPublishSources'],['microphone','camera'])
        with self.captureOnCommitCallbacks(execute=True):
            self.assertEqual(self.signal(id,a,'hangup').status_code,200)
        name=media.room_name(id)
        for u in self.users[:2]:self.mock_provider.assert_any_call('RemoveParticipant',{'room':name,'identity':media.identity(u.pk)},name)
        self.mock_provider.assert_any_call('DeleteRoom',{'room':name})
        self.assertNotIn('token',self.signal(id,a,'media_token').json())
        self.assertEqual(self.client.get('/api/live/authorize',HTTP_X_FORWARDED_URI='/rtc?access_token='+access).status_code,403)
        self.assertEqual(InternalCall.objects.get(pk=id).status,'ended')

    def test_accepted_timeout_releases_provider_room(self):
        id=self.create();self.post(1,f'/api/calls/{id}',{'action':'accept'})
        InternalCall.objects.filter(pk=id).update(caller_seen_at=timezone.now()-timedelta(seconds=46))
        with self.captureOnCommitCallbacks(execute=True):calling.expire_calls()
        self.assertEqual(InternalCall.objects.get(pk=id).status,'ended')
        self.mock_provider.assert_any_call('DeleteRoom',{'room':media.room_name(id)})

    def test_reject_ringing_never_creates_or_cleans_provider(self):
        id=self.create();a=self.control(0,id)
        self.assertEqual(self.post(1,f'/api/calls/{id}',{'action':'reject'}).status_code,200)
        self.assertEqual(self.signal(id,a).json()['status'],'rejected')
        self.mock_provider.assert_not_called()

    def test_disable_flag_closes_accepted_session_and_no_new_grant(self):
        id=self.create();self.post(1,f'/api/calls/{id}',{'action':'accept'});a=self.control(0,id)
        with patch.dict(os.environ,{'LAYALI_PRIVATE_CALL_LIVEKIT_ENABLED':'0'}):
            with self.captureOnCommitCallbacks(execute=True):
                self.assertEqual(self.signal(id,a).json()['status'],'ended')
            self.assertNotIn('token',self.signal(id,a,'media_token').json())
        self.mock_provider.assert_any_call('DeleteRoom',{'room':media.room_name(id)})
