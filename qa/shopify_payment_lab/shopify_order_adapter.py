"""Shopify GraphQL order reconciliation boundary for sandbox integration QA.

No network call, API credential, actual email, or production balance mutation.
The transport is injected; only test orders are accepted in this review build.
An independent authenticated merchant API call (not a webhook snapshot) is required.
"""
from __future__ import annotations
import base64
import binascii
import hashlib
import hmac
import json
import re
from dataclasses import dataclass
from decimal import Decimal
from typing import Callable

from shopify_redeem_sandbox import Lab, OrderTruth, Rejected, SHOP, unique_object

API_VERSION = "2026-10"
MAX_BODY = 64000
ORDER_ID = re.compile(r"gid://shopify/Order/([1-9][0-9]{0,19})\Z")
VARIANT_ID = re.compile(r"gid://shopify/ProductVariant/[1-9][0-9]{0,19}\Z")
TRANSACTION_ID = re.compile(r"gid://shopify/OrderTransaction/[1-9][0-9]{0,19}\Z")
EVENT = re.compile(r"[A-Za-z0-9_-]{1,128}\Z")
MONEY = re.compile(r"(?:0|[1-9][0-9]{0,10})(?:\.[0-9]{1,2})?\Z")
CONTACT = re.compile(r"[^\s@]{1,64}@[^\s@]{1,189}\Z")
QUERY = """query RelaxiaOrder($id: ID!) {
 order(id: $id) {
  id test cancelledAt displayFinancialStatus email
  totalPriceSet { shopMoney { amount currencyCode } presentmentMoney { amount currencyCode } }
  currentTotalPriceSet { shopMoney { amount currencyCode } presentmentMoney { amount currencyCode } }
  totalReceivedSet { shopMoney { amount currencyCode } presentmentMoney { amount currencyCode } }
  totalRefundedSet { shopMoney { amount currencyCode } presentmentMoney { amount currencyCode } }
  totalOutstandingSet { shopMoney { amount currencyCode } presentmentMoney { amount currencyCode } }
  risk { recommendation }
  refunds { id }
  lineItems(first: 2) { pageInfo { hasNextPage } nodes { sku quantity currentQuantity variant { id } } }
  transactions(first: 20) { id gateway kind status test amountSet { shopMoney { amount currencyCode } presentmentMoney { amount currencyCode } } }
 }
}"""

@dataclass(frozen=True)
class VariantMapping:
    shopify_variant: str
    sku: str
    fixture_variant: str
    gross_minor: int

def require(condition: bool, reason: str):
    if not condition:
        raise Rejected(reason)

def minor(bag):
    # This initial adapter accepts EUR presentment and EUR shop currency only.
    def one(m):
        require(m["currencyCode"] == "EUR" and type(m["amount"]) is str and bool(MONEY.fullmatch(m["amount"])), "currency_or_amount_mismatch")
        return int(Decimal(m["amount"]) * 100)
    a, b = one(bag["shopMoney"]), one(bag["presentmentMoney"])
    require(a == b, "presentment_mismatch")
    return a

class Adapter:
    def __init__(self, lab: Lab, *, fixture_shop: str, webhook_secret: bytes,
                 contact_key: bytes, mappings: tuple[VariantMapping,...],
                 fetch_graphql: Callable, verify_contact: Callable):
        require(fixture_shop.endswith(".myshopify.com") and fixture_shop.startswith("qa-") and re.fullmatch(r"qa-[a-z0-9-]+\.myshopify\.com", fixture_shop) is not None, "qa_shop_required")
        require(len(webhook_secret) >= 32 and len(contact_key) >= 32 and webhook_secret != contact_key and webhook_secret != lab.signature_key, "separate_adapter_keys_required")
        self.lab, self.shop, self.secret, self.contact_key = lab, fixture_shop, webhook_secret, contact_key
        self.fetch, self.contact = fetch_graphql, verify_contact
        self.mappings = {p.shopify_variant:p for p in mappings}
        require(bool(mappings) and len(self.mappings) == len(mappings), "mapping_required")
        for p in mappings:
            target = lab.catalog.get(p.fixture_variant)
            require(bool(VARIANT_ID.fullmatch(p.shopify_variant)) and target is not None and target.sku == p.sku and target.gross_minor == p.gross_minor, "mapping_mismatch")

    def ingest(self, raw: bytes, headers: dict):
        # Receive only authentic Shopify-shaped events; no amounts/email are trusted
        # from the webhook. A real deployment additionally needs a durable inbox.
        require(type(raw) is bytes and 0 < len(raw) <= MAX_BODY, "invalid_body")
        h = {}
        for k,v in headers.items():
            require(type(k) is str and type(v) is str and k.lower() not in h, "duplicate_header")
            h[k.lower()] = v
        require(h.get("x-shopify-shop-domain") == self.shop and h.get("x-shopify-topic") == "orders/paid" and h.get("x-shopify-api-version") == API_VERSION, "unexpected_delivery")
        try:
            sig = base64.b64decode(h.get("x-shopify-hmac-sha256",""), validate=True)
        except (binascii.Error, ValueError):
            raise Rejected("invalid_signature") from None
        require(hmac.compare_digest(sig, hmac.digest(self.secret, raw, "sha256")), "invalid_signature")
        delivery = h.get("x-shopify-webhook-id", "")
        require(bool(EVENT.fullmatch(delivery)), "invalid_delivery_id")
        try:
            obj = json.loads(raw, object_pairs_hook=unique_object)
            order = obj["id"]
            require(type(order) is int and 0 < order < 10**20, "invalid_order_id")
        except (KeyError, TypeError, ValueError, UnicodeDecodeError):
            raise Rejected("malformed_event") from None
        gid = f"gid://shopify/Order/{order}"
        # The API transport must be bound to this installation and version.
        data = self.fetch(self.shop, API_VERSION, QUERY, {"id":gid})
        try:
            require(type(data) is dict and not data.get("errors"), "provider_error")
            canonical = data["data"]["order"]
            truth = self.reconcile(gid, canonical)
        except (KeyError, TypeError, AttributeError, IndexError):
            raise Rejected("incomplete_provider_response") from None
        fixture_body = json.dumps({"id":order}, separators=(",",":")).encode()
        fixture_sig = base64.b64encode(hmac.digest(self.lab.signature_key, fixture_body, "sha256")).decode()
        fixture_event = "test-delivery-" + hashlib.sha256((self.shop+":"+delivery).encode()).hexdigest()
        return self.lab.ingest(fixture_body, fixture_sig, SHOP, "orders/paid", fixture_event, truth)

    def reconcile(self, gid: str, value: dict):
        require(value["id"] == gid and bool(ORDER_ID.fullmatch(gid)), "canonical_id_mismatch")
        require(value["test"] is True, "sandbox_only")
        require(value["cancelledAt"] is None and value["displayFinancialStatus"] == "PAID" and value["refunds"] == [], "order_not_clear")
        require(value["risk"]["recommendation"] == "ACCEPT", "risk_unresolved")
        lines = value["lineItems"]
        require(lines["pageInfo"]["hasNextPage"] is False and len(lines["nodes"]) == 1, "unsupported_line_items")
        line = lines["nodes"][0]
        require(type(line["quantity"]) is int and line["quantity"] == 1 and type(line["currentQuantity"]) is int and line["currentQuantity"] == 1, "quantity_mismatch")
        mapping = self.mappings.get(line["variant"]["id"])
        require(mapping is not None and mapping.sku == line["sku"], "catalog_mismatch")
        expected = mapping.gross_minor
        require(all(minor(value[key]) == expected for key in ("totalPriceSet","currentTotalPriceSet","totalReceivedSet")), "gross_mismatch")
        require(minor(value["totalRefundedSet"]) == 0 and minor(value["totalOutstandingSet"]) == 0, "refund_or_outstanding")
        txns = value["transactions"]
        require(type(txns) is list and 0 < len(txns) < 20, "transaction_set_incomplete")
        seen = set()
        captured = 0
        for t in txns:
            ident = t["id"]
            require(bool(TRANSACTION_ID.fullmatch(ident)) and ident not in seen and t["test"] is True, "invalid_transaction")
            seen.add(ident)
            require(t["kind"] in {"AUTHORIZATION","SALE","CAPTURE"} and t["status"] == "SUCCESS" and t["gateway"] == "shopify_payments", "payment_not_verified")
            amount = minor(t["amountSet"])
            if t["kind"] in {"SALE","CAPTURE"}:
                captured += amount
        require(captured == expected, "capture_mismatch")
        email = value["email"]
        require(type(email) is str and bool(CONTACT.fullmatch(email)) and email.isascii(), "missing_contact")
        # The callback must independently prove control of the canonical address;
        # a Shopify order email alone is not a verified identity.
        require(self.contact(self.shop, gid, email) is True, "contact_not_verified")
        ref = "test-contact-" + hmac.digest(self.contact_key, (gid+"\0"+email).encode(), "sha256").hex()
        return OrderTruth(int(ORDER_ID.fullmatch(gid).group(1)),None,None,mapping.sku,mapping.fixture_variant,expected,"EUR",captured,contact_ref=ref,contact_verified=True)
