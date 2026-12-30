"""Shop-scoped credentials for Relaxia Retail Fulfillment. No Shopify write access to orders."""
import json
import os
import re
import time
from urllib.parse import urlencode
from urllib.request import Request, urlopen

from django.db import transaction
from django.middleware.csrf import get_token
from django.utils.html import format_html
from django.views.decorators.cache import never_cache
from django.views.decorators.csrf import csrf_protect
from django.views.decorators.debug import sensitive_post_parameters
from django.views.decorators.http import require_http_methods
from .gmail_link import HOST, page as layout, cipher
from .models import PaymentGatewayConfig

SHOP = "gaqhd6-m0.myshopify.com"
APP = "gid://shopify/App/466377539585"
HOOK = "https://" + HOST + "/api/shopify/orders-paid"
PROVIDER = "shopify_retail"
ROOT = "https://" + SHOP + "/admin/"
CHECK = """query CheckRetail {
 shop { myshopifyDomain }
 currentAppInstallation { app { id } accessScopes { handle } }
 webhookSubscriptions(first: 50, topics:[ORDERS_PAID]) {
 nodes { uri format filter includeFields } pageInfo { hasNextPage } }
}"""
CREATE = """mutation SubscribeRetail($sub:WebhookSubscriptionInput!) {
 webhookSubscriptionCreate(topic:ORDERS_PAID,webhookSubscription:$sub) {
 webhookSubscription {uri format filter includeFields} userErrors {field message} }
}"""

def page(content,status=200):
    return layout(content,status,title="ربط Shopify")

def exchange(client, secret):
    body = urlencode(dict(client_id=client, client_secret=secret, grant_type="client_credentials"))
    req = Request(ROOT + "oauth/access_token",data=body.encode())
    with urlopen(req,timeout=7) as res:
        data = json.load(res)
    if not data.get("access_token") or int(data["expires_in"]) < 300:
        raise ValueError("token")
    return dict(client=client,secret=secret,token=data["access_token"],
                until=int(time.time())+int(data["expires_in"])-180,app=APP,shop=SHOP)

def graphql(token,query,**variables):
    req=Request(ROOT+"api/2026-10/graphql.json",
        data=json.dumps(dict(query=query,variables=variables)).encode(),
        headers={"Content-Type":"application/json","X-Shopify-Access-Token":token})
    with urlopen(req,timeout=7) as res:
        reply=json.load(res)
    if reply.get("errors") or not reply.get("data"):
        raise ValueError("Shopify API")
    return reply["data"]

def seal(data):
    return cipher().encrypt(json.dumps(data).encode()).decode()

def read(row):
    data=json.loads(cipher().decrypt(row.ciphertext.encode()))
    if data["shop"]!=SHOP or data["app"]!=APP:
        raise ValueError("provider")
    return data

def signing_key():
    row=PaymentGatewayConfig.objects.filter(pk=PROVIDER,enabled=True).first()
    return read(row)["secret"] if row else os.environ.get("SHOPIFY_WEBHOOK_SECRET","")

@transaction.atomic
def access_token():
    row=PaymentGatewayConfig.objects.select_for_update().filter(pk=PROVIDER,enabled=True).first()
    if row is None:
        return os.environ.get("SHOPIFY_ADMIN_API_TOKEN")
    data=read(row)
    if time.time()>=data["until"]:
        data=exchange(data["client"],data["secret"])
        row.ciphertext=seal(data)
        row.save(update_fields=["ciphertext","updated_at"])
    return data["token"]

def provision(client,secret):
    data=exchange(client,secret)
    result=graphql(data["token"],CHECK)
    install=result["currentAppInstallation"]
    if (result["shop"]["myshopifyDomain"]!=SHOP or install["app"]["id"]!=APP or
        not {"read_orders","read_products"}.issubset({s["handle"] for s in install["accessScopes"]})):
        raise ValueError("scope")
    # Check protected order field permissions without logging any customer details.
    graphql(data["token"],"query RetailAccess { orders(first:1){nodes{id email}} }")
    subs=result["webhookSubscriptions"]
    if subs["pageInfo"]["hasNextPage"]:
        raise ValueError("review subscriptions")
    hooks=[x for x in subs["nodes"] if x["uri"]==HOOK]
    encrypted=seal(data)
    if not hooks:
        reply=graphql(data["token"],CREATE,sub=dict(uri=HOOK,format="JSON",includeFields=["id","test"]))
        created=reply["webhookSubscriptionCreate"]
        if created["userErrors"] or not created["webhookSubscription"]:
            raise ValueError("subscription")
        hooks=[created["webhookSubscription"]]
    for sub in hooks:
        if (sub["uri"]!=HOOK or sub["format"]!="JSON" or sub["filter"] or
            (sub["includeFields"] and not {"id","test"}.issubset(sub["includeFields"]))):
            raise ValueError("subscription config")
    PaymentGatewayConfig.objects.update_or_create(provider=PROVIDER,defaults=dict(ciphertext=encrypted,enabled=True))

@never_cache
@require_http_methods(["GET","POST"])
@sensitive_post_parameters()
@csrf_protect
def setup(request):
    if not request.is_secure() or request.get_host()!=HOST:
        return page("غير متاح",403)
    if request.method=="GET":
        response=page(format_html(
            '<p>خاص بمالك Relaxia Digital Credits فقط. استخدم بيانات تطبيق Relaxia Retail Fulfillment من Shopify Dev Dashboard.</p>'
            '<p>سيُتحقق من التطبيق والمتجر وتُحفظ بيانات الربط مشفّرة لاستقبال إشعارات الدفع والتحقق من الطلبات. لن تُنشر منتجات من هذا النموذج.</p>'
            '<form method="post" autocomplete="off"><input type="hidden" name="csrfmiddlewaretoken" value="{}">'
            '<label>Client ID<input name="client" dir="ltr" required maxlength="100" style="width:95%;padding:10px"></label>'
            '<label>Client secret<input type="password" name="secret" autocomplete="off" dir="ltr" required maxlength="160" style="width:95%;padding:10px"></label>'
            '<p><button style="padding:12px;background:#184ab4;color:white;border:0;border-radius:10px">ربط الطلبات المدفوعة</button></p></form>',get_token(request)))
        response["Referrer-Policy"]="same-origin"
        return response
    client=request.POST.get("client","").strip()
    secret=request.POST.get("secret","").strip()
    if not re.fullmatch(r"[a-zA-Z0-9_-]{16,100}",client) or not re.fullmatch(r"[a-zA-Z0-9_-]{20,160}",secret):
        return page("راجع بيانات تطبيق Shopify.",400)
    try:
        provision(client,secret)
    except Exception:
        return page("تعذّر ربط التطبيق. تحقق من بيانات تطبيق Relaxia Retail Fulfillment وصلاحية قراءة الطلبات والبريد.",400)
    return page("تم ربط تطبيق المتجر وتسجيل إشعارات الدفع. لم تُنشر منتجات من هذه الصفحة.")
