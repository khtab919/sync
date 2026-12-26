"""Exact own-user read snapshot for opening the notification inbox."""
from django.core import signing
from django.db import transaction
from django.utils import timezone
from .views import ApiError

SNAPSHOT_SALT = "relaxia.notifications.open-read.v1"
MAX_SNAPSHOT_IDS = 10000
MAX_TOKEN_LENGTH = 250000
SNAPSHOT_MAX_AGE = 600


def snapshot_fields(qs, user_id):
    # One SELECT captures precisely the visible unread membership, not an ID
    # watermark. An insertion committed after this SELECT cannot be marked.
    ids = list(qs.filter(user_id=user_id, read_at__isnull=True)
               .order_by("pk").values_list("pk", flat=True)[:MAX_SNAPSHOT_IDS + 1])
    if len(ids) > MAX_SNAPSHOT_IDS:
        return {"read_snapshot_state": "too_many"}
    token = signing.dumps({"v": 1, "user_id": user_id, "ids": ids},
                          salt=SNAPSHOT_SALT, compress=True)
    if len(token) > MAX_TOKEN_LENGTH:
        return {"read_snapshot_state": "too_many"}
    return {"read_snapshot_state": "ready", "read_snapshot_token": token,
            "read_snapshot_count": len(ids)}


def mark_snapshot(qs, user_id, token):
    if not isinstance(token, str) or not 1 <= len(token) <= MAX_TOKEN_LENGTH:
        raise ApiError("invalid_notification_snapshot", 400)
    try:
        value = signing.loads(token, salt=SNAPSHOT_SALT, max_age=SNAPSHOT_MAX_AGE)
    except signing.SignatureExpired:
        raise ApiError("notification_snapshot_expired", 409)
    except (signing.BadSignature, ValueError, TypeError):
        raise ApiError("invalid_notification_snapshot", 400)
    if not isinstance(value, dict) or value.get("v") != 1 or value.get("user_id") != user_id:
        raise ApiError("invalid_notification_snapshot", 400)
    ids = value.get("ids")
    if (not isinstance(ids, list) or len(ids) > MAX_SNAPSHOT_IDS
            or any(type(i) is not int or i <= 0 for i in ids)
            or len(set(ids)) != len(ids)):
        raise ApiError("invalid_notification_snapshot", 400)
    # Own-account scoping is enforced even if a valid token is replayed.
    # Batched SQL updates respect DB parameter limits; the transaction is atomic.
    updated = 0
    now = timezone.now()
    with transaction.atomic():
        for start in range(0, len(ids), 500):
            updated += qs.filter(user_id=user_id, pk__in=ids[start:start+500],
                                 read_at__isnull=True).update(read_at=now)
    return updated
