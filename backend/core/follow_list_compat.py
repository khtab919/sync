"""Read-only lists of accepted follows for app 11.7.51. No schema changes."""
from django.contrib.auth import get_user_model
from django.http import JsonResponse
from .models import Follow
from .paging import visible_owners
from .public_presence import public_presence_bulk
from .views import endpoint, ApiError

@endpoint(["GET"])
def people(request, account_id):
    User = get_user_model()
    excluded = visible_owners(request.actor)
    owner = User.objects.filter(pk=account_id, is_active=True, profile__isnull=False).exclude(pk__in=excluded).first()
    if owner is None:
        raise ApiError("creator_unavailable", 404)
    kind = request.GET.get("kind", "followers")
    raw = request.GET.get("after", "0")
    if not raw.isascii() or not raw.isdigit() or len(raw) > 18:
        raise ApiError("invalid_cursor")
    after = int(raw)
    if kind == "requests":
        if owner.pk != request.actor.pk:
            raise ApiError("forbidden", 403)
        # The current live server has no pending-follow model; the feature is off.
        return JsonResponse({"items": [], "next": None, "requests_enabled": False})
    if kind == "followers":
        qs = Follow.objects.filter(creator=owner, user__is_active=True, user__profile__isnull=False)
        field = "user"
    elif kind == "following":
        qs = Follow.objects.filter(user=owner, creator__is_active=True, creator__profile__isnull=False)
        field = "creator"
    else:
        raise ApiError("invalid_kind")
    excluded |= visible_owners(owner)
    rows = list(qs.exclude(**{field+"_id__in": excluded}).filter(pk__gt=after).select_related(field).order_by("pk")[:31])
    identities = public_presence_bulk([getattr(row,field) for row in rows[:30]])
    following = set(Follow.objects.filter(user=request.actor, creator_id__in=identities).values_list("creator_id",flat=True))
    items = [{"id": identity["user_id"], "name": identity["name"], "public_id": identity["public_id"],
              "avatar_url": identity["avatar_url"], "selected_frame": identity["selected_frame"],
              "level": identity["level"], "following": identity["user_id"] in following,
              "follow_pending": False} for identity in identities.values()]
    response = JsonResponse({"items":items, "next":str(rows[29].pk) if len(rows)>30 else None})
    response["Cache-Control"]="private, no-store"
    return response
