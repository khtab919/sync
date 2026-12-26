"""Synthetic inbox membership and authenticated snapshot regressions."""
from unittest.mock import patch
import json
from django.contrib.auth import get_user_model
from django.test import TestCase, override_settings
from django.utils import timezone
from .views import issue_token
from .models import UserNotification, Profile, Wallet
from . import notification_read


@override_settings(SECURE_SSL_REDIRECT=False, ALLOWED_HOSTS=["testserver"])
class NotificationOpeningReadTests(TestCase):
    def setUp(self):
        User=get_user_model()
        self.owner=User.objects.create_user(username="notice_snapshot_owner")
        self.other=User.objects.create_user(username="notice_snapshot_other")
        for user in (self.owner,self.other):
            Profile.objects.create(user=user)
            Wallet.objects.create(user=user)
        self.auth={user.pk:{"HTTP_AUTHORIZATION":"Bearer "+issue_token(user)}
                   for user in (self.owner,self.other)}

    def notice(self,user):
        return UserNotification.objects.create(user=user,kind="notice",
                                               title="Synthetic",body="Test only")

    def snapshot(self,user=None):
        return self.client.get("/api/notifications?read_snapshot=1",
                               **self.auth[(user or self.owner).pk]).json()

    def mark(self,token,user=None):
        return self.client.post("/api/notifications",
            json.dumps({"read_snapshot_token":token}),content_type="application/json",
            **self.auth[(user or self.owner).pk])

    def test_exact_snapshot_across_pages_and_new_alert(self):
        records=[self.notice(self.owner) for _ in range(115)]
        foreign=self.notice(self.other)
        snap=self.snapshot()
        self.assertEqual(snap["read_snapshot_count"],115)
        self.assertEqual(UserNotification.objects.filter(user=self.owner,read_at__isnull=True).count(),115)
        self.assertLess(len(snap["items"]),115)
        late=self.notice(self.owner)
        response=self.mark(snap["read_snapshot_token"])
        self.assertEqual(response.status_code,200)
        self.assertEqual(response.json(),{"read":115,"unread":1})
        self.assertEqual(UserNotification.objects.filter(user=self.owner,read_at__isnull=True).get().pk,late.pk)
        self.assertTrue(UserNotification.objects.filter(pk=foreign.pk,read_at__isnull=True).exists())
        self.assertEqual(UserNotification.objects.filter(user=self.owner).count(),116)

    def test_replay_and_concurrent_tabs_never_mark_later_alerts(self):
        self.notice(self.owner)
        a=self.snapshot()["read_snapshot_token"]
        self.notice(self.owner)
        b=self.snapshot()["read_snapshot_token"]
        final=self.notice(self.owner)
        self.assertEqual(self.mark(a).json(),{"read":1,"unread":2})
        self.assertEqual(self.mark(a).json(),{"read":0,"unread":2})
        self.assertEqual(self.mark(b).json(),{"read":1,"unread":1})
        self.assertEqual(self.mark(b).json(),{"read":0,"unread":1})
        self.assertTrue(UserNotification.objects.filter(pk=final.pk,read_at__isnull=True).exists())

    def test_captured_membership_not_id_watermark(self):
        placeholder=self.notice(self.owner)
        lower_id=placeholder.pk
        placeholder.delete()
        existing=self.notice(self.owner)
        snap=self.snapshot()
        # Backfilled lower ID after capture must remain unread, regardless of time.
        late=UserNotification.objects.create(id=lower_id,user=self.owner,kind="notice",
                                              title="Backfill",body="Synthetic")
        self.assertEqual(self.mark(snap["read_snapshot_token"]).json(),{"read":1,"unread":1})
        self.assertTrue(UserNotification.objects.filter(pk=late.pk,read_at__isnull=True).exists())

    def test_foreign_tampered_and_expired_snapshot(self):
        a=self.notice(self.owner); b=self.notice(self.other)
        token=self.snapshot()["read_snapshot_token"]
        self.assertEqual(self.mark(token,self.other).status_code,400)
        self.assertEqual(self.mark(token+"tamper").status_code,400)
        with patch.object(notification_read,"SNAPSHOT_MAX_AGE",-1):
            self.assertEqual(self.mark(token).status_code,409)
        self.assertEqual(UserNotification.objects.filter(pk__in=[a.pk,b.pk],read_at__isnull=True).count(),2)

    def test_bounded_snapshot_and_legacy_item_operation(self):
        a=self.notice(self.owner); self.notice(self.owner); foreign=self.notice(self.other)
        with patch.object(notification_read,"MAX_SNAPSHOT_IDS",1):
            snap=self.snapshot()
            self.assertEqual(snap["read_snapshot_state"],"too_many")
            self.assertNotIn("read_snapshot_token",snap)
        legacy=self.client.post("/api/notifications",json.dumps({"ids":[a.pk,foreign.pk]}),
            content_type="application/json",**self.auth[self.owner.pk])
        self.assertEqual(legacy.status_code,200)
        self.assertEqual(legacy.json(),{"read":1,"unread":1})
        self.assertTrue(UserNotification.objects.filter(pk=foreign.pk,read_at__isnull=True).exists())
        normal=self.client.get("/api/notifications",**self.auth[self.owner.pk]).json()
        self.assertNotIn("read_snapshot_token",normal)
