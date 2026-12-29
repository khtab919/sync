"""Authenticated opt-in configuration and consent audit; never requests ads."""
import os
from django.db import transaction
from django.http import JsonResponse
from django.utils import timezone
from .views import endpoint, ApiError
from .models import Profile, AdPrivacyConsent

HOME_ZONE = 6154398
REELS_ZONE = 6154400
POLICY_VERSION = "exoclick-2026-12-29-v1"

def can_offer_ads(dob, today, env):
    if env.get("RELAXIA_MAINTENANCE_MODE") == "1":
        return False
    if env.get("RELAXIA_EXOCLICK_ENABLED") != "1" or env.get("RELAXIA_EXOCLICK_PRIVACY_READY") != "1":
        return False
    return bool(dob and (today.year - dob.year - ((today.month, today.day) < (dob.month, dob.day))) >= 18)

def consent_result(actor):
    dob = Profile.objects.filter(user=actor).values_list("date_of_birth", flat=True).first()
    eligible = can_offer_ads(dob, timezone.localdate(), os.environ)
    latest = AdPrivacyConsent.objects.filter(user=actor, policy_version=POLICY_VERSION).order_by("-id").first()
    accepted = latest.accepted if latest else None
    enabled = eligible and accepted is True
    result = {"eligible": eligible, "enabled": enabled, "consent": accepted, "policy_version": POLICY_VERSION,
              "provider": "exoclick", "age_verified": False, "age_status": "not_verified",
              "home_zone": HOME_ZONE if enabled else None, "reels_zone": REELS_ZONE if enabled else None,
              "reels_every": 6, "reels_minimum": 20, "reels_cooldown_seconds": 120}
    response = JsonResponse(result)
    response["Cache-Control"] = "private, no-store"
    return response

@endpoint(["GET"])
def policy(request):
    return consent_result(request.actor)

@endpoint(["POST"])
def consent(request):
    accepted = request.payload.get("accepted")
    if type(accepted) is not bool or request.payload.get("policy_version") != POLICY_VERSION:
        raise ApiError("invalid_ad_privacy_choice", 400)
    with transaction.atomic():
        # Lock the account profile to serialize repeated and concurrent decisions.
        profile = Profile.objects.select_for_update().filter(user=request.actor).first()
        if accepted and (not profile or not can_offer_ads(profile.date_of_birth, timezone.localdate(), os.environ)):
            raise ApiError("ads_unavailable", 403)
        # No requests to ExoClick, no cookies or tracking identifiers stored.
        latest = AdPrivacyConsent.objects.filter(user=request.actor, policy_version=POLICY_VERSION).order_by("-id").first()
        if not latest or latest.accepted != accepted:
            AdPrivacyConsent.objects.create(user=request.actor, policy_version=POLICY_VERSION, accepted=accepted)
    return consent_result(request.actor)
