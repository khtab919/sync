from datetime import date
from unittest.mock import patch
import os
from django.contrib.auth import get_user_model
from django.test import Client, TestCase, override_settings
from django.utils import timezone
from .exoclick_ads import can_offer_ads
from .models import Profile
from .views import issue_token

PATH = "/api/ads/exoclick"
ON = {"RELAXIA_EXOCLICK_ENABLED": "1", "RELAXIA_EXOCLICK_PRIVACY_READY": "1", "RELAXIA_MAINTENANCE_MODE": "0"}

@override_settings(SECURE_SSL_REDIRECT=False)
class ExoClickAdsTests(TestCase):
    def setUp(self):
        self.user = get_user_model().objects.create_user(username="exo-review")
        self.profile, _ = Profile.objects.get_or_create(user=self.user)
        self.profile.date_of_birth = date(1990, 1, 1)
        self.profile.save(update_fields=["date_of_birth"])
        self.client = Client(HTTP_AUTHORIZATION="Bearer " + issue_token(self.user))
    def test_guest_denied(self):
        self.assertEqual(Client().get(PATH).status_code, 401)
    def test_fail_closed(self):
        for flags in ({}, dict(ON, RELAXIA_EXOCLICK_ENABLED="0"),dict(ON, RELAXIA_EXOCLICK_PRIVACY_READY="0"),dict(ON, RELAXIA_MAINTENANCE_MODE="1")):
            with patch.dict(os.environ, flags, clear=True):
                # Do not modify the DB/app configuration; only the two feature flags.
                self.assertFalse(can_offer_ads(date(1990,1,1),date(2026,12,29),os.environ))
    def test_age_threshold_does_not_claim_verification(self):
        self.assertFalse(can_offer_ads(date(2008,12,30),date(2026,12,29),ON))
        self.assertTrue(can_offer_ads(date(2008,12,29),date(2026,12,29),ON))
        self.assertFalse(can_offer_ads(None,date(2026,12,29),ON))
        with patch.dict(os.environ, ON):
            result = self.client.get(PATH)
            self.assertEqual(result.status_code, 200)
            self.assertEqual(result.json()["age_status"], "not_verified")
            self.assertIs(result.json()["age_verified"], False)
            self.assertEqual(result.json()["home_zone"],6154398)
            self.assertEqual(result.json()["reels_zone"],6154400)
            self.assertEqual(result.headers["Cache-Control"],"private, no-store")
    def test_read_only(self):
        self.assertEqual(self.client.post(PATH,{}).status_code,405)
