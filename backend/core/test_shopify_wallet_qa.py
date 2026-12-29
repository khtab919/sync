"""Isolated Django wallet compatibility proof; never registered as a live route.

A fixture is based on the observed Shopify QA order (€1, 107 simulated units).
This exercises the *existing* Wallet implementation, not a production integration.
No secrets, mail, network calls, or actual account data are used.
"""
import hashlib
import hmac
import os
import secrets
from django.conf import settings
from django.contrib.auth import get_user_model
from django.db import connection, models, transaction
from django.test import TransactionTestCase, override_settings
from core.models import Wallet, Profile
from core.views import issue_token


def require_isolation():
    db=settings.DATABASES["default"]
    if os.environ.get("LAYALI_TESTING") != "1" or db["ENGINE"] != "django.db.backends.sqlite3" or not (db["NAME"] == ":memory:" or str(db["NAME"]).startswith("file:memorydb_")):
        raise RuntimeError("QA only; isolated in-memory test database required")


class QAClaim(models.Model):
    order_ref=models.CharField(max_length=80, unique=True)
    code_digest=models.CharField(max_length=64, unique=True)
    units=models.PositiveIntegerField(default=107)
    account=models.ForeignKey(settings.AUTH_USER_MODEL,on_delete=models.PROTECT,null=True)
    held=models.BooleanField(default=False)
    class Meta:
        app_label="core"
        db_table="qa_shopify_wallet_claim_only"
        managed=False


class QAWalletBridge:
    """Prototype claim/credit transaction; callable only from test runner."""
    def __init__(self):
        require_isolation()
        self.key=secrets.token_bytes(32)

    def digest(self, code):
        return hmac.new(self.key,code.encode(),hashlib.sha256).hexdigest()

    def issue(self, *, order_ref, captured_minor, currency, test, verified, refunded=False):
        require_isolation()
        # Inputs are explicitly synthetic; production provider proof must not
        # take a caller-supplied Boolean as proof of payment.
        if (test is not True or verified is not True or refunded is not False
                or currency!="EUR" or type(captured_minor) is not int or captured_minor!=100
                or not isinstance(order_ref,str) or not order_ref.startswith("fixture-order-")):
            return None
        code="QA-"+secrets.token_urlsafe(24)
        with transaction.atomic():
            _,created=QAClaim.objects.get_or_create(order_ref=order_ref,defaults={"code_digest":self.digest(code),"units":107})
        return code if created else None

    def redeem(self, actor, code, *, inject_failure=False):
        require_isolation()
        if not actor.is_active or actor.is_staff or not actor.username.startswith("qa-wallet-") or not str(code).startswith("QA-"):
            return False
        with transaction.atomic():
            claim=QAClaim.objects.select_for_update().filter(code_digest=self.digest(code),held=False,account__isnull=True).first()
            if claim is None:
                return False
            changed=QAClaim.objects.filter(pk=claim.pk,account__isnull=True,held=False).update(account=actor)
            if changed != 1:
                return False
            wallet=Wallet.objects.select_for_update().get(user=actor)
            wallet.balance_cents += claim.units
            wallet.save(update_fields=["balance_cents"])
            if inject_failure:
                raise RuntimeError("simulated wallet failure")
            return True


@override_settings(SECURE_SSL_REDIRECT=False,PASSWORD_HASHERS=["django.contrib.auth.hashers.MD5PasswordHasher"])
class ShopifyWalletCompatibilityQA(TransactionTestCase):
    @classmethod
    def setUpClass(cls):
        super().setUpClass()
        require_isolation()
        with connection.schema_editor() as editor: editor.create_model(QAClaim)
    @classmethod
    def tearDownClass(cls):
        try:
            with connection.schema_editor() as editor: editor.delete_model(QAClaim)
        finally:
            super().tearDownClass()
    def setUp(self):
        QAClaim.objects.all().delete()
        self.bridge=QAWalletBridge()
        self.user=get_user_model().objects.create_user(username="qa-wallet-a",email="qa-wallet-a@example.invalid",password="fixture-only-password")
        self.other=get_user_model().objects.create_user(username="qa-wallet-b",email="qa-wallet-b@example.invalid",password="fixture-only-password")
        for person in (self.user,self.other):
            Profile.objects.create(user=person,publishing_allowed=True)
            Wallet.objects.create(user=person,balance_cents=200,earned_coins=25)
    def tearDown(self):
        QAClaim.objects.all().delete()
    def issue(self, **options):
        args=dict(order_ref="fixture-order-1001",captured_minor=100,currency="EUR",test=True,verified=True)
        args.update(options)
        return self.bridge.issue(**args)
    def test_single_credit_and_no_withdrawable_increase(self):
        code=self.issue()
        self.assertIsNotNone(code)
        self.assertIsNone(self.issue())
        self.assertTrue(self.bridge.redeem(self.user,code))
        self.assertFalse(self.bridge.redeem(self.user,code))
        self.assertFalse(self.bridge.redeem(self.other,code))
        w=Wallet.objects.get(user=self.user)
        self.assertEqual((w.balance_cents,w.earned_coins,w.withdrawable()),(307,25,25))
        self.assertEqual(Wallet.objects.get(user=self.other).balance_cents,200)
        self.assertEqual(QAClaim.objects.count(),1)
        token=issue_token(self.user)
        resp=self.client.get("/api/wallet",HTTP_AUTHORIZATION="Bearer "+token)
        self.assertEqual(resp.status_code,200)
        payload=resp.json()
        self.assertEqual(payload["withdrawable_coins"],25)
    def test_incomplete_wrong_currency_and_real_order_rejected(self):
        for args in ({"test":False},{"verified":False},{"captured_minor":99},{"currency":"USD"},{"refunded":True},{"order_ref":"real-order"}):
            with self.subTest(args=args): self.assertIsNone(self.issue(**args))
        self.assertEqual(QAClaim.objects.count(),0)
    def test_held_claim_cannot_redeem(self):
        code=self.issue()
        QAClaim.objects.update(held=True)
        self.assertFalse(self.bridge.redeem(self.user,code))
        self.assertEqual(Wallet.objects.get(user=self.user).balance_cents,200)
    def test_atomic_rollback_then_retry(self):
        code=self.issue()
        with self.assertRaises(RuntimeError):
            self.bridge.redeem(self.user,code,inject_failure=True)
        self.assertIsNone(QAClaim.objects.get().account_id)
        self.assertEqual(Wallet.objects.get(user=self.user).balance_cents,200)
        self.assertTrue(self.bridge.redeem(self.user,code))
        self.assertEqual(Wallet.objects.get(user=self.user).balance_cents,307)
