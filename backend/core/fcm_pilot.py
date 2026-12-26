"""Explicit, short-lived two-account FCM pilot; never broad-dispatch a queue."""
from dataclasses import dataclass
from datetime import datetime, timezone as utc
import os
import re
import time

PILOT_SEND = 'LAYALI_PUSH_PILOT_SEND'
PILOT_FIELDS = ('LAYALI_PUSH_PILOT_USER_ID','LAYALI_PUSH_PILOT_PUBLIC_ID',
                'LAYALI_PUSH_PILOT_CALLER_USER_ID','LAYALI_PUSH_PILOT_CALLER_PUBLIC_ID',
                'LAYALI_PUSH_PILOT_SINCE_UNIX_MS')
PILOT_WINDOW_MS = 15 * 60 * 1000


@dataclass(frozen=True)
class PilotScope:
    recipient_id: int
    recipient_public_id: str
    caller_id: int
    caller_public_id: str
    since_ms: int

    @property
    def since(self):
        return datetime.fromtimestamp(self.since_ms/1000, tz=utc.utc)


def configured_pilot(now_ms=None):
    values=[os.environ.get(k,'') for k in PILOT_FIELDS]
    recipient,recipient_public,caller,caller_public,since=values
    if (not re.fullmatch(r'[1-9][0-9]{0,17}',recipient)
            or not re.fullmatch(r'[1-9][0-9]{0,17}',caller)
            or not re.fullmatch(r'[1-9][0-9]{4}',recipient_public)
            or not re.fullmatch(r'[1-9][0-9]{4}',caller_public)
            or not re.fullmatch(r'[0-9]{13}',since)
            or recipient==caller or recipient_public==caller_public):
        return None
    now_ms=int(time.time()*1000) if now_ms is None else now_ms
    start=int(since)
    if not start<=now_ms<start+PILOT_WINDOW_MS:return None
    return PilotScope(int(recipient),recipient_public,int(caller),caller_public,start)


def pilot_requested():
    return PILOT_SEND in os.environ or any(k in os.environ for k in PILOT_FIELDS)


def bound_pilot(scope):
    """Confirm exact public/internal identities of two active non-admin test accounts."""
    if scope is None or configured_pilot()!=scope:return False
    from .models import Profile
    base=Profile.objects.filter(user__is_active=True,user__is_staff=False,user__is_superuser=False)
    return (base.filter(user_id=scope.recipient_id,public_id=scope.recipient_public_id).exists()
            and base.filter(user_id=scope.caller_id,public_id=scope.caller_public_id).exists())


def pilot_target(scope):
    """One new ringing invitation to one enabled owned synthetic device only."""
    if not bound_pilot(scope):return None
    from .models import InternalCall,PushDevice
    from .platform_features import blocked
    calls=list(InternalCall.objects.filter(caller_id=scope.caller_id,callee_id=scope.recipient_id,
        caller__is_active=True,callee__is_active=True,status='ringing',created_at__gte=scope.since)
        .select_related('caller','callee')[:2])
    if len(calls)!=1 or calls[0].mode not in ('audio','video') or blocked(calls[0].caller,calls[0].callee):
        return None
    devices=list(PushDevice.objects.filter(user_id=scope.recipient_id,enabled=True,user__is_active=True)
        .values_list('id',flat=True)[:2])
    if len(devices)!=1:return None
    return str(calls[0].pk),devices[0]


def filter_pilot_rows(query,scope,target,now):
    call_id,device_id=target
    return query.filter(category='calls',recipient_id=scope.recipient_id,device_id=device_id,
                        target=call_id,event_key='call:'+call_id,expires_at__gt=now)


def pilot_pending_row(scope,target):
    if scope is None or target is None:return None
    from django.utils import timezone
    from .models import PushDelivery
    from .push import _ringing_call
    now=timezone.now()
    query=PushDelivery.objects.filter(sent_at__isnull=True,failed=False,available_at__lte=now).select_related('device','recipient')
    rows=list(filter_pilot_rows(query,scope,target,now)[:2])
    if len(rows)!=1:return None
    row=rows[0]
    if not row.device.enabled or row.device.user_id!=scope.recipient_id or not _ringing_call(row):return None
    return row
