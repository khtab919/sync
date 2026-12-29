"""Write-only payment credential provisioning. A separate Fernet key lives in
Railway secrets (never the database, APK, API responses, or repository)."""
import json
import os
from cryptography.fernet import Fernet, InvalidToken
from django.db import transaction

FIELDS={
    "stripe": ("STRIPE_SECRET_KEY","STRIPE_WEBHOOK_SECRET"),
    "nowpayments": ("NOWPAYMENTS_API_KEY","NOWPAYMENTS_IPN_SECRET"),
}
# Payout authority intentionally remains separate and environment-only.
OWNERS={key:provider for provider,fields in FIELDS.items() for key in fields}


def active():
    return os.environ.get("RELAXIA_PAYMENT_ADMIN_CONFIG_ENABLED")=="1"


def cipher():
    value=os.environ.get("RELAXIA_PAYMENT_VAULT_KEY","")
    try:return Fernet(value.encode("ascii"))
    except (ValueError,UnicodeError):return None


def read(provider):
    """Return configured values and enabled flag, or legacy server env.

    Invalid encrypted data never falls back and silently switches accounts.
    """
    from .models import PaymentGatewayConfig
    legacy={key:os.environ.get(key,"").strip() for key in FIELDS[provider]}
    legacy_enabled=(os.environ.get("STRIPE_ENABLED")=="1") if provider=="stripe" else all(legacy.values())
    if not active():return legacy,legacy_enabled
    row=PaymentGatewayConfig.objects.filter(provider=provider).first()
    if row is None:return legacy,legacy_enabled
    if not row.ciphertext:return legacy,row.enabled
    box=cipher()
    if box is None:return {},False
    try:
        values=json.loads(box.decrypt(row.ciphertext.encode("ascii")))
        if set(values)!=set(FIELDS[provider]) or not all(isinstance(v,str) for v in values.values()):return {},False
        return values,row.enabled
    except (InvalidToken,ValueError,TypeError,UnicodeError):return {},False


def secret(key):
    return read(OWNERS[key])[0].get(key,"") if key in OWNERS else os.environ.get(key,"")


def provider_enabled(provider):
    return read(provider)[1]


def valid(provider,values,enabled):
    if not all(12<=len(v)<=512 and v.isascii() and not any(c.isspace() for c in v) for v in values.values()):
        return False
    if provider=="stripe":
        key=values["STRIPE_SECRET_KEY"]
        if not key.startswith(("sk_live_","rk_live_","sk_test_","rk_test_")) or not values["STRIPE_WEBHOOK_SECRET"].startswith("whsec_"):
            return False
        # Test-mode money cannot be credited as live-money balances through
        # the new admin configuration interface.
        if enabled and not key.startswith(("sk_live_","rk_live_")):return False
    return True


def historical_operations(provider):
    from .models import StripeCheckout, GatewayInvoice, Withdrawal
    # Account/key rotation with historical settlements requires a provider
    # migration and dual-secret webhook reconciliation, not a checkbox.
    return (StripeCheckout.objects.exists() if provider=="stripe" else
            GatewayInvoice.objects.exists() or Withdrawal.objects.exclude(provider_batch_id__isnull=True).exists())


def status():
    return {"vault_ready":bool(active() and cipher()),"items":[{"provider":provider,
        "configured":all(read(provider)[0].get(key) for key in fields),
        "enabled":provider_enabled(provider),"rotation_requires_review":historical_operations(provider)}
        for provider,fields in FIELDS.items()]}


def endpoints():
    from .views import endpoint, ApiError
    from .admin_security import require,event
    from .models import PaymentGatewayConfig, IdentityRegistry

    @endpoint(["GET","POST"])
    def settings(request):
        if not request.actor.is_staff or not request.actor.is_superuser:
            raise ApiError("owner_required",403)
        if request.method=="GET":
            require(request,"settings.edit")
            return __import__("django.http",fromlist=["JsonResponse"]).JsonResponse(status())
        if not active() or cipher() is None:
            raise ApiError("payment_vault_not_configured",503)
        p=request.payload
        password=p.get("password")
        if not isinstance(password,str) or not 1<=len(password)<=128 or not request.actor.check_password(password):
            raise ApiError("reauthentication_required",403)
        provider=p.get("provider");enabled=p.get("enabled")
        if provider not in FIELDS or type(enabled) is not bool:
            raise ApiError("invalid_gateway_settings")
        credentials=p.get("credentials")
        if credentials is not None and (not isinstance(credentials,dict) or set(credentials)!=set(FIELDS[provider]) or
                not all(isinstance(v,str) for v in credentials.values())):
            raise ApiError("invalid_gateway_settings")
        with transaction.atomic():
            # Serialize edits with other administrators. Never copy secrets
            # into approval payloads, audit details or exception messages.
            IdentityRegistry.objects.get_or_create(pk=1)
            IdentityRegistry.objects.select_for_update().get(pk=1)
            existing,was_enabled=read(provider)
            supplied={k:v.strip() for k,v in credentials.items()} if credentials is not None else None
            values=supplied if supplied is not None else existing
            if (supplied is not None and supplied!=existing and (was_enabled or historical_operations(provider))):
                raise ApiError("gateway_rotation_requires_review",409)
            if (supplied is not None or enabled) and (set(values)!=set(FIELDS[provider]) or not valid(provider,values,enabled)):
                raise ApiError("invalid_gateway_credentials")
            row,_=PaymentGatewayConfig.objects.get_or_create(provider=provider)
            if supplied is not None:
                row.ciphertext=cipher().encrypt(json.dumps(values,separators=(",",":")).encode()).decode("ascii")
            row.enabled=enabled
            row.updated_by=request.actor
            row.save()
            event(request.actor,"payment_gateway_configuration",provider,"Credential settings changed (values redacted)")
        return __import__("django.http",fromlist=["JsonResponse"]).JsonResponse(status())

    return settings


settings=endpoints()
