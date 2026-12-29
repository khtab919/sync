"""Accepted follows stay in Follow; pending requests grant no follow permission."""
import os
from django.db import transaction
from django.db.models import Q
from django.http import JsonResponse
from django.utils import timezone
from .models import Follow, FollowRequest, UserBlock, UserNotification


def enabled():
    return os.environ.get("RELAXIA_FOLLOW_APPROVAL_ENABLED") == "1"


def pending(actor, target):
    return enabled() and FollowRequest.objects.filter(requester=actor, recipient=target).exists()


def visible(actor, target):
    from .admin_security import blocked
    return (target.is_active and not blocked(target, "ban") and
            not UserBlock.objects.filter(Q(user=actor, blocked=target) |
                                         Q(user=target, blocked=actor)).exists())


def lock_people(a, b):
    from .views import User
    list(User.objects.select_for_update().filter(pk__in=[a.pk, b.pk]).order_by("pk"))


def remove_notice(actor, target):
    UserNotification.objects.filter(user=target, kind="follow_request",
        reference=str(actor.pk), read_at__isnull=True).update(read_at=timezone.now())


@transaction.atomic
def request_or_follow(actor, target):
    from .views import ApiError
    from .wallet_v2 import notice
    from .public_name import public_name
    lock_people(actor, target)
    if actor.pk == target.pk or not visible(actor, target):
        raise ApiError("creator_unavailable", 404)
    if Follow.objects.filter(user=actor, creator=target).exists():
        return
    if enabled():
        _, created = FollowRequest.objects.get_or_create(requester=actor, recipient=target)
        if created:
            notice(target, "طلب متابعة جديد", public_name(actor), "follow_request", actor.pk)
    else:
        FollowRequest.objects.filter(requester=actor, recipient=target).delete()
        remove_notice(actor, target)
        _, created = Follow.objects.get_or_create(user=actor, creator=target)
        if created:
            notice(target, "متابع جديد", public_name(actor), "follow", actor.pk)


@transaction.atomic
def cancel(actor, target):
    lock_people(actor, target)
    FollowRequest.objects.filter(requester=actor, recipient=target).delete()
    Follow.objects.filter(user=actor, creator=target).delete()
    remove_notice(actor, target)


def people_json(user, viewer):
    from .public_presence import public_presence
    identity = public_presence(user)
    return {"id": user.pk, "name": identity["name"], "public_id": identity["public_id"],
            "avatar_url": identity["avatar_url"], "selected_frame": identity["selected_frame"],
            "level": identity["level"], "following": Follow.objects.filter(user=viewer, creator=user).exists(),
            "follow_pending": pending(viewer, user)}


def endpoints():
    # Late import keeps views -> follow_requests lazy and avoids circular loading.
    from .views import endpoint, ApiError, User
    from .wallet_v2 import notice
    from .public_name import public_name

    @endpoint(["GET"])
    def people(request, account_id):
        owner = User.objects.filter(pk=account_id, is_active=True, profile__isnull=False).first()
        if not owner or not visible(request.actor, owner):
            raise ApiError("creator_unavailable", 404)
        kind = request.GET.get("kind", "followers")
        after = int(request.GET.get("after", "0"))
        if after < 0:
            raise ApiError("invalid_cursor")
        if kind == "requests":
            if request.actor.pk != owner.pk:
                raise ApiError("forbidden", 403)
            queryset = FollowRequest.objects.filter(recipient=owner, requester__is_active=True)
            field = "requester"
        elif kind == "followers":
            queryset = Follow.objects.filter(creator=owner, user__is_active=True)
            field = "user"
        elif kind == "following":
            queryset = Follow.objects.filter(user=owner, creator__is_active=True)
            field = "creator"
        else:
            raise ApiError("invalid_kind")
        # Filter blocked/banned accounts before applying pagination.
        from .paging import visible_owners
        queryset = queryset.exclude(**{field + "_id__in": visible_owners(request.actor)})
        rows = list(queryset.filter(pk__gt=after).select_related(field + "__profile").order_by("pk")[:31])
        items = [people_json(getattr(row, field), request.actor) for row in rows[:30]]
        return JsonResponse({"items": items, "next": rows[29].pk if len(rows) > 30 else None})

    @endpoint(["POST"])
    def decide(request, requester_id):
        source = User.objects.filter(pk=requester_id, is_active=True).first()
        action = request.payload.get("action")
        if not source or source == request.actor or action not in ("accept", "decline"):
            raise ApiError("invalid_follow_request")
        with transaction.atomic():
            lock_people(source, request.actor)
            row = FollowRequest.objects.filter(requester=source, recipient=request.actor).first()
            if not row:
                # Repeated acceptance is idempotent; never let a different
                # account accept an unrelated request or create a new follow.
                if action == "accept" and Follow.objects.filter(user=source, creator=request.actor).exists():
                    return JsonResponse({"status": "accepted"})
                raise ApiError("follow_request_unavailable", 404)
            if action == "accept":
                if not visible(source, request.actor) or not visible(request.actor, source):
                    raise ApiError("creator_unavailable", 404)
                _, created = Follow.objects.get_or_create(user=source, creator=request.actor)
                if created:
                    notice(source, "تم قبول طلب المتابعة", public_name(request.actor), "follow_accepted", request.actor.pk)
            row.delete()
            remove_notice(source, request.actor)
        return JsonResponse({"status": "accepted" if action == "accept" else "declined"})
    return people, decide


people, decide = endpoints()
