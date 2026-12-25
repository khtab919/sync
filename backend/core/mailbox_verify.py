"""Optional mailbox proof, independent of authentication and identity verification."""
import secrets
import logging
from datetime import timedelta
from urllib.parse import quote
from django.conf import settings
from django.core import signing
from django.contrib.auth import get_user_model
from django.db import transaction
from django.http import JsonResponse
from django.shortcuts import render
from django.utils import timezone
from django.utils.crypto import salted_hmac, constant_time_compare
from django.views.decorators.cache import never_cache
from django.views.decorators.http import require_GET
from .brand_mail import mailbox_key, build_message, enqueue, safe_link
from .identity import normalize_email, email_matches
from .models import AuthRateLimit, MailboxProof
from .views import endpoint, ApiError, text
LOG=logging.getLogger(__name__)
SALT='relaxia-mailbox-confirm-v1'


def token_hash(token):
    return salted_hmac(SALT,token,algorithm='sha256').hexdigest()


@endpoint(['POST'])
def request_proof(request):
    if not (settings.RELAXIA_TRANSACTIONAL_EMAIL_ENABLED and settings.EMAIL_HOST and settings.DEFAULT_FROM_EMAIL and settings.RELAXIA_EMAIL_PUBLIC_ORIGIN.startswith('https://')):
        raise ApiError('email_not_configured',503)
    now=timezone.now()
    with transaction.atomic():
        user=get_user_model().objects.select_for_update().get(pk=request.actor.pk)
        if not user.is_active or user.is_staff or not user.check_password(text(request.payload,'current_password',1,128)):
            raise ApiError('reauthentication_required',403)
        email=normalize_email(user.email)
        if email_matches(email).count()!=1:
            raise ApiError('invalid_email')
        key=mailbox_key(email)
        row,_=MailboxProof.objects.get_or_create(user=user)
        if row.verified_key==key:
            return JsonResponse({'ok':True,'verified':True})
        limit_key=token_hash('limit:'+key)
        AuthRateLimit.objects.get_or_create(key=limit_key,defaults={'window_start':now})
        limit=AuthRateLimit.objects.select_for_update().get(key=limit_key)
        if now-limit.window_start>=timedelta(hours=1):
            limit.window_start,limit.attempts=now,0
        if limit.attempts>=3 or (row.last_request and now-row.last_request<timedelta(seconds=60)):
            raise ApiError('too_many_attempts',429)
        nonce=secrets.token_urlsafe(24)
        token=signing.dumps({'uid':user.pk,'nonce':nonce,'mail':key},salt=SALT)
        link=safe_link(settings.RELAXIA_EMAIL_PUBLIC_ORIGIN.rstrip('/')+'/account/verify-email/#'+quote(token,safe=''))
        if not link:raise ApiError('email_not_configured',503)
        limit.attempts+=1;limit.save()
        row.pending_key=key;row.nonce_digest=token_hash(nonce);row.expires_at=now+timedelta(minutes=15);row.last_request=now
        row.save()
    try:
        if build_message('verify',email,{'link':link,'minutes':15}).send(fail_silently=False)!=1:
            raise RuntimeError('transport rejected')
    except Exception:
        MailboxProof.objects.filter(user_id=user.pk,nonce_digest=token_hash(nonce)).update(nonce_digest='',pending_key='',expires_at=None)
        LOG.warning('Relaxia mailbox confirmation transport failed')
        raise ApiError('email_delivery_unavailable',503)
    return JsonResponse({'ok':True,'verified':False})


@endpoint(['POST'],authenticated=False)
def confirm(request):
    if not settings.RELAXIA_TRANSACTIONAL_EMAIL_ENABLED:
        raise ApiError('email_not_configured',503)
    try:
        data=signing.loads(text(request.payload,'token',10,512),salt=SALT,max_age=900)
        if set(data)!= {'uid','nonce','mail'}:raise ValueError
    except (signing.BadSignature,ValueError,TypeError):
        raise ApiError('invalid_email_verification')
    with transaction.atomic():
        user=get_user_model().objects.select_for_update().filter(pk=data['uid'],is_active=True,is_staff=False).first()
        row=MailboxProof.objects.select_for_update().filter(user=user).first() if user else None
        if (not row or not row.expires_at or row.expires_at<=timezone.now()
                or not constant_time_compare(row.pending_key,mailbox_key(user.email))
                or not constant_time_compare(row.pending_key,data['mail'])
                or not constant_time_compare(row.nonce_digest,token_hash(data['nonce']))
                or email_matches(normalize_email(user.email)).count()!=1):
            raise ApiError('invalid_email_verification')
        row.verified_key=row.pending_key;row.pending_key='';row.nonce_digest='';row.expires_at=None
        row.save()
        enqueue('welcome',user,'mailbox:'+row.verified_key)
    # This endpoint NEVER issues an auth token, grants any role or changes profile.identity_verified.
    return JsonResponse({'ok':True,'email_verified':True})


@never_cache
@require_GET
def page(request):
    response=render(request,'core/verify_email.html')
    response['Referrer-Policy']='no-referrer'
    response['X-Robots-Tag']='noindex, nofollow'
    return response
