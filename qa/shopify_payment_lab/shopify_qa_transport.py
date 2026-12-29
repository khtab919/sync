"""Read-only Shopify Admin GraphQL transport, restricted to explicit QA shop.
No token defaults, no payment/fulfillment mutation and no network at import.
"""
from __future__ import annotations
import http.client
import json
import re
import ssl
from shopify_order_adapter import API_VERSION, QUERY, ORDER_ID
from shopify_redeem_sandbox import Rejected, unique_object

QA = re.compile(r"qa-[a-z0-9-]+\.myshopify\.com\Z")
MAX_REPLY = 256_000

class QATransport:
    def __init__(self, shop: str, access_token: str, *, connect=http.client.HTTPSConnection):
        if not QA.fullmatch(shop) or type(access_token) is not str or not access_token or any(c in access_token for c in "\r\n"):
            raise Rejected("qa_installation_required")
        self.shop, self._access_token, self._connect = shop, access_token, connect

    def __call__(self, shop, version, query, variables):
        if shop != self.shop or version != API_VERSION or query != QUERY or set(variables) != {"id"} or not isinstance(variables["id"],str) or not ORDER_ID.fullmatch(variables["id"]):
            raise Rejected("unexpected_query")
        # Only this query and only the pinned HTTPS origin. No redirects.
        body = json.dumps({"query":QUERY,"variables":variables}).encode()
        conn = self._connect(self.shop, timeout=4, context=ssl.create_default_context())
        try:
            conn.request("POST", f"/admin/api/{API_VERSION}/graphql.json", body=body, headers={
                "X-Shopify-Access-Token":self._access_token, "Content-Type":"application/json", "Accept":"application/json"
            })
            resp = conn.getresponse()
            if resp.status != 200:
                raise Rejected("provider_http_error")
            actual = resp.getheader("X-Shopify-API-Version")
            if actual != API_VERSION:
                raise Rejected("provider_version_mismatch")
            raw = resp.read(MAX_REPLY+1)
            if len(raw) > MAX_REPLY:
                raise Rejected("provider_reply_too_large")
            try:
                parsed=json.loads(raw,object_pairs_hook=unique_object)
            except (ValueError, UnicodeDecodeError):
                raise Rejected("provider_invalid_json") from None
            if not isinstance(parsed,dict) or parsed.get("errors"):
                raise Rejected("provider_graphql_error")
            return parsed
        except (OSError,http.client.HTTPException):
            raise Rejected("provider_connection_error") from None
        finally:
            conn.close()
