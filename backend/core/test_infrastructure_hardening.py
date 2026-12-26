"""Synthetic-only regression tests; no real messages or provider calls."""
import io
import json
from unittest.mock import MagicMock, patch
from urllib.error import HTTPError
from datetime import timedelta
from django.contrib.auth import get_user_model
from django.test import TestCase, override_settings
from django.utils import timezone
from .models import PushDevice, PushDelivery, SessionToken, UserBlock
from .views import issue_token
from .push import enqueue, send_one


@override_settings(SECURE_SSL_REDIRECT=False,PASSWORD_HASHERS=['django.contrib.auth.hashers.MD5PasswordHasher'])
class AccountOpaquePasswordTests(TestCase):
    def test_password_change_uses_exact_current_password_and_revokes_session(self):
        old="  SyntheticPass!321  "
        user=get_user_model().objects.create_user("opaque-user","opaque@example.test",old)
        session=issue_token(user)
        def change(current):
            return self.client.post("/api/account/security",json.dumps({
                "action":"password","current_password":current,"password":"  NewSynthetic!987  "}),
                content_type="application/json",HTTP_AUTHORIZATION="Bearer "+session)
        self.assertEqual(change(old.strip()).status_code,403)
        self.assertEqual(change(old).status_code,200)
        user.refresh_from_db()
        self.assertTrue(user.check_password("  NewSynthetic!987  "))
        self.assertFalse(user.check_password("NewSynthetic!987"))
        self.assertFalse(SessionToken.objects.filter(user=user).exists())


@override_settings(PASSWORD_HASHERS=['django.contrib.auth.hashers.MD5PasswordHasher'])
class PushCurrentBindingTests(TestCase):
    def setUp(self):
        U=get_user_model()
        self.recipient=U.objects.create_user("push-recipient")
        self.peer=U.objects.create_user("push-peer")
        self.other=U.objects.create_user("push-other")
        self.device=PushDevice.objects.create(user=self.recipient,token="synthetic-token-current-binding")
        self.env=patch.dict("os.environ",{"FCM_PROJECT_ID":"synthetic-project"},clear=True)
        self.env.start();self.addCleanup(self.env.stop)
        self.creds=MagicMock();self.creds.token="synthetic-oauth"
        p=patch("google.auth.default",return_value=(self.creds,"synthetic-project"));p.start();self.addCleanup(p.stop)
        p=patch("core.push.urlopen");self.network=p.start();self.addCleanup(p.stop)
    def queue(self,category="messages"):
        enqueue(self.recipient.pk,"synthetic-binding-event",category,self.peer.pk,"Generic alert")
        return PushDelivery.objects.get(device=self.device)
    def assert_suppressed(self,row):
        self.assertTrue(send_one())
        self.network.assert_not_called()
        row.refresh_from_db();self.assertTrue(row.failed);self.assertIsNone(row.sent_at)
    def test_reassignment_after_refresh_suppresses_non_call(self):
        row=self.queue("follow")
        self.creds.refresh.side_effect=lambda *_:PushDevice.objects.filter(pk=self.device.pk).update(user=self.other)
        self.assert_suppressed(row)
    def test_disabled_after_refresh_suppresses_messages(self):
        row=self.queue()
        self.creds.refresh.side_effect=lambda *_:PushDevice.objects.filter(pk=self.device.pk).update(enabled=False)
        self.assert_suppressed(row)
    def test_block_after_refresh_suppresses_message(self):
        row=self.queue()
        self.creds.refresh.side_effect=lambda *_:UserBlock.objects.create(user=self.recipient,blocked=self.peer)
        self.assert_suppressed(row)
    def test_unregistered_response_does_not_disable_new_owner(self):
        row=self.queue("follow")
        def rebind_and_fail(*_args,**_kwargs):
            PushDevice.objects.filter(pk=self.device.pk).update(user=self.other)
            raise HTTPError("https://example.test",404,"not found",None,io.BytesIO(b'{"error":"UNREGISTERED"}'))
        self.network.side_effect=rebind_and_fail
        self.assertTrue(send_one())
        self.device.refresh_from_db();row.refresh_from_db()
        self.assertEqual(self.device.user_id,self.other.pk)
        self.assertTrue(self.device.enabled)
        self.assertTrue(row.failed)

class AccessLogPrivacyTests(TestCase):
    def test_gunicorn_paths_omit_query_and_headers_in_all_launch_modes(self):
        from pathlib import Path
        from datetime import timedelta
        from gunicorn.config import Config
        from gunicorn.glogging import Logger
        base=Path(__file__).resolve().parents[1]
        fmt="%(m)s %(U)s %(s)s %(B)s %(L)s"
        # Railway now execs the process supervisor, which owns the actual
        # Gunicorn argv. Check the delegation and the moved format, not a
        # duplicate unused string in the shell launcher.
        self.assertIn('exec python railway_supervisor.py "${push[@]}"',(base/"start-railway.sh").read_text())
        for file in ("railway_supervisor.py","Dockerfile","compose.yaml"):
            self.assertIn(fmt,(base/file).read_text(),file)
        config=Config()
        log=Logger(config)
        response=MagicMock();response.status="206 Partial Content";response.sent=123;response.headers=[]
        environ={"REQUEST_METHOD":"GET","RAW_URI":"/api/media/synthetic?grant=synthetic-secret",
                 "PATH_INFO":"/api/media/synthetic","QUERY_STRING":"grant=synthetic-secret",
                 "SERVER_PROTOCOL":"HTTP/1.1","REMOTE_ADDR":"127.0.0.1",
                 "HTTP_REFERER":"https://example.test/?grant=referer-secret",
                 "HTTP_AUTHORIZATION":"Bearer synthetic-bearer"}
        atoms=log.atoms(response,MagicMock(headers=[]),environ,timedelta(seconds=1))
        line=fmt % atoms
        self.assertIn("/api/media/synthetic",line)
        for secret in ("synthetic-secret","referer-secret","synthetic-bearer","grant="):
            self.assertNotIn(secret,line)
