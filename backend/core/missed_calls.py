"""Persist one account-private in-app notice when an unanswered call expires."""
from django.apps import apps
from django.db import transaction
from django.db.models import Q
from datetime import timedelta
from .models import InternalCall, UserNotification, UserBlock

def quiet_request(callee, caller):
    # Compatible before the optional message-request migration is ever introduced.
    # Once the model is available, never surface a pending first-contact alert.
    try:
        model=apps.get_model("core","MessageRequest")
    except LookupError:
        return False
    low,high=sorted((callee,caller))
    return model.objects.filter(low_id=low,high_id=high,initiator_is_low=(caller==low)).exclude(state="accepted").exists()

def expire_ringing_calls(now):
    cutoff=now-timedelta(seconds=60)
    while True:
        with transaction.atomic():
            # Serialize against concurrent accept/end/expiry. Stable bounded
            # batches preserve existing expiration semantics without one giant lock.
            calls=list(InternalCall.objects.select_for_update().filter(
                status="ringing",created_at__lt=cutoff
            ).order_by("pk")[:100])
            if not calls:return
            for call in calls:
                call.status="missed";call.ended_at=now
                call.save(update_fields=["status","ended_at"])
                if not call.callee.is_active or not call.caller.is_active:
                    continue
                if UserBlock.objects.filter(Q(user_id=call.callee_id,blocked_id=call.caller_id)|
                    Q(user_id=call.caller_id,blocked_id=call.callee_id)).exists():
                    continue
                if quiet_request(call.callee_id,call.caller_id):
                    continue
                # The locked status transition and notice commit together;
                # repeated reconciliation cannot recreate an alert. No incoming
                # ring or FCM category is queued for an already-expired call.
                UserNotification.objects.create(
                    user_id=call.callee_id,kind="missed_call",
                    title="مكالمة فائتة",
                    body=("فاتتك مكالمة فيديو. راجع المحادثات." if call.mode=="video"
                          else "فاتتك مكالمة صوتية. راجع المحادثات."),
                    reference=str(call.pk),
                )
