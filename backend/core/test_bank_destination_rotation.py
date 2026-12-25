"""Synthetic bank pairs only; never require actual bank details or payment."""
from decimal import Decimal
from types import SimpleNamespace
from unittest.mock import patch
from django.test import RequestFactory, SimpleTestCase
from django.utils import timezone
from . import bank_transfer, commerce
from .views import ApiError


def synthetic_iban(account):
    base = "TR00" + str(account).zfill(22)
    body = base[4:] + "292700"
    return "TR" + str(98 - int(body) % 97).zfill(2) + base[4:]


class BankDestinationRotationTests(SimpleTestCase):
    old, new = synthetic_iban(123456), synthetic_iban(654321)
    old_name, new_name = "Synthetic Old Recipient", "Synthetic New Recipient"

    def setUp(self):
        self.env = patch.dict("os.environ", {}, clear=True)
        self.env.start()
        self.addCleanup(self.env.stop)
        self.legacy = patch.multiple(bank_transfer, IBAN=self.old, BENEFICIARY=self.old_name)
        self.legacy.start()
        self.addCleanup(self.legacy.stop)

    def row(self, dest, method="banktr"):
        return SimpleNamespace(pk="synthetic-quote", method=method,
            user_id=12, amount_cents=1500, bonus_cents=0, destination=dest,
            payment_amount=Decimal("500.00"), payment_currency="TRY",
            expires_at=timezone.now())

    def serialize(self, dest, method="banktr"):
        request = RequestFactory().get("/")
        with patch.object(commerce.signing, "dumps", return_value="synthetic-grant"):
            return commerce.quote_json(self.row(dest, method), request)

    def configured(self, recipient=None, iban=None):
        import os
        os.environ[bank_transfer.BANK_IBAN_ENV] = self.new if iban is None else iban
        os.environ[bank_transfer.BANK_RECIPIENT_ENV] = self.new_name if recipient is None else recipient

    def test_unconfigured_preserves_legacy(self):
        self.assertEqual(bank_transfer.configured_destination(), (self.old, self.old_name))
        self.assertEqual(self.serialize(self.old)["beneficiary"], self.old_name)

    def test_rotation_serializes_original_destination_and_beneficiary(self):
        self.configured()
        self.assertEqual(bank_transfer.configured_destination(), (self.new, self.new_name))
        old = self.serialize(self.old)
        new = self.serialize(self.new)
        self.assertEqual((old["destination"], old["beneficiary"]), (self.old, self.old_name))
        self.assertEqual((new["destination"], new["beneficiary"]), (self.new, self.new_name))
        self.assertEqual(self.serialize("synthetic-non-bank", "usdt")["beneficiary"], "")

    def test_partial_or_invalid_configuration_fails_closed_for_new_quotes(self):
        import os
        os.environ[bank_transfer.BANK_IBAN_ENV] = self.new
        self.assertIsNone(bank_transfer.configured_destination())
        self.assertEqual(self.serialize(self.old)["beneficiary"], self.old_name)
        self.configured(iban="TR00" + "0"*22)
        self.assertIsNone(bank_transfer.configured_destination())
        self.configured(recipient="bad\nname")
        self.assertIsNone(bank_transfer.configured_destination())

    def test_no_relabeling_or_unknown_historic_recipient(self):
        self.configured(iban=self.old)
        self.assertIsNone(bank_transfer.configured_destination())
        self.assertEqual(self.serialize(self.old)["beneficiary"], self.old_name)
        self.configured()
        with self.assertRaises(ApiError):
            self.serialize(synthetic_iban(111111))


# End-to-end synthetic endpoint tests. The DB is Django's isolated test DB.
from django.contrib.auth import get_user_model
from django.test import TestCase, override_settings
from .models import Profile, TopUpQuote, Wallet
from .views import issue_token


@override_settings(SECURE_SSL_REDIRECT=False, ALLOWED_HOSTS=["testserver"])
class BankDestinationRotationApiTests(TestCase):
    old, new = synthetic_iban(123456), synthetic_iban(654321)
    old_name, new_name = "Synthetic Old Recipient", "Synthetic New Recipient"

    def setUp(self):
        import os
        self.env = patch.dict(os.environ)
        self.env.start()
        self.addCleanup(self.env.stop)
        os.environ.pop(bank_transfer.BANK_IBAN_ENV, None)
        os.environ.pop(bank_transfer.BANK_RECIPIENT_ENV, None)
        self.legacy = patch.multiple(bank_transfer, IBAN=self.old, BENEFICIARY=self.old_name)
        self.legacy.start()
        self.addCleanup(self.legacy.stop)
        self.rate = patch.object(bank_transfer, "transfer_rate", return_value=Decimal("32.50"))
        self.mock_rate = self.rate.start()
        self.addCleanup(self.rate.stop)
        self.customer = get_user_model().objects.create_user(username="bank_rotation_synthetic")
        Profile.objects.create(user=self.customer)
        Wallet.objects.create(user=self.customer, balance_cents=100)
        self.auth = {"HTTP_AUTHORIZATION": "Bearer " + issue_token(self.customer)}

    def quote(self):
        return self.client.post("/api/topup-quotes", {"method":"banktr","amount_cents":1000},
                                content_type="application/json", **self.auth)

    def test_rotation_creates_new_quote_without_modifying_old(self):
        import os
        old_response = self.quote()
        self.assertEqual(old_response.status_code, 201)
        old = old_response.json()
        self.assertEqual((old["destination"], old["beneficiary"]), (self.old, self.old_name))
        os.environ[bank_transfer.BANK_IBAN_ENV] = self.new
        os.environ[bank_transfer.BANK_RECIPIENT_ENV] = self.new_name
        response = self.quote()
        self.assertEqual(response.status_code, 201)
        new = response.json()
        self.assertNotEqual(old["id"], new["id"])
        self.assertEqual((new["destination"], new["beneficiary"]), (self.new, self.new_name))
        self.assertEqual(new["payment_amount"], old["payment_amount"])
        self.assertEqual(self.quote().json()["id"], new["id"])
        self.assertEqual(TopUpQuote.objects.get(pk=old["id"]).destination, self.old)
        historical = commerce.quote_json(TopUpQuote.objects.get(pk=old["id"]), RequestFactory().get("/"))
        self.assertEqual((historical["destination"], historical["beneficiary"]), (self.old, self.old_name))
        self.assertEqual(Wallet.objects.get(user=self.customer).balance_cents, 100)
        self.assertEqual(self.mock_rate.call_count, 2)

    def test_partial_configuration_disables_new_bank_quotes_only(self):
        import os
        self.assertEqual(self.quote().status_code, 201)
        os.environ[bank_transfer.BANK_IBAN_ENV] = self.new
        info = self.client.get("/api/payment-info", **self.auth).json()
        self.assertFalse(info["banktr_enabled"])
        self.assertEqual(self.quote().status_code, 409)
        self.assertEqual(TopUpQuote.objects.filter(user=self.customer).count(), 1)
        self.assertEqual(Wallet.objects.get(user=self.customer).balance_cents, 100)
