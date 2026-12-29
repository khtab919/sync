from datetime import date
from unittest.mock import patch
import os
from django.contrib.auth import get_user_model
from django.test import Client, TestCase, override_settings
from django.utils import timezone
from .exoclick_ads import can_offer_ads, POLICY_VERSION
from .models import Profile, AdPrivacyConsent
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
            self.assertIs(result.json()["enabled"], False)
            self.assertIsNone(result.json()["consent"])
            result = self.client.post(PATH+"/consent", {"accepted": True, "policy_version": POLICY_VERSION}, content_type="application/json")
            self.assertEqual(result.status_code, 200)
            self.assertEqual(result.json()["home_zone"],6154398)
            self.assertEqual(result.json()["reels_zone"],6154400)
            self.assertEqual(result.headers["Cache-Control"],"private, no-store")
    def test_read_only(self):
        self.assertEqual(self.client.post(PATH,{}).status_code,405)

    def test_version_and_revocation_are_durable(self):
        with patch.dict(os.environ, ON):
            self.assertEqual(self.client.post(PATH+"/consent", {"accepted": "true", "policy_version": POLICY_VERSION}, content_type="application/json").status_code,400)
            for choice in (True, True, False):
                result=self.client.post(PATH+"/consent", {"accepted": choice, "policy_version": POLICY_VERSION}, content_type="application/json")
                self.assertEqual(result.status_code,200)
                self.assertIs(result.json()["enabled"],choice)
            self.assertEqual(AdPrivacyConsent.objects.filter(user=self.user).count(),2)
            self.assertIs(self.client.get(PATH).json()["consent"],False)
        with patch.dict(os.environ, {}, clear=True):
            result=self.client.post(PATH+"/consent", {"accepted": False, "policy_version": POLICY_VERSION}, content_type="application/json")
            self.assertEqual(result.status_code,200)
            self.assertIs(result.json()["enabled"],False)

    def test_minor_cannot_accept(self):
        self.profile.date_of_birth = date(2020,1,1)
        self.profile.save(update_fields=["date_of_birth"])
        with patch.dict(os.environ, ON):
            self.assertEqual(self.client.post(PATH+"/consent", {"accepted": True, "policy_version": POLICY_VERSION}, content_type="application/json").status_code,403)
            self.assertIs(self.client.get(PATH).json()["enabled"],False)

    def test_prior_versions_and_other_accounts_do_not_authorize_ads(self):
        other=get_user_model().objects.create_user(username="exo-other-fixture")
        AdPrivacyConsent.objects.create(user=other,policy_version=POLICY_VERSION,accepted=True)
        AdPrivacyConsent.objects.create(user=self.user,policy_version="older-policy",accepted=True)
        with patch.dict(os.environ, ON, clear=True):
            current=self.client.get(PATH).json()
            self.assertIsNone(current["consent"])
            self.assertIs(current["enabled"],False)
            self.assertIsNone(current["home_zone"])
            self.assertEqual(self.client.post(PATH+"/consent",{"accepted":True,"policy_version":"older-policy"},content_type="application/json").status_code,400)
            self.profile.date_of_birth=None
            self.profile.save(update_fields=["date_of_birth"])
            self.assertEqual(self.client.post(PATH+"/consent",{"accepted":True,"policy_version":POLICY_VERSION},content_type="application/json").status_code,403)
            self.assertEqual(self.client.post(PATH+"/consent",{"accepted":False,"policy_version":POLICY_VERSION},content_type="application/json").status_code,200)
            self.assertIs(self.client.get(PATH).json()["enabled"],False)
