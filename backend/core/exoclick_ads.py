"""Authenticated opt-in configuration; never requests ads or touches balances."""
import os
from django.http import JsonResponse
from django.utils import timezone
from .views import endpoint
from .models import Profile

HOME_ZONE = 6154398
REELS_ZONE = 6154400

def can_offer_ads(dob, today, env):
    if env.get("RELAXIA_MAINTENANCE_MODE") == "1":
        return False
    # Two independent, default-off gates: deployment rollout and approved consent flow.
    if env.get("RELAXIA_EXOCLICK_ENABLED") != "1" or env.get("RELAXIA_EXOCLICK_PRIVACY_READY") != "1":
        return False
    return bool(dob and (today.year - dob.year - ((today.month, today.day) < (dob.month, dob.day))) >= 18)

@endpoint(["GET"])
def policy(request):
    dob = Profile.objects.filter(user=request.actor).values_list("date_of_birth", flat=True).first()
    allowed = can_offer_ads(dob, timezone.localdate(), os.environ)
    result = {"enabled": allowed, "disabled_reason": None if allowed else ("privacy_not_ready" if os.environ.get("RELAXIA_EXOCLICK_PRIVACY_READY") != "1" else ("rollout_disabled" if os.environ.get("RELAXIA_EXOCLICK_ENABLED") != "1" else "not_eligible")), "provider": "exoclick", "age_verified": False,
              "age_status": "not_verified", "home_zone": HOME_ZONE if allowed else None,
              "reels_zone": REELS_ZONE if allowed else None, "reels_every": 6,
              "reels_minimum": 20, "reels_cooldown_seconds": 120}
    response = JsonResponse(result)
    response["Cache-Control"] = "private, no-store"
    return response
