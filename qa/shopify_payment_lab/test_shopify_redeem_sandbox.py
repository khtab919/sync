"""Synthetic tests only; no network or actual processor."""
import base64
from email.parser import BytesParser
from email.policy import default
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
from redemption_email_renderer import _render, FIELDS

class RedeemTests(unittest.TestCase):
    def setUp(self):
        self.tmp=tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.path=Path(self.tmp.name)/"sandbox.sqlite3"
        self.key=secrets.token_bytes(32)
        self.code_key=secrets.token_bytes(32)
        self.pack=Pack("test-coins-500", "test-variant-1", 499, "EUR", 500)
        self.now=1000000
        self.lab=Lab(self.path,self.key,self.code_key,(self.pack,),secrets.token_bytes(32),clock=lambda:self.now,
            support_email='test-support@relaxia-sandbox.invalid')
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

    def test_bilingual_mime_uses_exact_paid_order_and_local_inline_image(self):
        for truth,amount,subject,preview,heading in (
            (replace(self.truth,locale="de"),"4,99 €","[VORSCHAU] Dein Relaxia-Guthabencode ist da","DESIGNVORSCHAU · KEIN GÜLTIGER CODE","Ein Geschenk für dich."),
            (replace(self.external(),locale="en"),"€4.99","[PREVIEW] Your Relaxia credit redemption code","DESIGN PREVIEW · CODE NOT VALID","A little joy, just for you."),
        ):
            with self.subTest(locale=truth.locale):
                self.assertIs(self.ingest(truth,delivery=f"test-paid-{truth.order_id}"),True)
                message=self.lab.simulate_delivery(truth.order_id,truth.contact_ref)
                mail=message["email"]
                parsed=BytesParser(policy=default).parsebytes(mail["mime_bytes"])
                self.assertEqual(str(parsed["Subject"]),subject)
                self.assertEqual(parsed.get_content_type(),"multipart/alternative")
                self.assertIsNone(parsed["To"])
                self.assertIsNone(parsed["From"])
                for part in ("plain","html"):
                    content=parsed.get_body(preferencelist=(part,)).get_content()
                    for value in (amount,"500",f"test-receipt-{truth.order_id}",message["code"],
                                  "test-support@relaxia-sandbox.invalid",preview):
                        self.assertTrue(value in content, "missing verified order/template field")
                    self.assertFalse("{{" in content or "{%" in content)
                self.assertIn(heading,mail["html"])
                self.assertNotIn(message["code"],str(parsed["Subject"]))
                self.assertNotIn("https://",mail["html"])
                self.assertIn('src="cid:relaxia-hero"',mail["html"])
                images=[part for part in parsed.walk() if part.get_content_maintype()=="image"]
                self.assertEqual(len(images),1)
                self.assertEqual(images[0].get_content_type(),"image/jpeg")
                self.assertEqual(images[0]["Content-ID"],"<relaxia-hero>")
                self.assertEqual(images[0].get_content_disposition(),"inline")
                self.assertEqual(images[0].get_payload(decode=True),(Path(__file__).parent/"redemption_email/relaxia-hero.jpg").read_bytes())
                self.assertNotIn(message["code"].encode(),self.path.read_bytes())
        self.assert_no_credits()

    def test_failed_delivery_and_resend_keep_original_locale_mime_and_code(self):
        truth=replace(self.truth,locale="de")
        self.assertIs(self.ingest(truth),True)
        self.assertIsNone(self.lab.simulate_delivery(1,truth.contact_ref,succeeded=False))
        self.now+=61
        first=self.lab.simulate_delivery(1,truth.contact_ref)
        self.assertEqual(first["locale"],"de")
        self.assertIsNone(self.ingest(replace(truth,locale="en"),delivery="test-replay-locale"))
        self.now+=61
        resend=self.lab.simulate_delivery(1,truth.contact_ref,resend=True)
        self.assertTrue(first["code"]==resend["code"],"resent code changed")
        self.assertTrue(first["email"]["mime_bytes"]==resend["email"]["mime_bytes"],"resent MIME changed")
        self.assertEqual(resend["locale"],"de")
        with sqlite3.connect(self.path) as db:
            self.assertEqual(db.execute("SELECT COUNT(*) FROM claims").fetchone()[0],1)
            self.assertEqual(db.execute("SELECT COUNT(*) FROM outbox").fetchone()[0],1)
        self.assert_no_credits()

    def test_unsupported_locale_rejected_before_issuance(self):
        with self.assertRaisesRegex(Rejected,"unsupported_email_locale"):
            self.ingest(replace(self.truth,locale="ar"))
        with sqlite3.connect(self.path) as db:
            self.assertEqual(db.execute("SELECT COUNT(*) FROM claims").fetchone()[0],0)
            self.assertEqual(db.execute("SELECT COUNT(*) FROM outbox").fetchone()[0],0)

    def test_missing_explicit_support_blocks_render_without_consuming_attempt(self):
        self.lab.support_email=None
        self.assertIs(self.ingest(),True)
        with self.assertRaisesRegex(Rejected,"verified_synthetic_support_required"):
            self.lab.simulate_delivery(1,self.truth.contact_ref)
        self.assertEqual(self.lab.order_status(1,self.truth.contact_ref),{"delivery_status":"queued","attempts":0})
        self.lab.support_email="test-support@relaxia-sandbox.invalid"
        self.assertIsNotNone(self.lab.simulate_delivery(1,self.truth.contact_ref))
        self.assert_no_credits()
        with self.assertRaisesRegex(Rejected,"synthetic_support_email_required"):
            Lab(Path(self.tmp.name)/"wrong-support.sqlite3",secrets.token_bytes(32),secrets.token_bytes(32),
                (self.pack,),secrets.token_bytes(32),support_email="test-support@example.com")

    def test_even_authentic_outbox_cannot_render_wrong_paid_amount_or_credit_allotment(self):
        self.assertIs(self.ingest(),True)
        aad=self.lab._aad(1,self.truth.contact_ref)
        with sqlite3.connect(self.path) as db:
            nonce,ciphertext=db.execute("SELECT nonce,ciphertext FROM outbox").fetchone()
        original=json.loads(self.lab.outbox_cipher.decrypt(nonce,ciphertext,aad))
        for change in ({"units":999},{"gross_minor":1},{"currency":"USD"},{"receipt_reference":"test-receipt-0"}):
            edited=dict(original,**change)
            new_nonce=secrets.token_bytes(12)
            forged=self.lab.outbox_cipher.encrypt(new_nonce,json.dumps(edited).encode(),aad)
            with sqlite3.connect(self.path) as db:
                db.execute("UPDATE outbox SET nonce=?,ciphertext=?",(new_nonce,forged))
            with self.assertRaisesRegex(Rejected,"email_outbox_claim_mismatch"):
                self.lab.simulate_delivery(1,self.truth.contact_ref)
            self.assertEqual(self.lab.order_status(1,self.truth.contact_ref),{"delivery_status":"queued","attempts":0})
            self.assert_no_credits()

    def test_template_interpolation_autoescapes_html(self):
        synthetic={name:'<img src=x onerror="x"> &' for name in FIELDS}
        fragment="{% if preview %}preview{% endif %}"+" ".join("{{ "+name+" }}" for name in sorted(FIELDS))
        rendered=_render(fragment,synthetic,html=True)
        self.assertNotIn("<img",rendered)
        self.assertIn("&lt;img",rendered)
        self.assertIn("&quot;",rendered)
        self.assertIn("&amp;",rendered)

    def test_concurrent_fake_mail_worker_renders_at_most_once_without_resend(self):
        self.assertIs(self.ingest(),True)
        with ThreadPoolExecutor(max_workers=6) as pool:
            outcomes=list(pool.map(lambda _:self.lab.simulate_delivery(1,self.truth.contact_ref),range(6)))
        self.assertEqual(sum(item is not None for item in outcomes),1)
        self.assertEqual(self.lab.order_status(1,self.truth.contact_ref),{"delivery_status":"sent","attempts":1})
        self.assert_no_credits()


    def test_million_inventory_reserves_only_once_and_redeems_once(self):
        self.assertEqual(self.lab.inventory(),{"capacity":1000000,"available":1000000,"reserved":0,"redeemed":0,"held":0})
        code=self.send()
        self.assertEqual(self.lab.inventory(),{"capacity":1000000,"available":999500,"reserved":500,"redeemed":0,"held":0})
        self.assertIsNone(self.send(delivery="test-repeated-paid"))
        self.assertTrue(self.lab.redeem(self.quote.account,code))
        self.assertFalse(self.lab.redeem(self.quote.account,code))
        self.assertEqual(self.lab.inventory(),{"capacity":1000000,"available":999500,"reserved":0,"redeemed":500,"held":0})

    def test_inventory_not_allocated_by_unpaid_or_zero_discount_orders(self):
        with self.assertRaises(Rejected):
            self.ingest(replace(self.truth,captured_minor=0))
        self.assertEqual(self.lab.inventory()["available"],1000000)
        self.assertEqual(self.lab.inventory()["reserved"],0)

    def test_concurrent_inventory_exhaustion_keeps_captured_order_in_review(self):
        large=Pack("test-large","test-big",10000,"EUR",600000)
        path=Path(self.tmp.name)/"large-stock.sqlite3"
        lab=Lab(path,self.key,self.code_key,(large,),secrets.token_bytes(32),clock=lambda:self.now,
                support_email="test-support@relaxia-sandbox.invalid")
        def attempt(order):
            truth=OrderTruth(order,None,None,large.sku,large.variant,large.gross_minor,"EUR",large.gross_minor,
                             contact_ref=f"test-contact-{order}",contact_verified=True)
            body=json.dumps({"id":order}).encode()
            return lab.ingest(body,self.sign(body),SHOP,"orders/paid",f"test-stock-{order}",truth)
        with ThreadPoolExecutor(max_workers=2) as pool:
            results=list(pool.map(attempt,(10,11)))
        self.assertEqual(sum(r is True for r in results),1)
        self.assertEqual(lab.inventory(),{"capacity":1000000,"available":400000,"reserved":600000,"redeemed":0,"held":0})
        with sqlite3.connect(path) as db:
            self.assertEqual(db.execute("SELECT COUNT(*) FROM claims").fetchone()[0],1)
            self.assertEqual(db.execute("SELECT reason,credited FROM review_queue").fetchall(),[("inventory_unavailable",0)])
        self.assertIsNone(attempt(10))
        self.assertIsNone(attempt(11))
        self.assertEqual(lab.inventory()["available"],400000)

    def test_refund_hold_never_silently_releases_allocation(self):
        code=self.send()
        self.ingest(replace(self.truth,review_state="refund_pending"),topic="refunds/create",delivery="test-stock-refund")
        self.assertFalse(self.lab.redeem(self.quote.account,code))
        self.assertEqual(self.lab.inventory(),{"capacity":1000000,"available":999500,"reserved":0,"redeemed":0,"held":500})

    def test_expiration_does_not_release_units_without_reconciliation(self):
        self.assertIs(self.ingest(),True)
        self.now+=86401
        self.assertIsNone(self.lab.simulate_delivery(1,self.truth.contact_ref))
        self.assertEqual(self.lab.inventory()["held"],500)
        self.assertEqual(self.lab.inventory()["available"],999500)

if __name__=="__main__":
    unittest.main()
