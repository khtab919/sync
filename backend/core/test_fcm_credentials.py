"""Only synthetic, locally generated non-Google test key material. No network."""
import json
import os
import tempfile
import time
from unittest.mock import MagicMock,patch
from django.contrib.auth import get_user_model
from django.test import SimpleTestCase,TestCase,override_settings
from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import rsa
from .fcm_credentials import (ANDROID_FCM_PROJECT,FCM_SCOPE,JSON_ENV,SENDER_NAME,TOKEN_URI,
                              FcmCredentialError,credentials_configured,json_credentials,worker_ready)
from .models import InternalCall,Profile,PushDelivery,PushDevice
from .push import send_one

PROJECT=ANDROID_FCM_PROJECT
EMAIL=f'{SENDER_NAME}@{PROJECT}.iam.gserviceaccount.com'

def pilot_env(recipient=7,caller=8,since=None):
    return {'LAYALI_PUSH_PILOT_USER_ID':str(recipient),'LAYALI_PUSH_PILOT_PUBLIC_ID':'12345',
            'LAYALI_PUSH_PILOT_CALLER_USER_ID':str(caller),'LAYALI_PUSH_PILOT_CALLER_PUBLIC_ID':'23456',
            'LAYALI_PUSH_PILOT_SINCE_UNIX_MS':str(since if since is not None else int(time.time()*1000)-1000),
            'LAYALI_PUSH_PILOT_SEND':'1'}


class FcmCredentialsTests(SimpleTestCase):
    @classmethod
    def setUpClass(cls):
        super().setUpClass()
        # Local ephemeral test-only key: not provisioned with Google or saved.
        private=rsa.generate_private_key(public_exponent=65537,key_size=2048)
        cls.synthetic_info={'type':'service_account','project_id':PROJECT,'client_email':EMAIL,
            'private_key_id':'synthetic-key-id','private_key':private.private_bytes(
                serialization.Encoding.PEM,serialization.PrivateFormat.PKCS8,
                serialization.NoEncryption()).decode(),'token_uri':TOKEN_URI}

    def payload(self,**changes):
        return json.dumps(dict(self.synthetic_info,**changes))

    def test_valid_dedicated_credential_parses_in_memory_without_oauth_request(self):
        credential=json_credentials(PROJECT,self.payload())
        self.assertEqual(credential.service_account_email,EMAIL)
        self.assertEqual(list(credential.scopes),[FCM_SCOPE])
        self.assertIsNone(credential.token)

    def test_wrong_project_broad_identity_or_redirected_token_uri_rejected(self):
        for changes in (
            {'project_id':'other-project'},
            {'client_email':f'firebase-adminsdk-broad@{PROJECT}.iam.gserviceaccount.com'},
            {'token_uri':'https://example.invalid/token'},
            {'universe_domain':'example.invalid'},
            {'type':'authorized_user'},
            {'private_key':'not a usable key'},
        ):
            with self.subTest(fields=tuple(changes)):
                with self.assertRaisesRegex(FcmCredentialError,'^fcm_credentials_invalid$'):
                    json_credentials(PROJECT,self.payload(**changes))
        with self.assertRaises(FcmCredentialError):
            json_credentials('other-project',self.payload(project_id='other-project',
                client_email='relaxia-fcm-sender@other-project.iam.gserviceaccount.com'))

    def test_bad_json_is_redacted_and_no_legacy_fallback(self):
        with self.assertRaisesRegex(FcmCredentialError,'^fcm_credentials_invalid$'):
            json_credentials(PROJECT,'synthetic-invalid-input')
        with tempfile.NamedTemporaryFile() as legacy:
            with patch.dict(os.environ,{'FCM_PROJECT_ID':PROJECT,'GOOGLE_APPLICATION_CREDENTIALS':legacy.name,
                'LAYALI_PUSH_ENABLED':'1',JSON_ENV:''},clear=True):
                self.assertFalse(credentials_configured())
                self.assertFalse(worker_ready())
            with patch.dict(os.environ,{'FCM_PROJECT_ID':PROJECT,'GOOGLE_APPLICATION_CREDENTIALS':legacy.name,
                'LAYALI_PUSH_ENABLED':'1',**pilot_env()},clear=True):
                self.assertTrue(credentials_configured())
                self.assertTrue(worker_ready())

    def test_worker_gate_off_even_when_valid_sealed_json_staged(self):
        with patch.dict(os.environ,{'FCM_PROJECT_ID':PROJECT,JSON_ENV:self.payload(),
            'LAYALI_PUSH_ENABLED':'0'},clear=True):
            self.assertTrue(credentials_configured())
            self.assertFalse(worker_ready())
        with patch.dict(os.environ,{'FCM_PROJECT_ID':PROJECT,JSON_ENV:self.payload(),
            'LAYALI_PUSH_ENABLED':'1'},clear=True):
            self.assertFalse(worker_ready()) # explicit pilot and real-send opt-in required
        with patch.dict(os.environ,{'FCM_PROJECT_ID':PROJECT,JSON_ENV:self.payload(),
            'LAYALI_PUSH_ENABLED':'1',**pilot_env()},clear=True):
            self.assertTrue(worker_ready())
        with patch.dict(os.environ,{'LAYALI_PUSH_ENABLED':'1'},clear=True):
            self.assertFalse(credentials_configured())
            self.assertFalse(worker_ready())


@override_settings(PASSWORD_HASHERS=['django.contrib.auth.hashers.MD5PasswordHasher'])
class FcmJsonOutboxTests(TestCase):
    def setUp(self):
        U=get_user_model()
        caller=U.objects.create_user('json-call-caller',password='synthetic')
        callee=U.objects.create_user('json-call-callee',password='synthetic')
        Profile.objects.create(user=caller,public_id='23456')
        Profile.objects.create(user=callee,public_id='12345')
        self.scope_env=pilot_env(callee.pk,caller.pk)
        self.device=PushDevice.objects.create(user=callee,token='synthetic-fcm-device-token')
        self.call=InternalCall.objects.create(caller=caller,callee=callee,mode='audio')
        self.row=PushDelivery.objects.get(device=self.device)
        network=patch('core.push.urlopen');self.network=network.start();self.addCleanup(network.stop)
        fallback=patch('google.auth.default');self.fallback=fallback.start();self.addCleanup(fallback.stop)

    def assert_untouched(self):
        self.network.assert_not_called()
        self.fallback.assert_not_called()
        self.row.refresh_from_db()
        self.assertEqual(self.row.attempts,0)
        self.assertIsNone(self.row.sent_at)
        self.assertFalse(self.row.failed)

    def test_invalid_explicit_json_does_not_claim_or_fallback_to_adc(self):
        with patch.dict(os.environ,{'FCM_PROJECT_ID':PROJECT,JSON_ENV:'invalid-synthetic-json',
            'LAYALI_PUSH_ENABLED':'1',**self.scope_env},clear=True):
            self.assertFalse(send_one())
        self.assert_untouched()

    def test_flag_off_does_not_parse_or_send_staged_credentials(self):
        with patch.dict(os.environ,{'FCM_PROJECT_ID':PROJECT,JSON_ENV:'synthetic-staged',
            'LAYALI_PUSH_ENABLED':'0',**self.scope_env},clear=True),patch('core.fcm_credentials.json_credentials') as parsed:
            self.assertFalse(send_one())
            parsed.assert_not_called()
        self.assert_untouched()

    def test_enabled_env_uses_only_validated_credentials_and_bound_call(self):
        fake=MagicMock();fake.token='synthetic-oauth-token'
        with patch.dict(os.environ,{'FCM_PROJECT_ID':PROJECT,JSON_ENV:'synthetic-fixture',
            'LAYALI_PUSH_ENABLED':'1',**self.scope_env},clear=True),patch('core.fcm_credentials.json_credentials',return_value=fake) as parsed:
            self.assertTrue(send_one())
        parsed.assert_called_once_with(PROJECT,'synthetic-fixture')
        self.fallback.assert_not_called()
        fake.refresh.assert_called_once()
        request=self.network.call_args.args[0]
        self.assertEqual(request.full_url,f'https://fcm.googleapis.com/v1/projects/{PROJECT}/messages:send')
        data=json.loads(request.data)['message']['data']
        self.assertEqual(data['target'],str(self.call.pk))
        self.assertEqual(data['call_mode'],'audio')
        self.row.refresh_from_db();self.assertIsNotNone(self.row.sent_at)
