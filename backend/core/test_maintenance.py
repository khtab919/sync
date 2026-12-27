import json
from unittest.mock import patch
from django.contrib.auth import get_user_model
from django.core.management import call_command
from django.test import TestCase, RequestFactory, override_settings
from django.http import HttpResponse
from core.maintenance import MaintenanceMiddleware, MESSAGE
from core.models import UserNotification, Wallet, Profile
from core.views import issue_token

@override_settings(SECURE_SSL_REDIRECT=False)
class MaintenanceTests(TestCase):
    def test_gate_and_reversal(self):
        factory = RequestFactory()
        gate = MaintenanceMiddleware(lambda req: HttpResponse("ok"))
        with patch.dict("os.environ", {"RELAXIA_MAINTENANCE_MODE": "1"}):
            for target in ("/api/login", "/api/reels", "/api/live", "/api/wallet",
                           "/api/bookings", "/api/messages/1", "/api/calls", "/api/upload",
                           "/api/stripe/checkout", "/web/"):
                r = gate(factory.get(target))
                self.assertEqual(r.status_code, 503, target)
                self.assertEqual(r["Cache-Control"], "no-store")
                self.assertIn(MESSAGE, r.content.decode("utf-8") if not target.startswith("/api/") else json.loads(r.content)["message"])
            for target in ("/health/", "/api/me", "/api/notifications", "/api/notices", "/api/admin/control/settings"):
                self.assertEqual(gate(factory.get(target)).status_code, 200)
            for target in ("/api/stripe/webhook", "/api/nowpayments/ipn", "/api/nowpayments/payout-ipn"):
                self.assertEqual(gate(factory.post(target)).status_code, 200)
            self.assertEqual(gate(factory.post("/api/me")).status_code, 503)
        with patch.dict("os.environ", {"RELAXIA_MAINTENANCE_MODE": "0"}):
            self.assertEqual(gate(factory.get("/api/reels")).status_code, 200)

    def test_existing_app_notification_is_real_idempotent_and_account_bound(self):
        u=get_user_model().objects.create_user("one", password="DemoTest1234")
        v=get_user_model().objects.create_user("two", password="DemoTest1234")
        for x in (u,v):
            Profile.objects.create(user=x)
            Wallet.objects.create(user=x)
        token=issue_token(u)
        with patch.dict("os.environ", {"RELAXIA_MAINTENANCE_MODE": "1"}):
            call_command("announce_maintenance")
            call_command("announce_maintenance")
            self.assertEqual(UserNotification.objects.filter(kind="maintenance").count(), 2)
            response=self.client.get("/api/notifications", HTTP_AUTHORIZATION="Bearer "+token)
            self.assertEqual(response.status_code,200)
            row=response.json()["items"][0]
            self.assertEqual(row["title"], MESSAGE)
            self.assertEqual(row["id"], UserNotification.objects.get(user=u).pk)
            self.assertEqual(self.client.get("/api/reels", HTTP_AUTHORIZATION="Bearer "+token).status_code,503)
            self.assertEqual(self.client.get("/api/notifications").status_code,401)
        self.assertEqual(get_user_model().objects.count(),2)
        self.assertEqual(Wallet.objects.count(),2)
        with patch.dict("os.environ", {"RELAXIA_MAINTENANCE_MODE":"0"}):
            self.assertEqual(self.client.get("/api/reels",HTTP_AUTHORIZATION="Bearer "+token).status_code,200)
