import json
import unittest
from urllib.parse import parse_qs
from shopify_qa_api_probe import *
def bag(num="1.00",currency="EUR"):
    return {k:{"amount":num,"currencyCode":currency} for k in ("shopMoney","presentmentMoney")}
def order():
    return {"id":ORDER,"test":True,"displayFinancialStatus":"PAID","cancelledAt":None,"refunds":[],
            "risk":{"recommendation":"ACCEPT"},"lineItems":{"nodes":[{"sku":"test-euro-one","quantity":1,"currentQuantity":1,"variant":{"id":VARIANT}}],"pageInfo":{"hasNextPage":False}},
            "transactions":[{"id":"fixture-tran-1","gateway":"bogus","kind":"SALE","status":"SUCCESS","test":True,"amountSet":bag()}],
            **{k:bag() for k in ("totalPriceSet","currentTotalPriceSet","totalReceivedSet")},
            **{k:bag("0.00")for k in ("totalRefundedSet","totalOutstandingSet")}}
class Response:
    def __init__(self,payload,status=200,version=API):
        self.raw=json.dumps(payload).encode();self.status=status;self.version=version
    def read(self,n):return self.raw[:n]
    def getheader(self,k):return self.version
class QAProbeTest(unittest.TestCase):
    def setUp(self):
        self.requests=[];self.token_response={"scope":"read_orders,read_products","expires_in":86399,"access_token":"synthetic-token"}
        self.order_response={"data":{"order":order()}}
    def connect(self,shop,**kw):
        self.assertEqual(shop,SHOP)
        outer=self
        class Conn:
            def request(self,method,path,body,headers):self.path=path;outer.requests.append((method,path,body,headers))
            def getresponse(self):return Response(outer.token_response if self.path.endswith("access_token") else outer.order_response)
            def close(self):pass
        return Conn()
    def run_probe(self):return probe("qa-fixture-app","synthetic-secret",connect=self.connect)
    def test_provider_read_no_pii_or_mutation(self):
        result=self.run_probe()
        self.assertEqual(result["captured_minor"],100);self.assertFalse(result["wallet_credit"])
        self.assertEqual(len(self.requests),2)
        auth,graph=self.requests
        self.assertEqual(parse_qs(auth[2].decode())["grant_type"],["client_credentials"])
        self.assertEqual(graph[1],f"/admin/api/{API}/graphql.json")
        payload=json.loads(graph[2])
        self.assertEqual(payload["variables"],{"id":ORDER})
        self.assertNotIn("email",payload["query"]);self.assertNotIn("mutation",payload["query"])
    def test_reject_extra_scope_and_expiry(self):
        for scope in ("read_orders,read_products,write_orders","read_orders"):
            self.token_response["scope"]=scope
            with self.assertRaises(ProbeError):self.run_probe()
        self.token_response["scope"]="read_orders,read_products"
        self.token_response["expires_in"]=999999
        with self.assertRaises(ProbeError):self.run_probe()
    def test_real_wrong_or_unpaid_rejected(self):
        for patch in ({"test":False},{"id":"gid://shopify/Order/2"},{"displayFinancialStatus":"PENDING"},{"cancelledAt":"2026-12-29"},{"refunds":[{"id":"fixture"}]},{"totalReceivedSet":bag("0.99")}):
            self.order_response={"data":{"order":{**order(),**patch}}}
            with self.subTest(patch=patch),self.assertRaises(ProbeError):self.run_probe()
    def test_manual_gateway_and_mismatched_variant(self):
        o=order();o["transactions"][0]["gateway"]="manual";self.order_response={"data":{"order":o}}
        with self.assertRaises(ProbeError):self.run_probe()
        o=order();o["lineItems"]["nodes"][0]["variant"]["id"]="gid://shopify/ProductVariant/2";self.order_response={"data":{"order":o}}
        with self.assertRaises(ProbeError):self.run_probe()
if __name__=="__main__":unittest.main()
