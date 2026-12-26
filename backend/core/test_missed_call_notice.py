from concurrent.futures import ThreadPoolExecutor
from datetime import timedelta
from unittest import skipUnless
from unittest.mock import patch
from django.contrib.auth import get_user_model
from django.db import connection, connections, close_old_connections
from django.test import TestCase, TransactionTestCase, override_settings
from django.utils import timezone
from .calling import expire_calls
from .models import InternalCall, UserNotification, UserBlock, PushDelivery, Profile, Wallet
from .views import issue_token

@override_settings(SECURE_SSL_REDIRECT=False,PASSWORD_HASHERS=["django.contrib.auth.hashers.MD5PasswordHasher"])
class MissedCallNoticeTests(TestCase):
    def setUp(self):
        User=get_user_model()
        self.a=User.objects.create_user("missed_synthetic_caller",password="synthetic")
        self.b=User.objects.create_user("missed_synthetic_callee",password="synthetic")
        self.other=User.objects.create_user("missed_synthetic_other",password="synthetic")
        for user in (self.a,self.b,self.other):
            Profile.objects.create(user=user);Wallet.objects.create(user=user)
    def row(self,status="ringing",mode="audio",seconds=70):
        row=InternalCall.objects.create(caller=self.a,callee=self.b,status=status,mode=mode)
        InternalCall.objects.filter(pk=row.pk).update(created_at=timezone.now()-timedelta(seconds=seconds))
        return row
    def test_offline_reconnect_persists_only_callee_notice_once(self):
        row=self.row(mode="video")
        expire_calls();expire_calls()
        row.refresh_from_db()
        self.assertEqual(row.status,"missed");self.assertIsNotNone(row.ended_at)
        notice=UserNotification.objects.get(kind="missed_call")
        self.assertEqual(notice.user,self.b);self.assertEqual(notice.reference,str(row.pk))
        self.assertIn("فيديو",notice.body)
        self.assertFalse(PushDelivery.objects.filter(category="missed_call").exists())
        for actor,expected in ((self.a,0),(self.b,1),(self.other,0)):
            result=self.client.get("/api/notifications",HTTP_AUTHORIZATION="Bearer "+issue_token(actor)).json()
            self.assertEqual(len([n for n in result["items"] if n["kind"]=="missed_call"]),expected)
        incoming=self.client.get("/api/calls",HTTP_AUTHORIZATION="Bearer "+issue_token(self.b)).json()
        self.assertIsNone(incoming["incoming"])
        self.assertEqual(UserNotification.objects.filter(kind="missed_call").count(),1)
    def test_fresh_accepted_rejected_and_ended_are_not_missed(self):
        rows=[self.row("ringing",seconds=20),self.row("accepted"),self.row("rejected"),self.row("ended")]
        expire_calls()
        self.assertFalse(UserNotification.objects.filter(kind="missed_call").exists())
        self.assertEqual(InternalCall.objects.get(pk=rows[0].pk).status,"ringing")
    def test_block_and_quiet_pending_requests_suppress_notice_not_status(self):
        row=self.row()
        UserBlock.objects.create(user=self.b,blocked=self.a)
        expire_calls();row.refresh_from_db();self.assertEqual(row.status,"missed")
        self.assertFalse(UserNotification.objects.exists())
        UserBlock.objects.all().delete()
        row2=self.row()
        with patch("core.missed_calls.quiet_request",return_value=True):
            expire_calls()
        row2.refresh_from_db();self.assertEqual(row2.status,"missed")
        self.assertFalse(UserNotification.objects.exists())
    def test_atomic_notice_failure_leaves_call_for_retry(self):
        row=self.row()
        with patch("core.missed_calls.UserNotification.objects.create",side_effect=RuntimeError("synthetic")):
            with self.assertRaises(RuntimeError):expire_calls()
        row.refresh_from_db();self.assertEqual(row.status,"ringing")
        expire_calls();self.assertEqual(UserNotification.objects.filter(kind="missed_call").count(),1)

@skipUnless(connection.vendor=="postgresql","Requires PostgreSQL row locks")
class MissedCallNoticeConcurrencyTests(TransactionTestCase):
    def test_two_cleanup_workers_write_one_missed_notice(self):
        User=get_user_model()
        a=User.objects.create_user("missed_parallel_a");b=User.objects.create_user("missed_parallel_b")
        row=InternalCall.objects.create(caller=a,callee=b)
        InternalCall.objects.filter(pk=row.pk).update(created_at=timezone.now()-timedelta(seconds=70))
        def run(_):
            close_old_connections()
            try:expire_calls()
            finally:connections.close_all()
        with ThreadPoolExecutor(max_workers=3) as pool:list(pool.map(run,range(3)))
        self.assertEqual(UserNotification.objects.filter(user=b,kind="missed_call",reference=str(row.pk)).count(),1)
        row.refresh_from_db(); self.assertEqual(row.status,"missed")
