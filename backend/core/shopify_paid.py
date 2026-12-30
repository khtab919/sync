import base64
import hashlib
import hmac
import json
import os

from django.conf import settings
from django.http import HttpResponse
from django.views.decorators.csrf import csrf_exempt
from django.views.decorators.http import require_POST
from .management.commands.fulfill_shopify import get_order, issue, mail_ready
from .retail_redeem import checkout_ready


@csrf_exempt
@require_POST
def paid(request):
    from .retail_shop_link import signing_key
    try:
        key = signing_key()
    except Exception:
        return HttpResponse(status=503)
    if not key or not checkout_ready() or not mail_ready():
        return HttpResponse(status=503)
    if request.headers.get("X-Shopify-Shop-Domain") != "gaqhd6-m0.myshopify.com" or request.headers.get("X-Shopify-Topic") != "orders/paid":
        return HttpResponse(status=403)
    signature = base64.b64encode(hmac.digest(key.encode(), request.body, hashlib.sha256))
    if not hmac.compare_digest(signature, request.headers.get("X-Shopify-Hmac-Sha256", "").encode()):
        return HttpResponse(status=403)
    try:
        data = json.loads(request.body)
        order_id = data["id"]
        if type(order_id) is not int or order_id <= 0:
            return HttpResponse(status=400)
        if data.get("test") is True:
            return HttpResponse(status=204)
    except (TypeError, ValueError, KeyError):
        return HttpResponse(status=400)
    if os.environ.get("RELAXIA_COINS_PER_EUR") != "107":
        return HttpResponse(status=503)
    try:
        issue(get_order(order_id), 107)
    except Exception:
        # Return a retryable response without logging buyer details or credentials.
        return HttpResponse(status=503)
    return HttpResponse(status=204)
