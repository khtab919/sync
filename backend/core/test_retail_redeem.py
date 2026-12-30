import os
from datetime import timedelta
from unittest.mock import patch
from django.contrib.auth import get_user_model
from django.test import TestCase, override_settings
from django.utils import timezone
from core.models import CoinSaleInventory, Profile, RetailCoinClaim, UserNotification, Wallet
from core.retail_redeem import code_digest
from core.views import issue_token


@override_settings(SECURE_SSL_REDIRECT=False, PASSWORD_HASHERS=["django.contrib.auth.hashers.MD5PasswordHasher"])
class RetailRedemptionTests(TestCase):
    def setUp(self):
        self.enable = patch.dict(os.environ,{
            "RELAXIA_RETAIL_REDEMPTION_ENABLED":"1",
            "RELAXIA_RETAIL_CLAIM_HMAC":"isolated_test_fixture_only_"+"x"*60,
        })
        self.enable.start()
        self.addCleanup(self.enable.stop)
        self.a = get_user_model().objects.create_user(username="retail-review-a", email="a@example.invalid", password="fixture-password")
        self.b = get_user_model().objects.create_user(username="retail-review-b", email="b@example.invalid", password="fixture-password")
        for person in (self.a,self.b):
            Profile.objects.create(user=person, policy_accepted_at=timezone.now())
            Wallet.objects.create(user=person,balance_cents=200,earned_coins=25)
        self.a_token=issue_token(self.a)
        self.b_token=issue_token(self.b)
        self.code="RX-"+"A"*43
        CoinSaleInventory.objects.filter(pk="relaxia-retail").update(reserved_units=107)
        self.claim=RetailCoinClaim.objects.create(
            provider_order="synthetic-order",provider_transaction="synthetic-transaction",product_sku="synthetic-retail",
            currency="EUR",amount_minor=100,units=107,code_digest=code_digest(self.code),recipient=self.a,
            provider_verified_at=timezone.now(),expires_at=timezone.now()+timedelta(days=1),held=False,
        )
    def redeem(self, token=None, code=None):
        kw={"HTTP_AUTHORIZATION":"Bearer "+token} if token is not None else {}
        return self.client.post("/api/retail/redeem", {"code": code if code is not None else self.code}, content_type="application/json", **kw)
    def assert_unchanged(self):
        w=Wallet.objects.get(user=self.a)
        self.assertEqual((w.balance_cents,w.earned_coins),(200,25))
        self.assertEqual(CoinSaleInventory.objects.get().issued_units,0)
        self.claim.refresh_from_db()
        self.assertIsNone(self.claim.redeemed_at)
    def test_disabled_without_provider_readiness(self):
        with patch.dict(os.environ,{"RELAXIA_RETAIL_REDEMPTION_ENABLED":"0"}):
            self.assertEqual(self.redeem(self.a_token).status_code,503)
        self.assert_unchanged()
    def test_guest_and_other_account_rejected(self):
        self.assertEqual(self.redeem().status_code,401)
        self.assertEqual(self.redeem(self.b_token).status_code,404)
        self.assert_unchanged()
    def test_held_or_expired_rejected(self):
        RetailCoinClaim.objects.filter(pk=self.claim.pk).update(held=True)
        self.assertEqual(self.redeem(self.a_token).status_code,404)
        RetailCoinClaim.objects.filter(pk=self.claim.pk).update(held=False,expires_at=timezone.now()-timedelta(minutes=1))
        self.assertEqual(self.redeem(self.a_token).status_code,404)
        self.assert_unchanged()
    def test_insufficient_reserved_stock_rejected(self):
        CoinSaleInventory.objects.filter(pk="relaxia-retail").update(reserved_units=0)
        self.assertEqual(self.redeem(self.a_token).status_code,503)
        self.assert_unchanged()
    def test_redeem_once_and_receipt_never_leaks_code(self):
        first=self.redeem(self.a_token)
        self.assertEqual(first.status_code,200,first.content)
        self.assertEqual(first.json()["coins"],107)
        second=self.redeem(self.a_token)
        self.assertEqual(second.status_code,200)
        self.assertEqual(first.json()["reference"],second.json()["reference"])
        self.assertEqual(self.redeem(self.b_token).status_code,404)
        w=Wallet.objects.get(user=self.a)
        self.assertEqual((w.balance_cents,w.earned_coins,w.withdrawable()),(307,25,25))
        stock=CoinSaleInventory.objects.get()
        self.assertEqual((stock.reserved_units,stock.issued_units,stock.available_units),(0,107,999893))
        self.assertEqual(UserNotification.objects.filter(user=self.a,reference=str(self.claim.pk)).count(),1)
        receipt=self.client.get("/api/retail/receipts",HTTP_AUTHORIZATION="Bearer "+self.a_token)
        self.assertEqual(receipt.status_code,200)
        self.assertEqual(receipt.json()["items"][0]["amount_minor"],100)
        self.assertNotIn(self.code,receipt.content.decode())
        self.assertNotIn(self.claim.code_digest,receipt.content.decode())
        other=self.client.get("/api/retail/receipts",HTTP_AUTHORIZATION="Bearer "+self.b_token)
        self.assertEqual(other.json()["items"],[])
    def test_malformed_code_rejected(self):
        self.assertNotEqual(self.redeem(self.a_token,"wrong").status_code,200)
        self.assert_unchanged()
