"""First-contact request policy. Writes require ordered participant row locks."""
import os
from django.db import transaction
from django.db.models import Q
from django.http import JsonResponse
from django.utils import timezone
from .models import Booking, Message, MessageRequest, UserBlock

LIMIT = 3

def enabled():
    # Enable only after additive migration and upgraded client are verified.
    return os.environ.get("RELAXIA_MESSAGE_REQUESTS_ENABLED", "").lower() in ("1", "true")

def pair(a, b):
    return tuple(sorted((a, b)))

def relationship(a, b):
    low, high = pair(a, b)
    return MessageRequest.objects.filter(low_id=low, high_id=high).first()

def recipient_id(row):
    return row.high_id if row.initiator_is_low else row.low_id

def sender_id(row):
    return row.low_id if row.initiator_is_low else row.high_id

def accepted_booking(a, b):
    return Booking.objects.filter(
        Q(buyer_id=a, service__owner_id=b) | Q(buyer_id=b, service__owner_id=a),
        status__in=("accepted", "completed"),
    ).filter(
        Q(operation__status="held", status="accepted") |
        Q(operation__status="settled", status="completed")
    ).exists()

def familiar(a, b):
    # No request row plus actual existing history is grandfathered, not age or a
    # follow. A missed/rejected/ringing call alone must not create familiarity.
    return Message.objects.filter(
        Q(sender_id=a, recipient_id=b) | Q(sender_id=b, recipient_id=a)
    ).filter(Q(call_id__isnull=True) | Q(call__accepted_at__isnull=False)).exists()

def state_for(actor, peer):
    if UserBlock.objects.filter(Q(user_id=actor, blocked_id=peer)|Q(user_id=peer, blocked_id=actor)).exists():
        return {"state": "unavailable", "remaining": 0, "can_send": False}
    row = relationship(actor, peer)
    if row is None:
        if enabled() and not familiar(actor, peer) and not accepted_booking(actor, peer):
            return {"state": "new", "remaining": LIMIT, "can_send": True}
        return {"state": "established", "can_send": True}
    if row.state == "accepted" or accepted_booking(actor, peer):
        return {"state": "established", "can_send": True}
    if recipient_id(row) == actor:
        return {"state": "incoming", "decision": row.state, "can_send": True}
    if row.state == "declined":
        return {"state": "unavailable", "remaining": 0, "can_send": False}
    remaining = max(0, LIMIT-row.sent_count)
    return {"state": "waiting", "remaining": remaining, "can_send": remaining>0}

def before_send(actor, peer):
    """Invoke within same transaction and after BOTH User rows locked; returns no charge."""
    from .views import ApiError
    # Re-check blocks under the same lock as request decisions.
    if UserBlock.objects.filter(Q(user_id=actor, blocked_id=peer)|Q(user_id=peer, blocked_id=actor)).exists():
        raise ApiError("recipient_unavailable",403)
    row = relationship(actor, peer)
    if row is None:
        if not enabled() or familiar(actor, peer) or accepted_booking(actor, peer):
            return
        low, high = pair(actor, peer)
        MessageRequest.objects.create(low_id=low, high_id=high,
                                      initiator_is_low=(actor==low),sent_count=1)
        return
    if row.state == "accepted":
        return
    # Explicit recipient reply is an acceptance only if the actual message
    # commits, never on GET/read or on failed payment.
    if recipient_id(row) == actor or accepted_booking(actor, peer):
        row.state = "accepted"; row.decided_at=timezone.now()
        row.save(update_fields=["state", "decided_at"])
        return
    if row.state == "declined":
        raise ApiError("recipient_unavailable",403)
    if row.sent_count>=LIMIT:
        raise ApiError("message_request_waiting",409)
    row.sent_count+=1
    row.save(update_fields=["sent_count"])

def before_call(actor, peer, booking=None):
    """Existing first-call behavior unchanged; pending request cannot evade via ringing."""
    from .views import ApiError
    row=relationship(actor,peer)
    if row is not None and row.state!="accepted" and booking is None and not accepted_booking(actor,peer):
        raise ApiError("message_request_waiting",409)

def incoming_peer_query(actor, states):
    rows=MessageRequest.objects.filter(state__in=states)
    return (
        rows.filter(low_id=actor,initiator_is_low=False).values("high_id"),
        rows.filter(high_id=actor,initiator_is_low=True).values("low_id"),
    )

def incoming_peer_filter(actor, field, states):
    a,b=incoming_peer_query(actor,states)
    return Q(**{field+"__in":a})|Q(**{field+"__in":b})

def quiet_incoming(actor, peer):
    row=relationship(actor,peer)
    return row is not None and recipient_id(row)==actor and row.state!="accepted"

def inbox_filter(actor, queryset, mode):
    # Default legacy listing exposes pending (but never ignored/declined) so
    # old clients are still able to respond. New client always chooses explicit main/requests.
    if mode=="requests":
        return queryset.filter(incoming_peer_filter(actor,"pk",("pending",)))
    if mode=="ignored":
        return queryset.filter(incoming_peer_filter(actor,"pk",("ignored", "declined")))
    states=("pending","ignored","declined") if mode=="main" else ("ignored","declined")
    return queryset.exclude(incoming_peer_filter(actor,"pk",states))

def request_inbox_unread(actor, visible_peer_ids):
    return Message.objects.filter(recipient_id=actor,read_at__isnull=True,
        deleted_at__isnull=True,call_id__isnull=True,sender_id__in=visible_peer_ids
    ).filter(incoming_peer_filter(actor,"sender_id",("pending",))).count()

def unread_count(request):
    from .paging import visible_owners
    from .views import User
    peers=User.objects.filter(is_active=True,profile__isnull=False).exclude(pk__in=visible_owners(request.actor)).values("pk")
    return JsonResponse({"requests_unread":request_inbox_unread(request.actor.pk,peers)})

def decide(request, peer_id):
    from .views import User, ApiError
    action=request.payload.get("action")
    if action not in ("accept","ignore","decline","block"):
        raise ApiError("invalid_action")
    if peer_id==request.actor.pk:
        raise ApiError("message_request_unavailable",404)
    actor=request.actor.pk
    with transaction.atomic():
        users={u.pk:u for u in User.objects.select_for_update().filter(pk__in=pair(actor,peer_id)).order_by("pk")}
        if len(users)!=2 or not users[actor].is_active or not users[peer_id].is_active:
            raise ApiError("message_request_unavailable",404)
        row=relationship(actor,peer_id)
        if row is None or recipient_id(row)!=actor:
            raise ApiError("message_request_unavailable",404)
        if row.state=="accepted" and action!="block":
            # Replay accept is safe. No retroactive demotion of accepted conversations.
            if action!="accept":raise ApiError("message_request_unavailable",409)
        else:
            if action=="block":
                from .models import InternalCall
                UserBlock.objects.get_or_create(user_id=actor,blocked_id=peer_id)
                InternalCall.objects.filter(Q(caller_id=actor,callee_id=peer_id)|
                    Q(caller_id=peer_id,callee_id=actor),status__in=("ringing","accepted")).update(status="ended",ended_at=timezone.now())
            row.state={"accept":"accepted","ignore":"ignored","decline":"declined","block":"declined"}[action]
            row.decided_at=timezone.now();row.save(update_fields=["state","decided_at"])
        return JsonResponse({"ok":True,"request":state_for(actor,peer_id)})
