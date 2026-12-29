import base64
import copy
import hmac
import json
import secrets
import tempfile
import unittest
from pathlib import Path

from shopify_redeem_sandbox import Lab, Pack, Rejected
from shopify_order_adapter import Adapter, VariantMapping, API_VERSION

GID = "gid://shopify/Order/123"
VARIANT = "gid://shopify/ProductVariant/12"
SHOP = "qa-relaxia-fixture.myshopify.com"

def bag(amount="1.00", code="EUR"):
    return {c: {"amount":amount,"currencyCode":code} for c in ("shopMoney","presentmentMoney")}

def fixture():
    return {"id":GID,"test":True,"cancelledAt":None,"displayFinancialStatus":"PAID",
            "refunds":[],"risk":{"recommendation":"ACCEPT"},"email":"buyer@example.invalid",
            "totalPriceSet":bag(),"currentTotalPriceSet":bag(),"totalReceivedSet":bag(),
            "totalRefundedSet":bag("0.00"),"totalOutstandingSet":bag("0.00"),
            "lineItems":{"pageInfo":{"hasNextPage":False},"nodes":[{"sku":"test-euro-one","quantity":1,"currentQuantity":1,"variant":{"id":VARIANT}}]},
            "transactions":[{"id":"gid://shopify/OrderTransaction/98","gateway":"shopify_payments","kind":"SALE","status":"SUCCESS","test":True,"amountSet":bag()}]}

class AdapterTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.lab = Lab(Path(self.tmp.name)/"lab.sqlite3",secrets.token_bytes(32),secrets.token_bytes(32),
                       (Pack("test-euro-one","test-variant-one",100,"EUR",107),),secrets.token_bytes(32),
                       support_email="test-support@relaxia-sandbox.invalid")
        self.secret, self.contact_key = secrets.token_bytes(32), secrets.token_bytes(32)
        self.canonical = fixture()
        self.calls = []
        self.verified = True
        self.response_error = False
        self.adapter=Adapter(self.lab,fixture_shop=SHOP,webhook_secret=self.secret,contact_key=self.contact_key,
                             mappings=(VariantMapping(VARIANT,"test-euro-one","test-variant-one",100),),
                             fetch_graphql=self.fetch,verify_contact=lambda s,g,e:self.verified)
    def fetch(self, shop, version, query, variables):
        self.calls.append((shop,version,variables))
        self.assertEqual((SHOP,API_VERSION,{"id":GID}),(shop,version,variables))
        return {"data":{"order":copy.deepcopy(self.canonical)}, **({"errors":[{"message":"fixture"}]} if self.response_error else {})}
    def send(self, raw=None, overrides=None, delivery="event-1"):
        raw = raw or b'{"id":123,"total_price":"999.00","email":"untrusted@example.invalid"}'
        h = {"X-Shopify-Shop-Domain":SHOP,"X-Shopify-Topic":"orders/paid","X-Shopify-Api-Version":API_VERSION,
             "X-Shopify-Webhook-Id":delivery,"X-Shopify-Hmac-Sha256":base64.b64encode(hmac.digest(self.secret,raw,"sha256")).decode()}
        h.update(overrides or {})
        return self.adapter.ingest(raw,h)
    def test_verified_cent_amount_email_single_redemption(self):
        self.assertTrue(self.send())
        self.assertIsNone(self.send())
        self.assertIsNone(self.send(delivery="event-2"))
        ref=self.adapter.reconcile(GID,self.canonical).contact_ref
        result=self.lab.simulate_delivery(123,ref)
        self.assertEqual(result["units"],107)
        self.assertEqual(result["gross_minor"],100)
        self.assertTrue(self.lab.redeem("test-account-a",result["code"]))
        self.assertFalse(self.lab.redeem("test-account-b",result["code"]))
        self.assertEqual(self.lab.purchased_units("test-account-a"),107)
        self.assertEqual(self.lab.purchased_units("test-account-b"),0)
    def test_reject_invalid_headers_before_fetch(self):
        for change in ({"X-Shopify-Hmac-Sha256":"bogus"},{"X-Shopify-Shop-Domain":"another.myshopify.com"},
                       {"X-Shopify-Topic":"orders/create"},{"X-Shopify-Api-Version":"2025-01"},
                       {"X-Shopify-Webhook-Id":""},{"x-shopify-topic":"orders/paid"}):
            with self.subTest(change=change),self.assertRaises(Rejected):self.send(overrides=change)
        self.assertEqual(self.calls,[])
    def test_duplicate_json_and_invalid_id(self):
        for raw in (b'{"id":123,"id":456}',b'{"id":true}',b'{"id":-1}',b'[]',b'{'):
            with self.subTest(raw=raw),self.assertRaises(Rejected):self.send(raw=raw)
        self.assertEqual(self.calls,[])
    def test_reject_ineligible_order_states(self):
        for change in ({"test":False},{"cancelledAt":"2026-12-29"},{"displayFinancialStatus":"AUTHORIZED"},
                       {"refunds":[{"id":"refund"}]},{"risk":{"recommendation":"INVESTIGATE"}},
                       {"id":"gid://shopify/Order/456"},{"email":None},{"totalOutstandingSet":bag("0.01")},
                       {"totalRefundedSet":bag("0.01")},{"totalReceivedSet":bag("0.99")},
                       {"currentTotalPriceSet":bag("0.50")},{"totalPriceSet":bag("1.00","USD")}):
            self.canonical={**fixture(),**change}
            with self.subTest(change=change),self.assertRaises(Rejected):self.send()
        self.assertEqual(self.lab.purchased_units("test-account-a"),0)
    def test_reject_line_and_transaction_mismatch(self):
        for key,value in (("sku","unknown"),("quantity",2),("currentQuantity",0),("variant",{"id":"gid://shopify/ProductVariant/13"})):
            self.canonical=fixture(); self.canonical["lineItems"]["nodes"][0][key]=value
            with self.subTest(key=key),self.assertRaises(Rejected):self.send()
        for key,value in (("gateway","manual"),("status","PENDING"),("kind","AUTHORIZATION"),("test",False),
                          ("amountSet",bag("0.10")),("id","bad")):
            self.canonical=fixture(); self.canonical["transactions"][0][key]=value
            with self.subTest(key=key),self.assertRaises(Rejected):self.send()
        self.canonical=fixture(); self.canonical["transactions"]*=2
        with self.assertRaises(Rejected):self.send()
        self.canonical=fixture(); self.canonical["lineItems"]["pageInfo"]["hasNextPage"]=True
        with self.assertRaises(Rejected):self.send()
    def test_payment_and_contact_not_ready(self):
        self.response_error=True
        with self.assertRaises(Rejected):self.send()
        self.response_error=False; self.verified=False
        with self.assertRaises(Rejected):self.send()
        self.verified=True
        self.assertTrue(self.send())
    def test_authorization_plus_capture_counts_only_capture(self):
        self.canonical["transactions"][0]["kind"]="AUTHORIZATION"
        cap=copy.deepcopy(self.canonical["transactions"][0])
        cap.update(id="gid://shopify/OrderTransaction/99",kind="CAPTURE")
        self.canonical["transactions"].append(cap)
        self.assertTrue(self.send())

if __name__ == "__main__":
    unittest.main()
