"""Offline payment/redemption state-machine lab. No network, URLs, credentials,
Django routes, real processor or production wallet. Only synthetic test snapshots.
"""
from __future__ import annotations
import base64
import binascii
import hashlib
import hmac
import json
import re
import secrets
import sqlite3
import time
from cryptography.hazmat.primitives.ciphers.aead import AESGCM
from contextlib import contextmanager
from dataclasses import dataclass
from pathlib import Path
from redemption_email_renderer import (
    EmailTemplateRejected, SUPPORTED_LOCALES, TEST_SUPPORT, render_sandbox_email,
)

PAID_TOPIC = "orders/paid"
HOLD_TOPICS = frozenset({"refunds/create", "orders/cancelled", "disputes/create", "disputes/update"})
SHOP = "relaxia-sandbox.invalid"
SALE_CAPACITY = 1_000_000 # synthetic unified inventory; never a user wallet
CODE = re.compile(r"RC-[A-Za-z0-9_-]{32}\Z")
TEST_ACCOUNT = re.compile(r"test-account-[A-Za-z0-9_-]+\Z")
TEST_REF = re.compile(r"test-[A-Za-z0-9_-]+\Z")
TEST_CONTACT = re.compile(r"test-contact-[A-Za-z0-9_-]+\Z")

class Rejected(ValueError):
    pass

@dataclass(frozen=True)
class Pack:
    sku: str
    variant: str
    gross_minor: int
    currency: str
    units: int

@dataclass(frozen=True)
class Quote:
    order_id: int
    quote_id: str
    account: str
    sku: str
    variant: str
    gross_minor: int
    currency: str
    units: int

@dataclass(frozen=True)
class OrderTruth:
    """Synthetic canonical snapshot. Production must retrieve this from a trusted
    authenticated provider API, not from client fields or a signed event alone."""
    order_id: int
    quote_id: str | None
    account: str | None
    sku: str
    variant: str
    gross_minor: int
    currency: str
    captured_minor: int
    contact_ref: str | None = None
    contact_verified: bool = False
    quantity: int = 1
    line_count: int = 1
    financial_status: str = "paid"
    payment_source: str = "sandbox_capture"
    test: bool = True
    review_state: str = "none"
    locale: str = "en"  # canonical synthetic snapshot, captured in encrypted outbox

def unique_object(pairs):
    out = {}
    for key, value in pairs:
        if key in out:
            raise Rejected("ambiguous_json")
        out[key] = value
    return out

class Lab:
    def __init__(self, path: Path, signature_key: bytes, code_key: bytes, catalog: tuple[Pack,...], outbox_key: bytes, clock=time.time, *, support_email: str | None = None):
        if path.exists():
            raise Rejected("lab_requires_fresh_database")
        if len(signature_key) < 32 or len(code_key) < 32 or len(outbox_key) != 32 or len({signature_key,code_key,outbox_key}) != 3:
            raise Rejected("separate_test_keys_required")
        self.path = path
        self.signature_key = signature_key
        self.code_key = code_key
        self.outbox_cipher = AESGCM(outbox_key)
        self.clock = clock
        if support_email is not None and (type(support_email) is not str or not TEST_SUPPORT.fullmatch(support_email)):
            raise Rejected('synthetic_support_email_required')
        self.support_email = support_email  # explicit fixture config; no default or live address
        self.catalog = {p.variant:p for p in catalog}
        if (len(self.catalog) != len(catalog) or not catalog or any(not TEST_REF.fullmatch(p.sku) or not TEST_REF.fullmatch(p.variant)
            or p.currency != 'EUR' or type(p.gross_minor) is not int or p.gross_minor <= 0
            or type(p.units) is not int or p.units <= 0 for p in catalog)):
            raise Rejected('synthetic_catalog_required')
        with self._tx() as db:
            db.executescript("""
            CREATE TABLE sale_stock(id INTEGER PRIMARY KEY CHECK(id=1), capacity INTEGER NOT NULL CHECK(capacity=1000000), available INTEGER NOT NULL CHECK(available>=0 AND available<=capacity));
            INSERT INTO sale_stock VALUES(1,1000000,1000000);
            CREATE TABLE quotes(
                order_id INTEGER PRIMARY KEY, quote_id TEXT UNIQUE,
                account TEXT, sku TEXT NOT NULL, variant TEXT NOT NULL,
                gross_minor INTEGER NOT NULL CHECK(gross_minor>0),
                currency TEXT NOT NULL, units INTEGER NOT NULL CHECK(units>0),
                contact_ref TEXT,
                CHECK((account IS NOT NULL AND quote_id IS NOT NULL AND contact_ref IS NULL)
                   OR (account IS NULL AND quote_id IS NULL AND contact_ref IS NOT NULL)));
            CREATE TABLE deliveries(id TEXT PRIMARY KEY, topic TEXT NOT NULL, digest BLOB NOT NULL);
            CREATE TABLE claims(
                order_id INTEGER PRIMARY KEY REFERENCES quotes(order_id),
                code_hash BLOB NOT NULL UNIQUE,
                status TEXT NOT NULL CHECK(status IN ('ready','redeemed','review')));
            CREATE TABLE purchase_ledger(
                order_id INTEGER PRIMARY KEY REFERENCES quotes(order_id),
                account TEXT NOT NULL, units INTEGER NOT NULL CHECK(units>0));
            CREATE TABLE outbox(
                order_id INTEGER PRIMARY KEY REFERENCES quotes(order_id),
                contact_ref TEXT NOT NULL, nonce BLOB, ciphertext BLOB,
                expires_at INTEGER NOT NULL, attempts INTEGER NOT NULL DEFAULT 0,
                last_attempt INTEGER, status TEXT NOT NULL CHECK(status IN ('queued','failed','sent','held','completed','expired')));
            CREATE TABLE review_queue(
                order_id INTEGER PRIMARY KEY REFERENCES quotes(order_id),
                reason TEXT NOT NULL, credited INTEGER NOT NULL CHECK(credited IN (0,1)));
            """)
    @contextmanager
    def _tx(self):
        db = sqlite3.connect(self.path, timeout=5, isolation_level=None)
        db.execute("PRAGMA foreign_keys=ON")
        db.execute("BEGIN IMMEDIATE")
        try:
            yield db
            db.commit()
        except Exception:
            db.rollback()
            raise
        finally:
            db.close()

    def bind_synthetic_quote(self, q: Quote):
        # This represents an authenticated server-created quote already bound to a
        # known order by a trusted provider adapter; no customer-supplied binding.
        if (not TEST_ACCOUNT.fullmatch(q.account) or not TEST_REF.fullmatch(q.quote_id)
            or not TEST_REF.fullmatch(q.sku) or not TEST_REF.fullmatch(q.variant)
            or type(q.order_id) is not int or q.order_id <= 0 or q.currency != "EUR"
            or type(q.gross_minor) is not int or type(q.units) is not int
            or q.gross_minor <= 0 or q.units <= 0):
            raise Rejected("synthetic_quote_required")
        if self.catalog.get(q.variant) != Pack(q.sku,q.variant,q.gross_minor,q.currency,q.units):
            raise Rejected('quote_catalog_mismatch')
        with self._tx() as db:
            db.execute("INSERT INTO quotes VALUES (?,?,?,?,?,?,?,?,NULL)",
                (q.order_id, q.quote_id, q.account, q.sku, q.variant, q.gross_minor, q.currency, q.units))

    def _verified_event(self, body: bytes, signature: str, shop: str, topic: str, delivery: str):
        if (type(body) is not bytes or not 0 < len(body) <= 64_000
            or shop != SHOP or topic not in ({PAID_TOPIC} | HOLD_TOPICS)
            or not TEST_REF.fullmatch(delivery)):
            raise Rejected("invalid_sandbox_delivery")
        try:
            supplied = base64.b64decode(signature, validate=True)
        except (binascii.Error, ValueError, TypeError) as exc:
            raise Rejected("bad_signature") from exc
        expected = hmac.digest(self.signature_key, body, "sha256")
        if not hmac.compare_digest(supplied, expected):
            raise Rejected("bad_signature")
        try:
            data = json.loads(body, object_pairs_hook=unique_object)
        except (json.JSONDecodeError, UnicodeDecodeError) as exc:
            raise Rejected("invalid_payload") from exc
        if type(data) is not dict:
            raise Rejected("invalid_payload")
        field = "id" if topic in {PAID_TOPIC, "orders/cancelled"} else "order_id"
        order_id = data.get(field)
        if type(order_id) is not int or order_id <= 0:
            raise Rejected("invalid_order_id")
        return order_id, hashlib.sha256(body).digest()

    def _code_hash(self, code: str):
        return hmac.digest(self.code_key, code.encode("ascii"), "sha256")

    def ingest(self, body: bytes, signature: str, shop: str, topic: str, delivery: str, truth: OrderTruth):
        """Atomically issue a claim and encrypted synthetic delivery record.
        The webhook result never contains a plaintext code. No real email is sent.
        """
        order_id, digest = self._verified_event(body, signature, shop, topic, delivery)
        if type(truth.test) is not bool or not truth.test or truth.order_id != order_id:
            raise Rejected("canonical_test_snapshot_required")
        with self._tx() as db:
            old = db.execute("SELECT topic,digest FROM deliveries WHERE id=?", (delivery,)).fetchone()
            if old:
                if old[0] != topic or not hmac.compare_digest(old[1], digest):
                    raise Rejected("delivery_id_conflict")
                return None
            q = db.execute("SELECT quote_id,account,sku,variant,gross_minor,currency,units,contact_ref FROM quotes WHERE order_id=?",
                (order_id,)).fetchone()
            # External checkout links contain no entitlement/account identifier.
            # Derive from a trusted catalog and canonical order-contact record only.
            if truth.quote_id is None and truth.account is None:
                pack = self.catalog.get(truth.variant)
                if (not pack or (pack.sku,pack.gross_minor,pack.currency) != (truth.sku,truth.gross_minor,truth.currency)
                    or not truth.contact_ref or not TEST_CONTACT.fullmatch(truth.contact_ref)):
                    raise Rejected('external_catalog_or_contact_mismatch')
                if topic == PAID_TOPIC and truth.contact_verified is not True:
                    raise Rejected('order_contact_not_verified')
                if q is None:
                    db.execute('INSERT INTO quotes VALUES (?,NULL,NULL,?,?,?,?,?,?)',
                        (order_id,pack.sku,pack.variant,pack.gross_minor,pack.currency,pack.units,truth.contact_ref))
                    q = (None,None,pack.sku,pack.variant,pack.gross_minor,pack.currency,pack.units,truth.contact_ref)
                if q[7] != truth.contact_ref:
                    raise Rejected('external_contact_mismatch')
            if q is None or (truth.quote_id, truth.account, truth.sku, truth.variant, truth.gross_minor, truth.currency) != q[:6]:
                raise Rejected('order_quote_mismatch')
            # A refund event is a request/record, not proof money reached the customer.
            # Any verified cancellation/refund/dispute blocks new credit until reviewed.
            if topic in HOLD_TOPICS:
                if truth.review_state not in {"refund_pending", "refund_confirmed", "cancelled", "disputed"}:
                    raise Rejected("canonical_review_state_required")
                credited = int(db.execute("SELECT 1 FROM purchase_ledger WHERE order_id=?", (order_id,)).fetchone() is not None)
                db.execute("INSERT OR IGNORE INTO review_queue VALUES (?,?,?)", (order_id, truth.review_state, credited))
                db.execute("UPDATE claims SET status='review' WHERE order_id=?", (order_id,))
                db.execute("UPDATE outbox SET status='held',nonce=NULL,ciphertext=NULL WHERE order_id=?", (order_id,))
                db.execute("INSERT INTO deliveries VALUES (?,?,?)", (delivery, topic, digest))
                return None
            if (truth.financial_status != "paid" or truth.payment_source != "sandbox_capture"
                or type(truth.captured_minor) is not int or truth.captured_minor != q[4]
                or type(truth.gross_minor) is not int or type(truth.quantity) is not int
                or truth.quantity != 1 or type(truth.line_count) is not int or truth.line_count != 1):
                raise Rejected("not_a_valid_paid_order")
            if truth.review_state != "none":
                raise Rejected("canonical_order_under_review")
            if truth.contact_verified is not True or not truth.contact_ref or not TEST_CONTACT.fullmatch(truth.contact_ref):
                raise Rejected('order_contact_not_verified')
            if type(truth.locale) is not str or truth.locale not in SUPPORTED_LOCALES:
                raise Rejected("unsupported_email_locale")
            db.execute("INSERT INTO deliveries VALUES (?,?,?)", (delivery, topic, digest))
            if (db.execute("SELECT 1 FROM review_queue WHERE order_id=?", (order_id,)).fetchone()
                or db.execute("SELECT 1 FROM claims WHERE order_id=?", (order_id,)).fetchone()):
                return None
            # Reserve the same global inventory once, in the claim transaction.
            # Capture beyond inventory is reviewed/refunded; never issue a code
            # for an unreserved unit or silently drop a captured payment.
            changed = db.execute("UPDATE sale_stock SET available=available-? WHERE id=1 AND available>=?", (q[6],q[6])).rowcount
            if changed != 1:
                db.execute("INSERT OR IGNORE INTO review_queue VALUES (?, 'inventory_unavailable', 0)", (order_id,))
                return None
            code = "RC-" + secrets.token_urlsafe(24)
            db.execute("INSERT INTO claims VALUES (?,?,'ready')", (order_id, self._code_hash(code)))
            # Outbox and claim share one commit: worker failure never requires repayment.
            # AEAD binds encrypted contents to its order and verified contact reference.
            payload = json.dumps({'code':code,'order_id':order_id,'sku':q[2],'units':q[6],
                'gross_minor':q[4],'currency':q[5],'receipt_reference':f'test-receipt-{order_id}',
                'delivery_key':f'test-delivery-order-{order_id}', 'locale':truth.locale}).encode()
            nonce=secrets.token_bytes(12)
            ciphertext=self.outbox_cipher.encrypt(nonce,payload,self._aad(order_id,truth.contact_ref))
            db.execute("INSERT INTO outbox(order_id,contact_ref,nonce,ciphertext,expires_at,status) VALUES (?,?,?,?,?,'queued')",
                (order_id,truth.contact_ref,nonce,ciphertext,int(self.clock())+86400))
            return True

    @staticmethod
    def _aad(order_id,contact_ref):
        return f'{order_id}:{contact_ref}'.encode('ascii')

    def order_status(self, order_id: int, verified_contact_ref: str):
        with self._tx() as db:
            row=db.execute('SELECT status,attempts FROM outbox WHERE order_id=? AND contact_ref=?', (order_id,verified_contact_ref)).fetchone()
            if row is None:
                return None
            return {'delivery_status':row[0],'attempts':row[1]}

    def simulate_delivery(self, order_id: int, verified_contact_ref: str, succeeded=True, resend=False):
        """Fake mail-worker result only. In production the contact proof is a
        short-lived authorization token, NOT a string supplied by the customer.
        A real worker leases the outbox row, verifies current payment/review state,
        and uses a stable provider idempotency key. No SMTP/API calls here.
        """
        with self._tx() as db:
            row=db.execute('SELECT nonce,ciphertext,expires_at,attempts,last_attempt,status FROM outbox WHERE order_id=? AND contact_ref=?',
                (order_id,verified_contact_ref)).fetchone()
            if row is None or row[5] not in ('queued','failed','sent'):
                return None
            if db.execute('SELECT 1 FROM review_queue WHERE order_id=?',(order_id,)).fetchone():
                return None
            now=int(self.clock())
            if now >= row[2]:
                db.execute("UPDATE outbox SET status='expired',nonce=NULL,ciphertext=NULL WHERE order_id=?",(order_id,))
                return None
            if row[3]>=5 or (row[4] is not None and now-row[4]<60) or (row[5]=='sent' and not resend):
                return None
            payload=json.loads(self.outbox_cipher.decrypt(row[0],row[1],self._aad(order_id,verified_contact_ref)))
            quote_and_claim=db.execute("""SELECT q.sku,q.gross_minor,q.currency,q.units,c.code_hash,c.status
                FROM quotes q JOIN claims c ON q.order_id=c.order_id WHERE q.order_id=?""", (order_id,)).fetchone()
            # AEAD authenticates the encrypted envelope. Also fail closed if the
            # envelope disagrees with the still-ready claim and immutable quote.
            if (type(payload) is not dict or set(payload) != {'code','order_id','sku','units','gross_minor','currency','receipt_reference','delivery_key','locale'}
                or quote_and_claim is None or quote_and_claim[5] != 'ready'
                or type(payload['order_id']) is not int or payload['order_id'] != order_id
                or type(payload['gross_minor']) is not int or type(payload['units']) is not int
                or (payload['sku'],payload['gross_minor'],payload['currency'],payload['units']) != quote_and_claim[:4]
                or payload['receipt_reference'] != f'test-receipt-{order_id}'
                or payload['delivery_key'] != f'test-delivery-order-{order_id}'
                or type(payload['code']) is not str or not CODE.fullmatch(payload['code'])
                or not hmac.compare_digest(self._code_hash(payload['code']),quote_and_claim[4])):
                raise Rejected('email_outbox_claim_mismatch')
            try:
                message = render_sandbox_email(locale=payload['locale'],
                    receipt_reference=payload['receipt_reference'],gross_minor=payload['gross_minor'],
                    currency=payload['currency'],units=payload['units'],code=payload['code'],
                    support_email=self.support_email,delivery_key=payload['delivery_key'])
            except EmailTemplateRejected as exc:
                # No attempt is recorded and no code emitted if rendering fails.
                raise Rejected(str(exc)) from exc
            db.execute('UPDATE outbox SET attempts=attempts+1,last_attempt=?,status=? WHERE order_id=?',
                (now,'sent' if succeeded else 'failed',order_id))
            return dict(payload, email=message) if succeeded else None

    def redeem(self, authenticated_account: str, code: str):
        # Authentication, throttling and abuse detection are real-app prerequisites.
        # Here an authenticated synthetic account identity is supplied by the fixture.
        if not TEST_ACCOUNT.fullmatch(authenticated_account) or not CODE.fullmatch(code):
            return False
        with self._tx() as db:
            row = db.execute("""SELECT q.order_id,q.account,q.units,c.status
                FROM claims c JOIN quotes q ON q.order_id=c.order_id
                WHERE c.code_hash=? AND (q.account IS NULL OR q.account=?)""", (self._code_hash(code), authenticated_account)).fetchone()
            if row is None or row[3] != "ready":
                return False
            if db.execute("SELECT 1 FROM review_queue WHERE order_id=?", (row[0],)).fetchone():
                return False
            # External order remains unbound in the immutable quote. The single
            # unique ledger row atomically binds first redemption to this account.
            db.execute("INSERT INTO purchase_ledger VALUES (?,?,?)", (row[0], authenticated_account, row[2]))
            db.execute("UPDATE claims SET status='redeemed' WHERE order_id=?", (row[0],))
            db.execute("UPDATE outbox SET status='completed',nonce=NULL,ciphertext=NULL WHERE order_id=?",(row[0],))
            return True

    def purchased_units(self, account: str):
        with self._tx() as db:
            return db.execute("SELECT COALESCE(SUM(units),0) FROM purchase_ledger WHERE account=?", (account,)).fetchone()[0]

    def inventory(self):
        """Synthetic inventory totals, derived under the same transaction.
        Held and expired claims stay reserved for reconciliation."""
        with self._tx() as db:
            capacity,available=db.execute("SELECT capacity,available FROM sale_stock WHERE id=1").fetchone()
            delivered=db.execute("SELECT COALESCE(SUM(units),0) FROM purchase_ledger").fetchone()[0]
            waiting,held=db.execute("""SELECT
                COALESCE(SUM(CASE WHEN c.status='ready' AND o.status!='expired' THEN q.units ELSE 0 END),0),
                COALESCE(SUM(CASE WHEN c.status='review' OR o.status='expired' THEN q.units ELSE 0 END),0)
                FROM claims c JOIN quotes q ON q.order_id=c.order_id
                JOIN outbox o ON o.order_id=q.order_id
                LEFT JOIN purchase_ledger l ON l.order_id=q.order_id
                WHERE l.order_id IS NULL""").fetchone()
            if capacity!=available+delivered+waiting+held:
                raise Rejected("inventory_reconciliation_required")
            return {"capacity":capacity,"available":available,"reserved":waiting,"redeemed":delivered,"held":held}
