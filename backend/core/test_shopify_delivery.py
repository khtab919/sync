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
