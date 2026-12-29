"""Offline full-catalog checkout regression. Test-only tiers and accounts.

The ECB-based rate is indicative only; no production price mapping.
No actual Shopify checkout, mail transmission, or wallet mutation.
"""
from email.parser import BytesParser
from email.policy import default
from dataclasses import replace
from pathlib import Path
import base64
import hmac
import json
import secrets
import tempfile
import unittest

from shopify_redeem_sandbox import Lab, Pack, OrderTruth, Rejected, SHOP

from catalog_price_review import EUR_TIERS as TIERS, REFERENCE, IndicativeRate
from decimal import Decimal
from datetime import date

class ReusableCatalogFlow(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.key = secrets.token_bytes(32)
        self.packs = tuple(Pack(f"test-pack-{e}", f"test-variant-{e}", e*100, "EUR", REFERENCE.units(e)) for e in TIERS)
        self.lab = Lab(Path(self.tmp.name)/"catalog.sqlite3", self.key, secrets.token_bytes(32),
                       self.packs, secrets.token_bytes(32), clock=lambda: 2000000,
                       support_email="test-support@relaxia-sandbox.invalid")
    def ingest(self, order, delivery):
        body = json.dumps({"id":order.order_id}).encode()
        signature = base64.b64encode(hmac.digest(self.key, body, "sha256")).decode()
        return self.lab.ingest(body, signature, SHOP, "orders/paid", delivery, order)

    def test_all_eight_reusable_links_two_buyers_per_tier(self):
        codes = set()
        total = 0
        for pack in self.packs:
            for buyer, locale in ((1,"de"), (2,"en")):
                with self.subTest(variant=pack.variant, buyer=buyer):
                    order_id = pack.gross_minor*10+buyer
                    contact = f"test-contact-{order_id}"
                    account = f"test-account-{order_id}"
                    canonical = OrderTruth(order_id,None,None,pack.sku,pack.variant,
                                           pack.gross_minor,"EUR",pack.gross_minor,
                                           contact_ref=contact,contact_verified=True,locale=locale)
                    self.assertTrue(self.ingest(canonical, f"test-event-{order_id}"))
                    self.assertIsNone(self.ingest(canonical, f"test-event-{order_id}"))
                    self.assertIsNone(self.ingest(canonical, f"test-replay-{order_id}"))
                    self.assertIsNone(self.lab.simulate_delivery(order_id, "test-contact-unauthorized"))
                    self.assertEqual(self.lab.purchased_units(account), 0)
                    message = self.lab.simulate_delivery(order_id,contact)
                    self.assertIsNotNone(message)
                    self.assertNotIn(message["code"], codes)
                    codes.add(message["code"])
                    parsed = BytesParser(policy=default).parsebytes(message["email"]["mime_bytes"])
                    self.assertIn(message["code"], parsed.get_body(preferencelist=("plain",)).get_content())
                    self.assertIn(str(pack.units), parsed.get_body(preferencelist=("html",)).get_content())
                    self.assertEqual(message["gross_minor"], pack.gross_minor)
                    self.assertEqual(message["currency"], "EUR")
                    self.assertEqual(message["units"], pack.units)
                    self.assertTrue(self.lab.redeem(account,message["code"]))
                    self.assertFalse(self.lab.redeem(account,message["code"]))
                    self.assertFalse(self.lab.redeem("test-account-unauthorized",message["code"]))
                    self.assertEqual(self.lab.purchased_units(account),pack.units)
                    total += pack.units
        self.assertEqual(len(codes),16)
        stock = self.lab.inventory()
        self.assertEqual(stock["available"], 1000000-total)
        self.assertEqual(stock["redeemed"],total)
    def test_reference_currency_rate_and_immutable_quote_values(self):
        self.assertEqual([REFERENCE.units(t) for t in TIERS], [107,533,1066,2132,3732,5331,7997,12794])
        next_day = IndicativeRate(Decimal("1.20"),date(2026,12,30),"synthetic next rate")
        self.assertNotEqual(next_day.units(20), REFERENCE.units(20))
        self.assertEqual(self.packs[3].units,2132)
        for bad in (Decimal("NaN"),Decimal("Infinity"),Decimal("-1"),1.0662):
            with self.assertRaises(ValueError): IndicativeRate(bad,date(2026,12,29),"test")
        with self.assertRaises(ValueError): REFERENCE.units(2)

    def test_each_tier_rejects_amount_and_variant_mismatch(self):
        for i, pack in enumerate(self.packs):
            order = OrderTruth(i+1,None,None,pack.sku,pack.variant,pack.gross_minor,
                               "EUR",pack.gross_minor,contact_ref=f"test-contact-{i}",contact_verified=True)
            for n, bad in enumerate((replace(order,gross_minor=pack.gross_minor-1),
                                     replace(order,captured_minor=0),
                                     replace(order,variant="test-nonexistent"),
                                     replace(order,financial_status="pending"))):
                with self.subTest(pack=pack.variant, bad=n), self.assertRaises(Rejected):
                    self.ingest(bad, f"test-invalid-{i}-{n}")
            self.assertIsNone(self.lab.simulate_delivery(i+1, order.contact_ref))
        self.assertEqual(self.lab.inventory()["available"],1000000)

if __name__ == "__main__":
    unittest.main()
