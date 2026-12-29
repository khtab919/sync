"""Read-only integration probe for the actual Relaxia QA installation.

Pinned to the isolated development store and the synthetic Shopify order #1001.
No network on import; no production URL, customer/owner data, mutation or wallet.
Client ID and secret are prompted separately via getpass only when run directly.
"""
from __future__ import annotations
import getpass
import http.client
import json
import re
import ssl
from urllib.parse import urlencode
from decimal import Decimal

SHOP = "qa-relaxia-order-verification.myshopify.com"
ORDER = "gid://shopify/Order/8573795041622"
VARIANT = "gid://shopify/ProductVariant/57655555719510"
API = "2026-10"
SCOPES = frozenset({"read_orders","read_products"})
MAX_REPLY = 128000
QUERY = """query VerifyQAOrder($id: ID!) {
 order(id:$id) {
  id test displayFinancialStatus cancelledAt
  totalPriceSet { shopMoney { amount currencyCode } presentmentMoney { amount currencyCode } }
  currentTotalPriceSet { shopMoney { amount currencyCode } presentmentMoney { amount currencyCode } }
  totalReceivedSet { shopMoney { amount currencyCode } presentmentMoney { amount currencyCode } }
  totalRefundedSet { shopMoney { amount currencyCode } presentmentMoney { amount currencyCode } }
  totalOutstandingSet { shopMoney { amount currencyCode } presentmentMoney { amount currencyCode } }
  refunds { id }
  risk { recommendation }
  lineItems(first:2) { nodes { sku quantity currentQuantity variant { id } } pageInfo { hasNextPage } }
  transactions(first:20) { id gateway kind status test amountSet { shopMoney { amount currencyCode } presentmentMoney { amount currencyCode } } }
 }
}"""

class ProbeError(ValueError):
    pass

def require(ok, message):
    if not ok:
        raise ProbeError(message)

def unique(pairs):
    out={}
    for k,v in pairs:
        require(k not in out,"ambiguous_json")
        out[k]=v
    return out

def request(path, body, headers, *, connect=http.client.HTTPSConnection, version=None):
    require(path in ("/admin/oauth/access_token",f"/admin/api/{API}/graphql.json"),"unexpected_endpoint")
    c=connect(SHOP,timeout=8,context=ssl.create_default_context())
    try:
        c.request("POST",path,body=body,headers={**headers,"Accept":"application/json"})
        r=c.getresponse()
        require(r.status==200,"provider_http_"+str(r.status))
        if version is not None:
            require(r.getheader("X-Shopify-API-Version")==version,"provider_api_version_mismatch")
        raw=r.read(MAX_REPLY+1)
        require(len(raw)<=MAX_REPLY,"provider_response_too_large")
        try:
            parsed=json.loads(raw,object_pairs_hook=unique)
        except (UnicodeDecodeError,json.JSONDecodeError):
            raise ProbeError("invalid_provider_json") from None
        require(isinstance(parsed,dict) and not parsed.get("errors"),"provider_graphql_error")
        return parsed
    except (OSError,http.client.HTTPException):
        raise ProbeError("provider_connection_error") from None
    finally:
        c.close()

def token(client_id, secret, *, connect=http.client.HTTPSConnection):
    require(isinstance(client_id,str) and re.fullmatch(r"[A-Za-z0-9_-]{8,256}",client_id) is not None,"invalid_client_id")
    require(isinstance(secret,str) and 8<=len(secret)<=512 and not any(x in secret for x in "\r\n"),"invalid_client_secret")
    reply=request("/admin/oauth/access_token",urlencode({"grant_type":"client_credentials","client_id":client_id,"client_secret":secret}).encode(),
                  {"Content-Type":"application/x-www-form-urlencoded"},connect=connect)
    scopes=reply.get("scope")
    require(isinstance(scopes,str) and frozenset(s.strip() for s in scopes.split(","))==SCOPES,"unexpected_access_scopes")
    require(type(reply.get("expires_in")) is int and 0<reply["expires_in"]<=86400,"unexpected_token_lifetime")
    value=reply.get("access_token")
    require(isinstance(value,str) and 8<=len(value)<=4096 and not any(x in value for x in "\r\n"),"invalid_token_response")
    return value

def minor(bag):
    vals=[]
    for name in ["shopMoney","presentmentMoney"]:
        money=bag[name]
        require(money["currencyCode"]=="EUR" and isinstance(money["amount"],str) and
                re.fullmatch(r"(?:0|[1-9]\d{0,9})(?:\.\d{1,2})?",money["amount"]) is not None,"invalid_money")
        vals.append(int(Decimal(money["amount"])*100))
    require(vals[0]==vals[1],"presentment_mismatch")
    return vals[0]

def verify_summary(o):
    """Return only non-personal factual outcome; never issues a credit."""
    try:
        require(o["id"]==ORDER and o["test"] is True,"not_pinned_test_order")
        require(o["displayFinancialStatus"]=="PAID" and o["cancelledAt"] is None and o["refunds"]==[],"order_not_paid_or_clear")
        lines=o["lineItems"]
        require(lines["pageInfo"]["hasNextPage"] is False and len(lines["nodes"])==1,"unexpected_lines")
        l=lines["nodes"][0]
        require(l["variant"]["id"]==VARIANT and l["sku"]=="test-euro-one"
                and type(l["quantity"]) is int and l["quantity"]==1
                and type(l["currentQuantity"]) is int and l["currentQuantity"]==1,"unexpected_variant_or_quantity")
        require(all(minor(o[x])==100 for x in ("totalPriceSet","currentTotalPriceSet","totalReceivedSet")),"amount_mismatch")
        require(all(minor(o[x])==0 for x in ("totalRefundedSet","totalOutstandingSet")),"refund_or_outstanding")
        require(isinstance(o["transactions"],list) and 0<len(o["transactions"])<20,"transactions_incomplete")
        captured=0
        seen=set()
        for t in o["transactions"]:
            require(t["id"] not in seen and t["test"] is True and t["status"]=="SUCCESS" and
                    t["kind"] in ("SALE","CAPTURE","AUTHORIZATION"),"invalid_test_transaction")
            seen.add(t["id"])
            # Reject unverified gateways; the sandbox accepts Bogus or Shopify
            # Payments in test mode, never manual payment.
            require(t["gateway"] in ("bogus","shopify_payments"),"unrecognized_test_gateway")
            if t["kind"] in ("SALE","CAPTURE"):
                captured+=minor(t["amountSet"])
        require(captured==100,"captured_amount_mismatch")
        risk=o["risk"]["recommendation"]
        require(isinstance(risk,str),"risk_missing")
        return {"test_order":True,"financial_status":"PAID","currency":"EUR","captured_minor":100,
                "variant_matched":True,"quantity":1,"risk_recommendation":risk,"wallet_credit":False,"email_sent":False}
    except (TypeError,KeyError,AttributeError,IndexError):
        raise ProbeError("incomplete_order_snapshot") from None

def probe(client_id, secret, *, connect=http.client.HTTPSConnection):
    access=token(client_id,secret,connect=connect)
    response=request(f"/admin/api/{API}/graphql.json",json.dumps({"query":QUERY,"variables":{"id":ORDER}}).encode(),
                   {"Content-Type":"application/json","X-Shopify-Access-Token":access},connect=connect,version=API)
    try:
        return verify_summary(response["data"]["order"])
    except (KeyError,TypeError):
        raise ProbeError("missing_test_order") from None

if __name__=="__main__":
    # Do not print, persist or embed credentials, tokens, or raw response JSON.
    try:
        print(json.dumps(probe(getpass.getpass("QA app client ID: "),getpass.getpass("QA app client secret: ")),ensure_ascii=False))
    except ProbeError as exc:
        print("QA_PROBE_STOPPED:",str(exc))
        raise SystemExit(1)
