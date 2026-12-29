"""Synthetic tests only; no network or actual processor."""
import base64
from concurrent.futures import ThreadPoolExecutor
from dataclasses import replace
import hmac
import json
from pathlib import Path
import secrets
import sqlite3
import tempfile
import unittest

from shopify_redeem_sandbox import Lab, Pack, Quote, OrderTruth, Rejected, SHOP

class RedeemTests(unittest.TestCase):
    def setUp(self):
        self.tmp=tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.path=Path(self.tmp.name)/"sandbox.sqlite3"
        self.key=secrets.token_bytes(32)
        self.code_key=secrets.token_bytes(32)
        self.pack=Pack("test-coins-500", "test-variant-1", 499, "EUR", 500)
        self.now=1000000
        self.lab=Lab(self.path,self.key,self.code_key,(self.pack,),secrets.token_bytes(32),clock=lambda:self.now)
        self.quote=Quote(1,"test-quote-1","test-account-owner",self.pack.sku,self.pack.variant,499,"EUR",500)
        self.lab.bind_synthetic_quote(self.quote)
        self.truth=OrderTruth(1,self.quote.quote_id,self.quote.account,self.pack.sku,self.pack.variant,499,"EUR",499,contact_ref="test-contact-owner",contact_verified=True)

    def sign(self,body):
        return base64.b64encode(hmac.digest(self.key,body,"sha256")).decode()

    def ingest(self,truth=None, topic="orders/paid",delivery="test-delivery-1",shop=SHOP,body=None,signature=None):
        truth=self.truth if truth is None else truth
        field="id" if topic in {"orders/paid","orders/cancelled"} else "order_id"
        body=json.dumps({field:truth.order_id}).encode() if body is None else body
        return self.lab.ingest(body,self.sign(body) if signature is None else signature,shop,topic,delivery,truth)

    def send(self,truth=None,**args):
        truth=self.truth if truth is None else truth
        result=self.ingest(truth,**args)
        if result is not True:
            return None
        message=self.lab.simulate_delivery(truth.order_id,truth.contact_ref)
        self.assertIsNotNone(message)
        return message["code"]

    def assert_no_credits(self):
        self.assertEqual(self.lab.purchased_units("test-account-owner"),0)
        with sqlite3.connect(self.path) as db:
            self.assertEqual(db.execute("SELECT COUNT(*) FROM purchase_ledger").fetchone()[0],0)

    def test_tampered_hmac_rejected_without_state(self):
        body=b'{"id":1}'
        with self.assertRaisesRegex(Rejected,'bad_signature'):
            self.send(body=b'{"id":2}',signature=self.sign(body))
        with self.assertRaisesRegex(Rejected,'bad_signature'):
            self.send(body=body,signature="not-a-signature!")
        self.assert_no_credits()

    def test_wrong_shop_topic_and_duplicate_json(self):
        for args in ({"shop":"wrong.invalid"},{"topic":"orders/create"},{"body":b'{"id":1,"id":2}'}):
            with self.subTest(args=args),self.assertRaises(Rejected):
                self.send(**args)
        self.assert_no_credits()

    def test_requires_canonical_test_order_and_capture(self):
        for change in (dict(test=False),dict(financial_status="pending"),dict(captured_minor=0),
                       dict(payment_source="manual_mark_paid"),dict(line_count=2),dict(quantity=2),dict(contact_verified=False)):
            with self.subTest(change=change),self.assertRaises(Rejected):
                self.send(replace(self.truth,**change))
        self.assert_no_credits()

    def test_quote_amount_currency_sku_variant_account_and_order_match(self):
        for change in (dict(quote_id="test-wrong"),dict(account="test-account-other"),
                       dict(sku="test-wrong"),dict(variant="test-wrong"),dict(gross_minor=500),
                       dict(currency="USD"),dict(order_id=991)):
            with self.subTest(change=change),self.assertRaises(Rejected):
                self.send(replace(self.truth,**change))
        self.assert_no_credits()

    def test_duplicate_events_never_reissue_or_credit_without_redeem(self):
        code=self.send()
        self.assertTrue(code.startswith("RC-"))
        self.assertIsNone(self.send())
        self.assertIsNone(self.send(delivery="test-delivery-2"))
        self.assert_no_credits()
        with sqlite3.connect(self.path) as db:
            digest,status=db.execute("SELECT code_hash,status FROM claims").fetchone()
            self.assertEqual(status,'ready')
            self.assertNotEqual(digest,code.encode())
            self.assertEqual(digest,hmac.digest(self.code_key,code.encode(),"sha256"))
            self.assertEqual(db.execute("SELECT COUNT(*) FROM claims").fetchone()[0],1)
        self.assertNotIn(code.encode(),self.path.read_bytes())

    def test_same_delivery_changed_payload_or_topic_rejected(self):
        self.send()
        with self.assertRaisesRegex(Rejected,"delivery_id_conflict"):
            self.send(body=b'{ "id": 1 }')
        with self.assertRaisesRegex(Rejected,"delivery_id_conflict"):
            self.send(replace(self.truth,review_state="refund_pending"),topic="refunds/create")

    def test_account_bound_code_rejects_wrong_account_and_reuse(self):
        code=self.send()
        self.assertFalse(self.lab.redeem("test-account-other",code))
        self.assertTrue(self.lab.redeem("test-account-owner",code))
        self.assertFalse(self.lab.redeem("test-account-owner",code))
        self.assertEqual(self.lab.purchased_units("test-account-owner"),500)
        self.assertEqual(self.lab.purchased_units("test-account-other"),0)

    def test_race_account_bound_redeem_single_ledger_row(self):
        code=self.send()
        with ThreadPoolExecutor(max_workers=8) as pool:
            results=list(pool.map(lambda _:self.lab.redeem("test-account-owner",code), range(8)))
        self.assertEqual(sum(results),1)
        self.assertEqual(self.lab.purchased_units("test-account-owner"),500)

    def external(self, order=2, contact_verified=True):
        return OrderTruth(order,None,None,self.pack.sku,self.pack.variant,499,"EUR",499,
                          contact_ref="test-contact-external",contact_verified=contact_verified)

    def test_external_link_requires_verified_contact_and_catalog(self):
        truth=self.external(contact_verified=False)
        with self.assertRaisesRegex(Rejected,"order_contact_not_verified"):
            self.send(truth)
        with self.assertRaisesRegex(Rejected,"external_catalog_or_contact_mismatch"):
            self.send(replace(truth,sku="test-wrong",contact_verified=True))
        with self.assertRaisesRegex(Rejected, "order_quote_mismatch"):
            self.send(replace(truth,account="test-account-other",quote_id="test-fake",contact_verified=True))
        # Only the canonical captured order and trusted catalog can issue a code.
        code=self.send(self.external())
        self.assertTrue(code)
        self.assert_no_credits()

    def test_external_link_first_authenticated_redeemer_atomically_binds(self):
        code=self.send(self.external())
        a,b="test-account-first","test-account-second"
        with ThreadPoolExecutor(max_workers=2) as pool:
            results=list(pool.map(lambda account:self.lab.redeem(account,code),(a,b)))
        self.assertEqual(sum(results),1)
        self.assertEqual(self.lab.purchased_units(a)+self.lab.purchased_units(b),500)
        self.assertFalse(self.lab.redeem(a,code))
        self.assertFalse(self.lab.redeem(b,code))
        self.assertIsNone(self.send(self.external(),delivery="test-delivery-2"))
        # A new customer/order from same reusable package link can get its own code.
        different=self.send(self.external(order=3),delivery="test-delivery-3")
        self.assertNotEqual(different,code)

    def test_refund_before_redemption_holds_code_and_replayed_paid_event(self):
        code=self.send()
        pending=replace(self.truth,review_state="refund_pending")
        self.assertIsNone(self.send(pending,topic="refunds/create",delivery="test-refund-1"))
        self.assertFalse(self.lab.redeem(self.quote.account,code))
        self.assertIsNone(self.send(delivery="test-delivery-2"))
        self.assert_no_credits()
        with sqlite3.connect(self.path) as db:
            self.assertEqual(db.execute("SELECT reason,credited FROM review_queue").fetchone(),("refund_pending",0))

    def test_dispute_after_redemption_flags_once_without_silent_debit(self):
        code=self.send()
        self.assertTrue(self.lab.redeem(self.quote.account,code))
        disputed=replace(self.truth,review_state="disputed")
        self.send(disputed,topic="disputes/create",delivery="test-dispute-1")
        self.send(disputed,topic="disputes/create",delivery="test-dispute-1")
        self.send(disputed,topic="disputes/update",delivery="test-dispute-2")
        self.assertEqual(self.lab.purchased_units(self.quote.account),500)
        self.assertFalse(self.lab.redeem(self.quote.account,code))
        with sqlite3.connect(self.path) as db:
            self.assertEqual(db.execute("SELECT reason,credited FROM review_queue").fetchall(),[("disputed",1)])

    def test_refund_arrives_before_paid_external_order_creates_hold(self):
        truth=self.external()
        self.send(replace(truth,review_state="refund_pending"),topic="refunds/create",delivery="test-refund-1")
        self.assertIsNone(self.send(truth,delivery="test-delivery-2"))
        self.assert_no_credits()
        with sqlite3.connect(self.path) as db:
            self.assertEqual(db.execute("SELECT COUNT(*) FROM claims").fetchone()[0],0)

    def test_invalid_refund_state_cannot_revoke_valid_claim(self):
        code=self.send()
        with self.assertRaisesRegex(Rejected,"canonical_review_state_required"):
            self.send(topic="refunds/create",delivery="test-refund-1")
        self.assertTrue(self.lab.redeem(self.quote.account,code))

    def test_outbox_failure_retry_resend_same_code_no_second_charge(self):
        self.assertIs(self.ingest(), True)
        self.assertEqual(self.lab.order_status(1,"test-contact-owner"),{"delivery_status":"queued","attempts":0})
        self.assertIsNone(self.lab.order_status(1,"test-contact-wrong"))
        self.assertIsNone(self.lab.simulate_delivery(1,"test-contact-wrong"))
        with sqlite3.connect(self.path) as db:
            encrypted=db.execute("SELECT ciphertext FROM outbox").fetchone()[0]
            code_hash=db.execute("SELECT code_hash FROM claims").fetchone()[0]
        self.assertIsNone(self.lab.simulate_delivery(1,"test-contact-owner",succeeded=False))
        self.assertEqual(self.lab.order_status(1,"test-contact-owner"),{"delivery_status":"failed","attempts":1})
        self.assertIsNone(self.lab.simulate_delivery(1,"test-contact-owner"))
        self.assertIsNone(self.ingest(delivery="test-delivery-2"))
        self.now += 61
        first=self.lab.simulate_delivery(1,"test-contact-owner")
        self.assertEqual(first["order_id"],1)
        self.assertEqual(first["units"],500)
        self.assertEqual(first["gross_minor"],499)
        self.assertEqual(first["receipt_reference"],"test-receipt-1")
        self.assertEqual(hmac.digest(self.code_key,first["code"].encode(),"sha256"),code_hash)
        self.now += 61
        self.assertIsNone(self.lab.simulate_delivery(1,"test-contact-owner"))
        second=self.lab.simulate_delivery(1,"test-contact-owner",resend=True)
        self.assertEqual(first,second)
        with sqlite3.connect(self.path) as db:
            self.assertEqual(db.execute("SELECT ciphertext FROM outbox").fetchone()[0],encrypted)
        self.assert_no_credits()
        self.assertTrue(self.lab.redeem(self.quote.account,first["code"]))
        self.assertIsNone(self.lab.simulate_delivery(1,"test-contact-owner",resend=True))
        with sqlite3.connect(self.path) as db:
            self.assertEqual(db.execute("SELECT ciphertext FROM outbox").fetchone()[0],None)

    def test_delivery_expiration_and_refund_do_not_regenerate_code(self):
        self.assertIs(self.ingest(),True)
        self.now += 86401
        self.assertIsNone(self.lab.simulate_delivery(1,"test-contact-owner"))
        self.assertEqual(self.lab.order_status(1,"test-contact-owner"),{"delivery_status":"expired","attempts":0})
        self.assertIsNone(self.ingest(delivery="test-delivery-2"))
        self.assert_no_credits()
        truth=self.external()
        self.assertIs(self.ingest(truth,delivery="test-paid-3"),True)
        self.ingest(replace(truth,review_state="refund_pending"),topic="refunds/create",delivery="test-hold-4")
        self.assertIsNone(self.lab.simulate_delivery(2,truth.contact_ref))
        with sqlite3.connect(self.path) as db:
            self.assertEqual(db.execute("SELECT status,ciphertext FROM outbox WHERE order_id=2").fetchone(),("held",None))

    def test_concurrent_distinct_paid_deliveries_single_claim_and_outbox(self):
        with ThreadPoolExecutor(max_workers=6) as pool:
            results=list(pool.map(lambda i:self.ingest(delivery=f"test-raced-delivery-{i}"),range(6)))
        self.assertEqual(sum(item is True for item in results),1)
        with sqlite3.connect(self.path) as db:
            self.assertEqual(db.execute("SELECT COUNT(*) FROM claims").fetchone()[0],1)
            self.assertEqual(db.execute("SELECT COUNT(*) FROM outbox").fetchone()[0],1)
            self.assertEqual(db.execute("SELECT COUNT(*) FROM deliveries").fetchone()[0],6)
        self.assert_no_credits()

    def test_refund_redeem_race_serializes_to_one_consistent_outcome(self):
        code=self.send()
        with ThreadPoolExecutor(max_workers=2) as pool:
            redemption=pool.submit(self.lab.redeem,self.quote.account,code)
            hold=pool.submit(self.ingest,replace(self.truth,review_state="refund_pending"),topic="refunds/create",delivery="test-raced-refund")
            credited=redemption.result()
            hold.result()
        self.assertEqual(self.lab.purchased_units(self.quote.account),500 if credited else 0)
        self.assertFalse(self.lab.redeem(self.quote.account,code))
        with sqlite3.connect(self.path) as db:
            self.assertEqual(db.execute("SELECT reason,credited FROM review_queue").fetchone(),("refund_pending",int(credited)))
            self.assertEqual(db.execute("SELECT status,ciphertext FROM outbox").fetchone(),("held",None))

    def test_tampered_encrypted_outbox_never_delivers_plaintext(self):
        from cryptography.exceptions import InvalidTag
        self.assertIs(self.ingest(),True)
        with sqlite3.connect(self.path) as db:
            ciphertext=db.execute("SELECT ciphertext FROM outbox").fetchone()[0]
            modified=bytes([ciphertext[0]^1])+ciphertext[1:]
            db.execute("UPDATE outbox SET ciphertext=?",(modified,))
        with self.assertRaises(InvalidTag):
            self.lab.simulate_delivery(1,"test-contact-owner")
        self.assertEqual(self.lab.order_status(1,"test-contact-owner"),{"delivery_status":"queued","attempts":0})
        self.assert_no_credits()

if __name__=="__main__":
    unittest.main()
