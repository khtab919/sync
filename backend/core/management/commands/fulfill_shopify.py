"""Run with a numeric Shopify order ID from the commercial store. No payment capture."""
import json
import os
import secrets
from decimal import Decimal
from datetime import datetime, timezone as utc_time
from urllib.request import Request, urlopen
from django.conf import settings
from django.contrib.auth import get_user_model
from django.core.management.base import BaseCommand, CommandError
from django.core.mail import send_mail
from core import retail_gmail


def mail_ready():
    if os.environ.get("RELAXIA_RETAIL_MAIL") == "gmail":
        return retail_gmail.ready()
    return bool(settings.EMAIL_HOST and settings.DEFAULT_FROM_EMAIL)


def deliver_mail(subject, body, sender, recipients):
    if os.environ.get("RELAXIA_RETAIL_MAIL") == "gmail":
        if len(recipients) != 1:
            raise ValueError("Single recipient required")
        return retail_gmail.deliver(subject, body, recipients[0])
    return send_mail(subject, body, sender, recipients)

from django.core.validators import validate_email
from django.db import transaction
from django.utils import timezone
from core.models import CoinSaleInventory, RetailCoinClaim
from core.retail_redeem import checkout_ready, code_digest

PRODUCTS = {11008355238182:1,11008372375846:5,11008373457190:10,11008374276390:20,
            11008375030054:35,11008375587110:50,11008376209702:75,11008376701222:120}
QUERY = """query OrderCheck($id:ID!) {
 order(id:$id) { id email test cancelledAt displayFinancialStatus
 totalPriceSet { shopMoney { amount currencyCode } }
 lineItems(first:2) { nodes { quantity product { legacyResourceId } } }
 transactions(first:100) { id kind status gateway test amountSet { shopMoney { amount currencyCode } } }
 }
}"""

def get_order(order_id):
    from core.retail_shop_link import access_token
    token = access_token()
    if not token or order_id <= 0:
        raise CommandError("Missing API credential or order ID")
    gid = f"gid://shopify/Order/{order_id}"
    req = Request("https://gaqhd6-m0.myshopify.com/admin/api/2026-10/graphql.json",
        data=json.dumps({"query":QUERY,"variables":{"id":gid}}).encode(),
        headers={"Content-Type":"application/json","X-Shopify-Access-Token":token})
    with urlopen(req,timeout=12) as response:
        data=json.load(response)
    if data.get("errors") or not data["data"]["order"] or data["data"]["order"]["id"] != gid:
        raise CommandError("Shopify order verification failed")
    return data["data"]["order"]

def verify(order):
    lines=order["lineItems"]["nodes"]
    if (order["test"] is not False or order["cancelledAt"] is not None
        or order["displayFinancialStatus"]!="PAID" or len(lines)!=1 or lines[0]["quantity"]!=1):
        raise CommandError("Needs manual review")
    product=int(lines[0]["product"]["legacyResourceId"])
    amount=PRODUCTS.get(product)
    txs=[t for t in order["transactions"] if t["kind"] in ("SALE","CAPTURE") and t["status"]=="SUCCESS"]
    if not amount or len(txs)!=1 or txs[0]["test"] is not False or txs[0]["gateway"]!="shopify_payments":
        raise CommandError("Unrecognized package or settlement")
    for money in (order["totalPriceSet"]["shopMoney"],txs[0]["amountSet"]["shopMoney"]):
        if money["currencyCode"]!="EUR" or Decimal(money["amount"])!=amount:
            raise CommandError("Price mismatch")
    return product,amount,txs[0]["id"]

@transaction.atomic
def issue(order,rate):
    product,amount,txid=verify(order)
    validate_email(order["email"])
    stock=CoinSaleInventory.objects.select_for_update().get(pk="relaxia-retail")
    if RetailCoinClaim.objects.filter(provider_order=order["id"]).exists():
        return "Already issued"
    users=get_user_model().objects.filter(email__iexact=order["email"],is_active=True,is_staff=False,is_superuser=False)
    units=rate*amount
    if users.count()!=1 or not 0<units<=stock.available_units:
        raise CommandError("Check recipient or inventory")
    code="RX-"+secrets.token_urlsafe(32)
    now=timezone.now()
    RetailCoinClaim.objects.create(provider_order=order["id"],provider_transaction=txid,
        product_sku=str(product),currency="EUR",amount_minor=amount*100,units=units,
        code_digest=code_digest(code),recipient=users.get(),provider_verified_at=now,
        expires_at=datetime.max.replace(tzinfo=utc_time.utc),held=False)
    stock.reserved_units+=units
    stock.save(update_fields=["reserved_units"])
    if deliver_mail("Relaxia Digital Credits",f"{units} Relaxia Coins · {amount} EUR\nEinmaliger Code für dein Relaxia-Konto:\n{code}",
                 settings.DEFAULT_FROM_EMAIL,[order["email"]])!=1:
        raise CommandError("Email rejected")
    return "Issued"

class Command(BaseCommand):
    def add_arguments(self,parser):
        parser.add_argument("order_id",type=int)
        parser.add_argument("--deliver",action="store_true")
    def handle(self,order_id,deliver,**kwargs):
        order=get_order(order_id)
        verify(order)
        if not deliver:
            return "Verified only"
        rate=int(os.environ.get("RELAXIA_COINS_PER_EUR","0"))
        if not checkout_ready() or not mail_ready() or rate<=0:
            raise CommandError("Delivery configuration incomplete")
        return issue(order,rate)
