import os
from unittest.mock import patch
from django.test import RequestFactory, SimpleTestCase
from .app_release import gate, release_policy


class ReleaseGateTest(SimpleTestCase):
    @patch.dict(os.environ,{"RELAXIA_ANDROID_FORCE_UPDATE":"1","RELAXIA_MIN_ANDROID_VERSION_CODE":"86",
                            "RELAXIA_ANDROID_UPDATE_URL":"https://example.com/download"})
    def test_legacy_block_new_client_and_callbacks(self):
        factory=RequestFactory()
        self.assertEqual(gate(factory.get("/api/me")).status_code,426)
        self.assertEqual(gate(factory.get("/api/me",HTTP_X_RELAXIA_VERSION_CODE="85")).status_code,426)
        self.assertIsNone(gate(factory.get("/api/me",HTTP_X_RELAXIA_VERSION_CODE="86")))
        self.assertIsNone(gate(factory.post("/api/stripe/webhook")))
        self.assertIsNone(gate(factory.post("/api/live/award/events")))
        self.assertIsNone(gate(factory.get("/web/api/me/")))
    @patch.dict(os.environ,{"RELAXIA_ANDROID_FORCE_UPDATE":"1","RELAXIA_MIN_ANDROID_VERSION_CODE":"86",
                            "RELAXIA_ANDROID_UPDATE_URL":"http://example.com/download"})
    def test_invalid_url_does_not_force(self):
        self.assertFalse(release_policy()["enforced"])
