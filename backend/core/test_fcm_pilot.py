"""Synthetic callers/devices only; all OAuth and FCM network mocked."""
import io,json,os,time
from datetime import timedelta
from unittest.mock import MagicMock,patch
from django.contrib.auth import get_user_model
from django.core.management import call_command,CommandError
from django.test import TestCase,override_settings
from django.utils import timezone
from .fcm_credentials import ANDROID_FCM_PROJECT,JSON_ENV
from .fcm_pilot import configured_pilot,pilot_target,pilot_pending_row,PILOT_SEND,PILOT_WINDOW_MS
from .models import InternalCall,Profile,PushDelivery,PushDevice
from .push import enqueue,send_one

@override_settings(PASSWORD_HASHERS=['django.contrib.auth.hashers.MD5PasswordHasher'])
class FcmPilotTests(TestCase):
    def setUp(self):
        U=get_user_model()
        self.caller=U.objects.create_user('synthetic-pilot-caller',password='fixture')
        self.callee=U.objects.create_user('synthetic-pilot-callee',password='fixture')
        self.other=U.objects.create_user('synthetic-outside-pilot',password='fixture')
        for user,public in ((self.caller,'23456'),(self.callee,'12345'),(self.other,'34567')):
            Profile.objects.create(user=user,public_id=public)
        self.device=PushDevice.objects.create(user=self.callee,token='synthetic-pilot-owned-device')
        PushDevice.objects.create(user=self.other,token='synthetic-outside-device')
        self.since=int(time.time()*1000)-1000
        self.env={'FCM_PROJECT_ID':ANDROID_FCM_PROJECT,JSON_ENV:'synthetic-only-fixture',
            'LAYALI_PUSH_ENABLED':'0',PILOT_SEND:'0',
            'LAYALI_PUSH_PILOT_USER_ID':str(self.callee.pk),'LAYALI_PUSH_PILOT_PUBLIC_ID':'12345',
            'LAYALI_PUSH_PILOT_CALLER_USER_ID':str(self.caller.pk),'LAYALI_PUSH_PILOT_CALLER_PUBLIC_ID':'23456',
            'LAYALI_PUSH_PILOT_SINCE_UNIX_MS':str(self.since)}
        # An old but otherwise pending ring and unrelated event precede the
        # approved new ring in the queue. Neither may be touched by the pilot.
        self.old=InternalCall.objects.create(caller=self.caller,callee=self.callee,mode='audio')
        InternalCall.objects.filter(pk=self.old.pk).update(created_at=timezone.now()-timedelta(seconds=20))
        enqueue(self.callee.pk,'synthetic-wallet','wallet','1','fixture')
        self.outside=InternalCall.objects.create(caller=self.caller,callee=self.other,mode='audio')
        self.wrong_caller=InternalCall.objects.create(caller=self.other,callee=self.callee,mode='audio')
        self.call=InternalCall.objects.create(caller=self.caller,callee=self.callee,mode='video')
        self.row=PushDelivery.objects.get(event_key='call:'+str(self.call.pk))
        self.fake=MagicMock();self.fake.token='synthetic-oauth'
        p=patch('core.fcm_credentials.json_credentials',return_value=self.fake);self.parsed=p.start();self.addCleanup(p.stop)
        p=patch('core.push.urlopen');self.send_network=p.start();self.addCleanup(p.stop)
        p=patch('core.management.commands.validate_fcm_pilot.json_credentials',return_value=self.fake);self.validate_parsed=p.start();self.addCleanup(p.stop)
        p=patch('core.management.commands.validate_fcm_pilot.urlopen');self.validate_network=p.start();self.addCleanup(p.stop)
        p=patch('google.auth.default');self.adc=p.start();self.addCleanup(p.stop)

    def flags(self,**changes):
        return dict(self.env,**changes)

    def real_flags(self,**changes):
        return self.flags(LAYALI_PUSH_ENABLED='1',LAYALI_PUSH_PILOT_SEND='1',**changes)

    def assert_no_mutation(self):
        for row in PushDelivery.objects.all():
            self.assertEqual(row.attempts,0)
            self.assertIsNone(row.sent_at)
            self.assertFalse(row.failed)
        self.adc.assert_not_called()

    def test_default_off_and_missing_explicit_send_do_not_dispatch(self):
        for e in (self.env,self.flags(LAYALI_PUSH_ENABLED='1')):
            with patch.dict(os.environ,e,clear=True):self.assertFalse(send_one())
        self.parsed.assert_not_called()
        self.send_network.assert_not_called()
        self.assert_no_mutation()

    def test_new_exact_pair_and_only_pending_call_delivers_when_explicit(self):
        with patch.dict(os.environ,self.real_flags(),clear=True):
            self.assertEqual(pilot_target(configured_pilot()),(str(self.call.pk),self.device.pk))
            self.assertTrue(send_one())
        request=self.send_network.call_args.args[0]
        body=json.loads(request.data)
        self.assertNotIn('validate_only',body)
        self.assertEqual(body['message']['token'],'synthetic-pilot-owned-device')
        self.assertEqual(body['message']['data']['target'],str(self.call.pk))
        self.assertEqual(body['message']['android']['restricted_package_name'],'com.aistudio.layalilounge.x9m4kp')
        self.row.refresh_from_db();self.assertIsNotNone(self.row.sent_at)
        for row in PushDelivery.objects.exclude(pk=self.row.pk):
            self.assertEqual(row.attempts,0);self.assertIsNone(row.sent_at);self.assertFalse(row.failed)
        self.adc.assert_not_called()

    def test_mismatched_account_expired_window_or_extra_device_fail_closed(self):
        for e in (self.real_flags(LAYALI_PUSH_PILOT_PUBLIC_ID='34567'),
                  self.real_flags(LAYALI_PUSH_PILOT_CALLER_PUBLIC_ID='34567'),
                  self.real_flags(LAYALI_PUSH_PILOT_SINCE_UNIX_MS=str(self.since-PILOT_WINDOW_MS))):
            with patch.dict(os.environ,e,clear=True):self.assertFalse(send_one())
        PushDevice.objects.create(user=self.callee,token='synthetic-second-device')
        with patch.dict(os.environ,self.real_flags(),clear=True):self.assertFalse(send_one())
        self.send_network.assert_not_called()
        self.assert_no_mutation()

    def test_validation_only_exact_pending_call_has_no_mutations_and_no_real_send(self):
        output=io.StringIO()
        with patch.dict(os.environ,self.env,clear=True):call_command('validate_fcm_pilot',stdout=output)
        self.assertIn('No notification delivered',output.getvalue())
        self.assertNotIn('synthetic-pilot-owned-device',output.getvalue())
        body=json.loads(self.validate_network.call_args.args[0].data)
        self.assertIs(body['validate_only'],True)
        self.assertEqual(body['message']['data']['target'],str(self.call.pk))
        self.assertEqual(body['message']['token'],'synthetic-pilot-owned-device')
        self.assertEqual(body['message']['android']['restricted_package_name'],'com.aistudio.layalilounge.x9m4kp')
        self.send_network.assert_not_called()
        self.assert_no_mutation()

    def test_validation_refuses_actual_send_enabled_and_stale_call_after_oauth(self):
        with patch.dict(os.environ,self.real_flags(),clear=True):
            with self.assertRaises(CommandError):call_command('validate_fcm_pilot')
        self.validate_parsed.assert_not_called()
        self.fake.refresh.side_effect=lambda *_:InternalCall.objects.filter(pk=self.call.pk).update(status='rejected')
        with patch.dict(os.environ,self.env,clear=True):
            with self.assertRaises(CommandError):call_command('validate_fcm_pilot')
        self.validate_network.assert_not_called()
        self.send_network.assert_not_called()
        self.assert_no_mutation()

    def test_managed_worker_noop_without_explicit_pilot_even_legacy_adc(self):
        with patch.dict(os.environ,{'FCM_PROJECT_ID':ANDROID_FCM_PROJECT},clear=True),patch('core.management.commands.deliver_push.send_one') as send:
            call_command('deliver_push')
        send.assert_not_called()
        self.assert_no_mutation()

    def test_supervised_loop_idles_after_expired_or_missing_pilot(self):
        with patch.dict(os.environ,{'FCM_PROJECT_ID':ANDROID_FCM_PROJECT},clear=True),patch(
            'core.management.commands.deliver_push.send_one') as send,patch(
            'core.management.commands.deliver_push.time.sleep',side_effect=RuntimeError('synthetic stop')) as sleep:
            with self.assertRaisesRegex(RuntimeError,'synthetic stop'):
                call_command('deliver_push','--loop')
        sleep.assert_called_once_with(3)
        send.assert_not_called()
        self.assert_no_mutation()


    def test_pending_readiness_does_not_claim_already_sent_or_unrelated_rows(self):
        with patch.dict(os.environ,self.env,clear=True):
            scope=configured_pilot();target=pilot_target(scope)
            self.assertIsNotNone(target)
            self.assertEqual(pilot_pending_row(scope,target).pk,self.row.pk)
            PushDelivery.objects.filter(pk=self.row.pk).update(sent_at=timezone.now())
            self.assertIsNotNone(pilot_target(scope)) # ringing alone is not a pending delivery
            self.assertIsNone(pilot_pending_row(scope,target))
        self.send_network.assert_not_called()
        self.validate_network.assert_not_called()
        self.assertTrue(PushDelivery.objects.exclude(pk=self.row.pk).filter(attempts=0,sent_at__isnull=True,failed=False).exists())
