"""Recreated private-call identity and idempotent signaling, synthetic users."""
import json,re
from datetime import timedelta
from django.test import TestCase,override_settings
from django.utils import timezone
from . import tests as fixtures
from .models import BenefitGrant,Profile,CallSignal,Wallet

@override_settings(SECURE_SSL_REDIRECT=False)
class PrivateCallRecoveryTests(TestCase):
    setUp=fixtures.InternalCallingTests.setUp
    call=fixtures.InternalCallingTests.call
    create=fixtures.InternalCallingTests.create
    room_token=fixtures.InternalCallingTests.room_token

    def test_entitled_peer_frame_and_role_only_for_participants(self):
        BenefitGrant.objects.create(user=self.callee,actor=self.callee,kind='frame',value=150,
            expires_at=timezone.now()+timedelta(days=1))
        Profile.objects.filter(user=self.callee).update(selected_frame=150)
        call_id=self.create('video')
        detail=self.call(f'/api/calls/{call_id}').json()
        self.assertTrue(detail['own_caller'])
        self.assertEqual(detail['callee_frame'],150)
        self.assertFalse(self.call(f'/api/calls/{call_id}',token=self.callee_token).json()['own_caller'])
        self.assertEqual(self.call(f'/api/calls/{call_id}',token=self.stranger_token).status_code,404)
        ticket=self.call(f'/api/calls/{call_id}/ticket',{}).json()
        page=self.client.post(f'/api/calls/{call_id}/room',{'ticket':ticket['ticket']})
        config=json.loads(re.search(r'<script id="config" type="application/json">(.*?)</script>',page.content.decode(),re.S).group(1))
        self.assertEqual(config['peerFrame'],150)
        self.assertEqual(config['status'],'ringing')
        BenefitGrant.objects.filter(user=self.callee).update(expires_at=timezone.now()-timedelta(seconds=1))
        self.assertEqual(self.call(f'/api/calls/{call_id}').json()['callee_frame'],0)

    def test_exact_ice_retransmit_is_not_stored_twice(self):
        call_id=self.create()
        self.call(f'/api/calls/{call_id}',{'action':'accept'},self.callee_token)
        token=self.room_token(call_id,self.caller_token)
        path=f'/api/calls/{call_id}/signal'
        body={'kind':'ice','data':{'candidate':'synthetic-candidate','sdpMid':'0','sdpMLineIndex':0,'revision':0}}
        codes=[self.client.post(path,json.dumps(body),content_type='application/json',HTTP_X_CALL_TOKEN=token).status_code for _ in range(2)]
        self.assertEqual(codes,[201,200])
        self.assertEqual(CallSignal.objects.filter(kind='ice').count(),1)
        self.assertEqual(Wallet.objects.get(user=self.caller).balance_cents,0)
