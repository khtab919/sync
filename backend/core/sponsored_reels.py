"""Optional first-party sponsor placements; this module never credits balances."""

import ipaddress
import json
import os
import re
from urllib.parse import urlsplit

from django.http import JsonResponse

from .ad_rewards import native_offer, reward_offer
from .views import endpoint


_SLUG = re.compile(r"[A-Za-z0-9_-]{1,48}")
_HOST = re.compile(r"(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z][a-z0-9-]{1,62}")


def _approved_https(value, hosts):
    if not isinstance(value, str) or not 1 <= len(value) <= 500:
        return None
    if any(ch.isspace() or ord(ch) < 32 or ch == "\\" for ch in value):
        return None
    try:
        parsed = urlsplit(value)
        host = parsed.hostname
        if (
            parsed.scheme != "https" or host not in hosts or not _HOST.fullmatch(host)
            or parsed.username is not None or parsed.password is not None
            or parsed.port not in (None, 443) or host.endswith((".local", ".internal", ".localhost"))
        ):
            return None
        try:
            ipaddress.ip_address(host)
        except ValueError:
            return value
    except (ValueError, TypeError):
        return None
    return None


def sponsor_cards(config, allowed_hosts):
    if len(config) > 32000:
        return []
    hosts = {host.strip().lower() for host in allowed_hosts.split(",") if host.strip()}
    try:
        raw = json.loads(config)
    except (ValueError, RecursionError):
        return []
    if not isinstance(raw, list):
        return []
    out, seen = [], set()
    for row in raw[:20]:
        if not isinstance(row, dict):
            continue
        key, title, description = (row.get(field) for field in ("id", "title", "description"))
        if not isinstance(key, str) or not _SLUG.fullmatch(key) or key in seen:
            continue
        if not isinstance(title, str) or not 1 <= len(title.strip()) <= 80:
            continue
        if not isinstance(description, str) or len(description.strip()) > 160:
            continue
        destination = _approved_https(row.get("landing_url"), hosts)
        if not destination:
            continue
        image = _approved_https(row.get("image_url"), hosts) or ""
        out.append(dict(id=key, title=title.strip(), description=description.strip(),
                        image_url=image, landing_url=destination))
        seen.add(key)
    return out


@endpoint(["GET"])
def placements(request):
    cards = []
    if os.getenv("RELAXIA_SPONSORED_REELS_ENABLED") == "1":
        cards = sponsor_cards(os.getenv("RELAXIA_SPONSORED_REELS_JSON", "[]"),
                              os.getenv("RELAXIA_SPONSOR_HTTPS_HOSTS", ""))
    response = JsonResponse({"reels": {"every": 6, "cards": cards}, "rewarded": reward_offer(),
                             "admob_native": native_offer()})
    response["Cache-Control"] = "private, no-store"
    return response
