"""Durable, account-bound push outbox. Payloads contain no message or financial details."""
import json, os
from datetime import timedelta
from urllib.request import Request, urlopen
from urllib.error import HTTPError
from django.db import transaction
from django.http import JsonResponse
from django.utils import timezone
from .models import PushDevice, PushDelivery
from .views import endpoint, text

@endpoint(['POST','DELETE'])
def devices(request):
    if request.method=='DELETE':
        PushDevice.objects.filter(user=request.actor).update(enabled=False)
    else:
        token=text(request.payload,'token',20,4096)
        PushDevice.objects.update_or_create(token=token,defaults={'user':request.actor,'enabled':request.payload.get('enabled',True) is True})
    return JsonResponse({'ok':True})

def enqueue(user_id,key,category,target,title,seconds=86400):
    now=timezone.now()
    for device in PushDevice.objects.filter(user_id=user_id,enabled=True,user__is_active=True):
        PushDelivery.objects.get_or_create(device=device,event_key=key,defaults={'recipient_id':user_id,'category':category,'target':str(target),'title':title,'expires_at':now+timedelta(seconds=seconds)})

def _ringing_call(row):
    from .models import InternalCall
    from .platform_features import blocked
    from uuid import UUID
    try:call_id=UUID(str(row.target))
    except (TypeError,ValueError):return None
    call=InternalCall.objects.filter(pk=call_id,callee_id=row.recipient_id,status='ringing',
        caller__is_active=True,callee__is_active=True).select_related('caller','callee').first()
    return call if call and call.mode in ('audio','video') and not blocked(call.callee,call.caller) else None

def send_one():
    # No credentials: leave the outbox intact and report unconfigured status.
    project=os.environ.get('FCM_PROJECT_ID','')
    if not project:return False
    from .fcm_credentials import JSON_ENV,FCM_SCOPE,FcmCredentialError,json_credentials,ANDROID_FCM_PROJECT
    from .fcm_pilot import PILOT_SEND,configured_pilot,pilot_requested,pilot_target,filter_pilot_rows
    configured_credentials=None
    scope=target=None
    # New Railway/JSON delivery mode never dispatches an unrestricted queue.
    # The old unflagged helper remains compatible for legacy ADC callers;
    # managed worker entrypoints separately require worker_ready().
    if JSON_ENV in os.environ or os.environ.get('LAYALI_PUSH_ENABLED')=='1' or pilot_requested():
        if (project!=ANDROID_FCM_PROJECT or os.environ.get('LAYALI_PUSH_ENABLED')!='1'
                or os.environ.get(PILOT_SEND)!='1'):return False
        scope=configured_pilot()
        target=pilot_target(scope)
        if target is None:return False
    if JSON_ENV in os.environ:
        # A staged but disabled sealed credential must never send, even if
        # someone accidentally invokes the management command directly.
        if os.environ.get('LAYALI_PUSH_ENABLED')!='1':return False
        # Invalid explicit credentials must not consume outbox attempts or
        # fall back to any other account.
        try:configured_credentials=json_credentials(project,os.environ[JSON_ENV])
        except FcmCredentialError:return False
    now=timezone.now()
    with transaction.atomic():
        query=PushDelivery.objects.select_for_update(skip_locked=True).filter(sent_at__isnull=True,failed=False,available_at__lte=now)
        if scope is not None:query=filter_pilot_rows(query,scope,target,now)
        row=query.order_by('id').first()
        if not row:return False
        device=row.device
        if row.expires_at<=now or not device.enabled or device.user_id!=row.recipient_id or not row.recipient.is_active:
            row.failed=True;row.save(update_fields=['failed']);return True
        from .platform_features import blocked
        if row.category=='messages':
            from django.contrib.auth import get_user_model
            peer=get_user_model().objects.filter(pk=row.target).first()
            from .message_requests import quiet_incoming
            if not peer or blocked(row.recipient,peer) or quiet_incoming(row.recipient_id,peer.pk):
                row.failed=True;row.save(update_fields=['failed']);return True
        if row.category=='calls' and not _ringing_call(row):
            row.failed=True;row.save(update_fields=['failed']);return True
        row.attempts+=1;row.available_at=now+timedelta(minutes=2);row.save(update_fields=['attempts','available_at'])
    try:
        import google.auth
        from google.auth.transport.requests import Request as AuthRequest
        if configured_credentials is None:
            credentials,_=google.auth.default(scopes=[FCM_SCOPE])
        else:
            credentials=configured_credentials
        credentials.refresh(AuthRequest())
        if scope is not None and (os.environ.get('LAYALI_PUSH_ENABLED')!='1'
                or os.environ.get(PILOT_SEND)!='1' or pilot_target(scope)!=target):
            # A stopped/expired pilot, account or device change cannot send.
            return True
        # Credential refresh may be slow. Recheck each delivery, not just calls,
        # so logout/rebind/disable/expiry and fresh privacy decisions are honored
        # immediately before the provider request. The client still verifies its
        # current account because a network send cannot be atomically rolled back.
        if (row.expires_at<=timezone.now() or not PushDevice.objects.filter(
                pk=device.pk,user_id=row.recipient_id,token=device.token,enabled=True,
                user__is_active=True).exists()):
            PushDelivery.objects.filter(pk=row.pk,sent_at__isnull=True).update(failed=True)
            return True
        if row.category=='messages':
            peer=get_user_model().objects.filter(pk=row.target,is_active=True).first()
            if not peer or blocked(row.recipient,peer) or quiet_incoming(row.recipient_id,peer.pk):
                PushDelivery.objects.filter(pk=row.pk,sent_at__isnull=True).update(failed=True)
                return True
        data={'category':row.category,'target':row.target,'account_id':str(row.recipient_id),'title':row.title,'event_id':str(row.pk)}
        if row.category=='calls':
            # The client receives only an account-bound call reference, verified
            # mode and absolute short expiry, never peer PII or room credentials.
            call=_ringing_call(row)
            if not call:
                PushDelivery.objects.filter(pk=row.pk,sent_at__isnull=True).update(failed=True)
                return True
            data.update(call_mode=call.mode,expires_at_ms=str(int(row.expires_at.timestamp()*1000)))
        message={'token':device.token,'data':data,'android':{'priority':'HIGH','ttl':str(max(1,int((row.expires_at-timezone.now()).total_seconds())))+'s'}}
        if scope is not None:message['android']['restricted_package_name']='com.aistudio.layalilounge.x9m4kp'
        # Data-only: Android checks the current account before showing an alert.
        req=Request('https://fcm.googleapis.com/v1/projects/'+project+'/messages:send',data=json.dumps({'message':message}).encode(),headers={'Authorization':'Bearer '+credentials.token,'Content-Type':'application/json'},method='POST')
        with urlopen(req,timeout=15) as response:response.read(65536)
        PushDelivery.objects.filter(pk=row.pk).update(sent_at=timezone.now())
    except HTTPError as error:
        detail=error.read(65536).decode('utf-8','replace')
        # INVALID_ARGUMENT can indicate a bad payload; only explicit unregistered disables a token.
        if 'UNREGISTERED' in detail:
            PushDevice.objects.filter(pk=device.pk,user_id=row.recipient_id,token=device.token).update(enabled=False)
            PushDelivery.objects.filter(pk=row.pk).update(failed=True)
        else:retry(row)
    except Exception:retry(row)
    return True

def retry(row):
    PushDelivery.objects.filter(pk=row.pk,sent_at__isnull=True).update(failed=row.attempts>=8,available_at=timezone.now()+timedelta(seconds=min(3600,2**row.attempts*10)))
