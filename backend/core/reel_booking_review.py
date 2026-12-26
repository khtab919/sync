"""Review-only contract. No payment, external links, or inferred classifications."""
import hashlib
import json
import os
from django.utils.crypto import constant_time_compare

def review_digest(service):
    # Any changed reviewed terms/content invalidates the prior attestation.
    fields = [service.pk, service.owner_id, service.title, service.description,
              service.category, service.terms, service.duration_minutes,
              service.price_cents, service.image_id, service.image_url]
    raw = json.dumps(fields, ensure_ascii=False, separators=(',', ':')).encode('utf8')
    return hashlib.sha256(raw).hexdigest()

def feature_enabled():
    return os.environ.get('RELAXIA_REEL_BOOKINGS_ENABLED') == '1'

def reviewed_booking_service(service):
    return bool(service and service.approved and service.active and not service.owner_only
        and service.owner.is_active and service.category in ('خدمة', 'جلسة')
        and service.price_cents > 0 and 1 <= service.duration_minutes <= 1440
        and service.reel_booking_review_digest
        and constant_time_compare(service.reel_booking_review_digest, review_digest(service)))

def eligible_creator_service(service, actor):
    return bool(feature_enabled() and actor.is_active and service
        and service.owner_id == actor.pk and reviewed_booking_service(service))

def eligible_reel_service(reel, actor):
    if not feature_enabled():
        return None
    service = reel.booking_service
    if (not reviewed_booking_service(service) or not reel.approved or not reel.active or reel.owner_only
        or reel.price_cents != 0 or reel.owner_id != service.owner_id or actor.pk == service.owner_id):
        return None
    from .platform_features import blocked
    from .models import ReelPreference
    from .paging import visible_owners
    if (not actor.is_active or service.owner_id in visible_owners(actor) or blocked(actor, service.owner)
        or ReelPreference.objects.filter(user=actor, reel=reel, hidden=True).exists()):
        return None
    return service
