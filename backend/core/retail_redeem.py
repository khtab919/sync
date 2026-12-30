"""Retail coin redemption boundary, disabled until the approved payment link is ready.

There is intentionally no payment capture or claim issuance endpoint in this
module. A later independently authenticated provider reconciliation process
must bind the paid order to an existing Relaxia account, reserve inventory,
and create the claim atomically. No client-supplied order status is accepted.
"""
import hashlib
import hmac
import os
import re

from django.db import transaction
from django.http import JsonResponse
from django.utils import timezone

from .models import CoinSaleInventory, RetailCoinClaim, UserNotification, Wallet
from .views import ApiError, endpoint, text

CODE = re.compile(r"RX-[A-Za-z0-9_-]{43}\Z")


def checkout_ready():
    # Explicit deployment gate. Never infer readiness from provider credentials.
    return os.environ.get("RELAXIA_RETAIL_REDEMPTION_ENABLED", "") == "1" and len(os.environ.get("RELAXIA_RETAIL_CLAIM_HMAC", "")) >= 43


def code_digest(code):
    key = os.environ.get("RELAXIA_RETAIL_CLAIM_HMAC", "")
    if len(key) < 43:
        raise ApiError("retail_redemption_unavailable", 503)
    return hmac.new(key.encode(), code.encode(), hashlib.sha256).hexdigest()


def purchase_summary(claim):
    return {"reference": str(claim.pk), "sku": claim.product_sku,
            "currency": claim.currency, "amount_minor": claim.amount_minor,
            "coins": claim.units, "redeemed_at": claim.redeemed_at,
            "status": "redeemed" if claim.redeemed_at else "awaiting_redemption"}


@endpoint(["POST"])
def redeem(request):
    if not checkout_ready():
        raise ApiError("retail_redemption_unavailable", 503)
    actor = request.actor
    if actor.is_staff or actor.is_superuser or not actor.is_active:
        raise ApiError("retail_redemption_unavailable", 403)
    code = text(request.payload, "code", 46, 46)
    if CODE.fullmatch(code) is None:
        raise ApiError("invalid_or_unavailable_code", 404)
    digest = code_digest(code)

    # The digest is never stored in a response, event or URL. Bind it to the
    # actual authenticated buyer, not a client-supplied account or email.
    with transaction.atomic():
        claim = RetailCoinClaim.objects.select_for_update().filter(
            code_digest=digest, recipient=actor, held=False,
        ).first()
        if claim is None or claim.expires_at <= timezone.now():
            raise ApiError("invalid_or_unavailable_code", 404)
        if claim.redeemed_at is not None:
            return JsonResponse(purchase_summary(claim))
        stock = CoinSaleInventory.objects.select_for_update().get(key="relaxia-retail")
        if stock.reserved_units < claim.units:
            raise ApiError("retail_redemption_unavailable", 503)
        wallet, _ = Wallet.objects.get_or_create(user=actor)
        wallet = Wallet.objects.select_for_update().get(pk=wallet.pk)
        # Only the purchased spendable balance changes. Earned/sweepable
        # balance must not increase.
        wallet.balance_cents += claim.units
        wallet.save(update_fields=["balance_cents"])
        stock.reserved_units -= claim.units
        stock.issued_units += claim.units
        stock.save(update_fields=["reserved_units", "issued_units"])
        claim.redeemed_at = timezone.now()
        claim.save(update_fields=["redeemed_at"])
        UserNotification.objects.create(
            user=actor, kind="wallet", title="مبروك! تم استرداد الكوينز",
            body=f"أضيف {claim.units} كوينز إلى رصيدك.", reference=str(claim.pk),
        )
        return JsonResponse(purchase_summary(claim))


@endpoint(["GET"])
def receipts(request):
    if not checkout_ready():
        raise ApiError("retail_redemption_unavailable", 503)
    # This is a payment/order receipt record, not a VAT invoice. VAT invoices
    # are issued by the approved merchant through the provider.
    claims = RetailCoinClaim.objects.filter(recipient=request.actor, held=False, redeemed_at__isnull=False).order_by("-redeemed_at")[:100]
    return JsonResponse({"items": [purchase_summary(c) for c in claims]})
