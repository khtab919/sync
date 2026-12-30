from django.test import TestCase
from django.contrib.auth import get_user_model
from django.core import mail
from django.core.management.base import CommandError
from unittest.mock import patch
from core.management.commands.fulfill_shopify import issue, verify, PRODUCTS
from core.models import CoinSaleInventory, RetailCoinClaim
import os

class ShopifyTest(TestCase):
    def setUp(self):
        self.user=get_user_model().objects.create_user(username="buyer",email="buyer@example.invalid")
        self.money={"shopMoney":{"currencyCode":"EUR","amount":"1.00"}}
        self.order=dict(id="gid://shopify/Order/123",email=self.user.email,test=False,cancelledAt=None,
            displayFinancialStatus="PAID",lineItems={"nodes":[{"product":{"legacyResourceId":"11008355238182"},"quantity":1}]},
            totalPriceSet=self.money,transactions=[dict(id="tx1",kind="SALE",status="SUCCESS",test=False,gateway="shopify_payments",amountSet=self.money)])
    def test_all_prices(self):
        for product,amount in PRODUCTS.items():
            self.order["lineItems"]["nodes"][0]["product"]["legacyResourceId"]=str(product)
            self.money["shopMoney"]["amount"]=str(amount)
            self.assertEqual(verify(self.order),(product,amount,"tx1"))
    def test_reject(self):
        for change in (dict(test=True),dict(cancelledAt="2026-01-01"),dict(displayFinancialStatus="REFUNDED"),dict(transactions=[]),dict(lineItems={"nodes":[]})):
            with self.assertRaises(CommandError):verify({**self.order,**change})
        self.money["shopMoney"]["amount"]="0.01"
        with self.assertRaises(CommandError):verify(self.order)
    @patch.dict(os.environ,{"RELAXIA_RETAIL_CLAIM_HMAC":"a"*50})
    def test_retry(self):
        with patch("core.management.commands.fulfill_shopify.send_mail",return_value=0):
            with self.assertRaises(CommandError):issue(self.order,107)
        self.assertFalse(RetailCoinClaim.objects.exists())
        self.assertEqual(issue(self.order,107),"Issued")
        self.assertEqual(issue(self.order,107),"Already issued")
        self.assertEqual(len(mail.outbox),1)
        self.assertEqual(CoinSaleInventory.objects.get().reserved_units,107)

    @patch.dict(os.environ,{"RELAXIA_RETAIL_CLAIM_HMAC":"a"*50,"RELAXIA_RETAIL_REDEMPTION_ENABLED":"1","SHOPIFY_WEBHOOK_SECRET":"local-fixture","RELAXIA_COINS_PER_EUR":"107"})
    @patch("core.shopify_paid.get_order")
    def test_signed_delivery(self,fetch):
        import base64, hmac
        from django.test import RequestFactory
        from core.shopify_paid import paid
        fetch.return_value=self.order
        def submit(body):
            return paid(RequestFactory().post("/api/shopify/orders-paid",body,content_type="application/json",
                HTTP_X_SHOPIFY_SHOP_DOMAIN="gaqhd6-m0.myshopify.com",HTTP_X_SHOPIFY_TOPIC="orders/paid",
                HTTP_X_SHOPIFY_HMAC_SHA256=signature)).status_code
        with self.settings(EMAIL_HOST="localhost",DEFAULT_FROM_EMAIL="store@example.invalid"):
            signature="invalid"
            self.assertEqual(submit(b'{"id":123}'),403)
            fetch.assert_not_called()
            signature=base64.b64encode(hmac.digest(b"local-fixture",b'{"id":123}',"sha256")).decode()
            self.assertEqual(submit(b'{"id":123}'),204)
            self.assertEqual(submit(b'{"id":123}'),204)
            self.assertEqual(len(mail.outbox),1)
            self.assertEqual(CoinSaleInventory.objects.get().reserved_units,107)
