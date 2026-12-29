import json
import unittest
from shopify_qa_transport import QATransport, MAX_REPLY
from shopify_order_adapter import API_VERSION, QUERY
from shopify_redeem_sandbox import Rejected
SHOP="qa-relaxia-fixture.myshopify.com"
VAR={"id":"gid://shopify/Order/1"}

class Response:
    status=200
    version=API_VERSION
    raw=b'{"data":{"order":null}}'
    def getheader(self,key):return self.version
    def read(self,n):return self.raw[:n]
class Conn:
    def __init__(self,response):
        self.response=response
        self.closed=False
        self.requested=None
    def request(self,*a,**kw):self.requested=(a,kw)
    def getresponse(self):return self.response
    def close(self):self.closed=True

class TransportTest(unittest.TestCase):
    def setUp(self):
        self.response=Response()
        self.conn=Conn(self.response)
        self.transport=QATransport(SHOP,"synthetic-token",connect=lambda *a,**kw:self.conn)
    def invoke(self):return self.transport(SHOP,API_VERSION,QUERY,VAR)
    def test_pinned_read_request(self):
        self.assertIsNone(self.invoke()["data"]["order"])
        args,kw=self.conn.requested
        self.assertEqual(args,("POST",f"/admin/api/{API_VERSION}/graphql.json"))
        self.assertEqual(json.loads(kw["body"]),{"query":QUERY,"variables":VAR})
        self.assertTrue(self.conn.closed)
    def test_reject_other_shop_or_mutation_before_connection(self):
        for case in (("other.myshopify.com",API_VERSION,QUERY,VAR),(SHOP,"2025-01",QUERY,VAR),(SHOP,API_VERSION,"mutation { x }",VAR),(SHOP,API_VERSION,QUERY,{"id":"wrong"})):
            with self.subTest(case=case),self.assertRaises(Rejected):self.transport(*case)
        self.assertIsNone(self.conn.requested)
    def test_no_redirects_version_or_error_payload(self):
        for status,version,raw in ((302,API_VERSION,b'{}'),(401,API_VERSION,b'{}'),(200,"2025-01",b'{}'),
                                   (200,API_VERSION,b'{"errors":[{}]}'),(200,API_VERSION,b'{"x":1,"x":2}'),
                                   (200,API_VERSION,b' '*(MAX_REPLY+1))):
            self.response.status,self.response.version,self.response.raw=status,version,raw
            with self.subTest(status=status,version=version,length=len(raw)),self.assertRaises(Rejected):self.invoke()

if __name__=="__main__":unittest.main()
