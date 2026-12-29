"""Release floor explicitly disabled until a signed download is verified."""
import os
from urllib.parse import urlsplit

from django.http import JsonResponse


def release_policy():
    try:
        floor = int(os.environ.get("RELAXIA_MIN_ANDROID_VERSION_CODE", "0"))
    except ValueError:
        floor = 0
    url = os.environ.get("RELAXIA_ANDROID_UPDATE_URL", "").strip()
    try:
        parsed = urlsplit(url)
        safe = (parsed.scheme == "https" and bool(parsed.hostname) and not parsed.username
                and not parsed.password and not parsed.fragment and len(url) <= 500)
    except ValueError:
        safe = False
    if not safe or floor < 1:
        return {"min_version_code": 0, "update_url": "", "enforced": False}
    return {"min_version_code": floor, "update_url": url,
            "enforced": os.environ.get("RELAXIA_ANDROID_FORCE_UPDATE") == "1"}


def version(request):
    response = JsonResponse(release_policy())
    response["Cache-Control"] = "no-store"
    return response


def gate(request):
    # Only the Android API entry points shared by installed clients. Browser
    # WebViews, provider callbacks, media tickets and payment settlement MUST
    # remain operational; they do not send Android version headers.
    if request.path not in {
        "/api/login", "/api/register", "/api/me", "/api/services",
        "/api/reels", "/api/creators", "/api/conversations", "/api/wallet",
        "/api/notifications", "/api/accounts/search", "/api/paid-posts",
        "/api/people"
    } or getattr(request, "_relaxia_web_internal", False):
        return None
    policy = release_policy()
    if not policy["enforced"]:
        return None
    # Legacy Android apps did not send a version. Treat missing as obsolete.
    # This is a release compatibility gate, not a trusted security credential.
    try:
        code = int(request.headers.get("X-Relaxia-Version-Code", "0"))
    except ValueError:
        code = 0
    if code < policy["min_version_code"]:
        response = JsonResponse({"error": "app_update_required", **policy}, status=426)
        response["Cache-Control"] = "no-store"
        return response
    return None
