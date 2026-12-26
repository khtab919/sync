"""Synthetic server-side incoming-call push tests. Never contacts Firebase."""
import json
from unittest.mock import patch,MagicMock
from datetime import timedelta
from django.contrib.auth import get_user_model
from django.test import TestCase,override_settings
from django.utils import timezone
from .models import InternalCall,PushDelivery,PushDevice,UserBlock
from .push import send_one
from .admin_test_support import issue_token

@override_settings(SECURE_SSL_REDIRECT=False,PASSWORD_HASHERS=['django.contrib.auth.hashers.MD5PasswordHasher'])
class IncomingCallPushTests(TestCase):
    def setUp(self):
        U=get_user_model()
        self.caller=U.objects.create_user('qa-caller',password='synthetic')
        self.callee=U.objects.create_user('qa-callee',password='synthetic')
        self.device=PushDevice.objects.create(user=self.callee,token='synthetic-test-token-callee')
        PushDevice.objects.create(user=self.caller,token='synthetic-test-token-caller')
        self.call=InternalCall.objects.create(caller=self.caller,callee=self.callee,mode='video')
        self.delivery=PushDelivery.objects.get(device=self.device)
        self.env=patch.dict('os.environ',{'FCM_PROJECT_ID':'synthetic-project'});self.env.start();self.addCleanup(self.env.stop)
        self.credentials=MagicMock();self.credentials.token='synthetic-oauth'
        provider=patch('google.auth.default',return_value=(self.credentials,'synthetic-project'));provider.start();self.addCleanup(provider.stop)
        network=patch('core.push.urlopen');self.network=network.start();self.addCleanup(network.stop)

    def test_signal_delivers_only_recipient_reference_mode_and_short_expiry(self):
        self.assertEqual(PushDelivery.objects.count(),1)
        self.assertEqual(self.delivery.target,str(self.call.pk))
        self.assertEqual(self.delivery.recipient_id,self.callee.pk)
        self.assertEqual(self.delivery.category,'calls')
        self.assertTrue(send_one())
        payload=json.loads(self.network.call_args.args[0].data)['message']
        data=payload['data']
        self.assertEqual(set(data),{'category','target','account_id','title','event_id','call_mode','expires_at_ms'})
        self.assertEqual(data['target'],str(self.call.pk))
        self.assertEqual(data['account_id'],str(self.callee.pk))
        self.assertEqual(data['call_mode'],'video')
        self.assertEqual(data['expires_at_ms'],str(int(self.delivery.expires_at.timestamp()*1000)))
        self.assertEqual(payload['android']['priority'],'HIGH')
        self.assertIn(int(payload['android']['ttl'][:-1]),range(1,46))
        self.assertNotIn('notification',payload)
        self.delivery.refresh_from_db();self.assertIsNotNone(self.delivery.sent_at)
        self.assertFalse(send_one());self.assertEqual(self.network.call_count,1)

    def assert_not_sent(self):
        self.assertTrue(send_one())
        self.network.assert_not_called()
        self.delivery.refresh_from_db();self.assertTrue(self.delivery.failed)

    def test_ended_or_accepted_call_is_not_pushed(self):
        InternalCall.objects.filter(pk=self.call.pk).update(status='accepted')
        self.assert_not_sent()

    def test_expired_call_delivery_is_not_pushed(self):
        PushDelivery.objects.filter(pk=self.delivery.pk).update(expires_at=timezone.now()-timedelta(seconds=1))
        self.assert_not_sent()

    def test_block_created_after_ringing_is_honored(self):
        UserBlock.objects.create(user=self.callee,blocked=self.caller)
        self.assert_not_sent()

    def test_inactive_sender_is_not_pushed(self):
        self.caller.is_active=False;self.caller.save(update_fields=['is_active'])
        self.assert_not_sent()

    def test_device_reassigned_is_not_pushed(self):
        self.device.user=self.caller;self.device.save(update_fields=['user'])
        self.assert_not_sent()

    def test_status_rechecked_after_credential_refresh(self):
        self.credentials.refresh.side_effect=lambda *_:InternalCall.objects.filter(pk=self.call.pk).update(status='rejected')
        self.assert_not_sent()

    def test_notification_action_requires_callee_and_still_ringing_in_locked_transaction(self):
        path=f'/api/calls/{self.call.pk}'
        def action(actor,verb):
            return self.client.post(path,json.dumps({'action':verb,'expected_status':'ringing'}),
                content_type='application/json',HTTP_AUTHORIZATION='Bearer '+issue_token(actor))
        self.assertEqual(action(self.caller,'accept').status_code,403)
        accepted=action(self.callee,'accept')
        self.assertEqual(accepted.status_code,200)
        self.assertEqual(accepted.json()['notification_actions_version'],1)
        self.call.refresh_from_db();self.assertEqual(self.call.status,'accepted')
        self.assertEqual(action(self.callee,'reject').status_code,409)
        self.call.refresh_from_db();self.assertEqual(self.call.status,'accepted')
        self.network.assert_not_called()

    def test_unconfigured_project_leaves_outbox_without_network(self):
        with patch.dict('os.environ',{'FCM_PROJECT_ID':''}):
            self.assertFalse(send_one())
        self.network.assert_not_called()
        self.delivery.refresh_from_db();self.assertEqual(self.delivery.attempts,0)
