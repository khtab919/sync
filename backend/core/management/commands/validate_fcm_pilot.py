"""FCM HTTP v1 validation only, never a real notification send.

The operator must explicitly invoke this command for a new ringing call between
the two bound synthetic accounts and one registered callee device. Worker and
actual-send flags must remain off. No outbox mutation, no token/key output.
"""
import json
import os
from urllib.request import Request,urlopen
from urllib.error import HTTPError
from django.core.management.base import BaseCommand,CommandError
from django.utils import timezone
from core.fcm_credentials import JSON_ENV,ANDROID_FCM_PROJECT,json_credentials,FcmCredentialError
from core.fcm_pilot import PILOT_SEND,configured_pilot,pilot_target,filter_pilot_rows
from core.models import PushDelivery
from core.push import _ringing_call


def actual_delivery_off():
    return os.environ.get('LAYALI_PUSH_ENABLED')!='1' and os.environ.get(PILOT_SEND)!='1'


def pending_row(scope,target):
    now=timezone.now()
    query=PushDelivery.objects.filter(sent_at__isnull=True,failed=False,available_at__lte=now).select_related('device','recipient')
    rows=list(filter_pilot_rows(query,scope,target,now)[:2])
    if len(rows)!=1:return None
    row=rows[0]
    if not row.device.enabled or row.device.user_id!=scope.recipient_id or not _ringing_call(row):
        return None
    return row


class Command(BaseCommand):
    help='Validate one explicitly scoped synthetic FCM call (validate_only=true; no actual send or queue mutation).'

    def handle(self,*args,**options):
        if not actual_delivery_off():
            raise CommandError('Disable both actual delivery flags before validation.')
        scope=configured_pilot()
        target=pilot_target(scope)
        if target is None:
            raise CommandError('An unexpired exact two-account pilot and one new ringing call/device are required.')
        row=pending_row(scope,target)
        if row is None:
            raise CommandError('No exact unexpired pending test call delivery.')
        project=os.environ.get('FCM_PROJECT_ID','')
        try:
            credentials=json_credentials(project,os.environ.get(JSON_ENV,''))
        except FcmCredentialError:
            raise CommandError('Dedicated sealed FCM credentials do not validate locally.') from None
        try:
            from google.auth.transport.requests import Request as AuthRequest
            credentials.refresh(AuthRequest())
            if not actual_delivery_off() or pilot_target(scope)!=target:
                raise CommandError('Pilot expired or changed; no request sent.')
            current=pending_row(scope,target)
            if current is None or current.pk!=row.pk or current.device.token!=row.device.token:
                raise CommandError('Pilot pending call/device changed; no request sent.')
            call=_ringing_call(current)
            if call is None:raise CommandError('Call no longer ringing; no request sent.')
            data={'category':'calls','target':current.target,'account_id':str(current.recipient_id),
                  'title':current.title,'event_id':str(current.pk),'call_mode':call.mode,
                  'expires_at_ms':str(int(current.expires_at.timestamp()*1000))}
            message={'token':current.device.token,'data':data,'android':{'priority':'HIGH',
                'ttl':str(max(1,int((current.expires_at-timezone.now()).total_seconds())))+'s',
                'restricted_package_name':'com.aistudio.layalilounge.x9m4kp'}}
            # Fixed true, never derived from CLI args or environment.
            request=Request('https://fcm.googleapis.com/v1/projects/'+ANDROID_FCM_PROJECT+'/messages:send',
                data=json.dumps({'validate_only':True,'message':message}).encode(),
                headers={'Authorization':'Bearer '+credentials.token,'Content-Type':'application/json'},method='POST')
            with urlopen(request,timeout=15) as response:response.read(65536)
        except CommandError:raise
        except HTTPError as error:
            raise CommandError(f'FCM validation rejected (HTTP {error.code}); no notification delivered.') from None
        except Exception:
            raise CommandError('FCM validation failed; no notification delivered.') from None
        self.stdout.write(self.style.SUCCESS('FCM accepted validation only. No notification delivered or outbox row changed.'))
