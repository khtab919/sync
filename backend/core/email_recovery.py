"""Opt-in web recovery. Existing mobile reset endpoints are unchanged."""
import logging
import re
import secrets
from datetime import timedelta
from django.conf import settings
from django.contrib.auth import get_user_model
from django.contrib.auth.password_validation import validate_password
from django.core.mail import EmailMultiAlternatives
from django.db import transaction
from django.http import JsonResponse
from django.shortcuts import render
from django.template.loader import render_to_string
from django.utils import timezone
from django.utils.crypto import salted_hmac, constant_time_compare
from django.views.decorators.cache import never_cache
from django.views.decorators.http import require_GET
from .identity import normalize_email, email_matches
from .models import AuthRateLimit, EmailRecoveryCode, PushDevice, SessionToken
from .views import ApiError, endpoint, password_value

TTL = timedelta(minutes=10)
logger = logging.getLogger(__name__)
GENERIC = {'ok': True, 'message': 'إذا كان البريد مسجلاً ومؤهلاً، ستصلك رسالة الاستعادة.'}


def digest(salt, value):
    return salted_hmac('relaxia-email-recovery:' + salt, value, algorithm='sha256').hexdigest()


def key_for(email):
    return digest('email', email)


def code_digest(challenge, code, user):
    # Password and email changes invalidate outstanding codes.
    state = f'{user.pk}:{user.password}:{user.email}' if user else 'dummy'
    return digest('code', f'{challenge.key}:{challenge.nonce}:{state}:{code}')


def mail_code(user, code):
    context = {'code': code, 'minutes': 10}
    message = EmailMultiAlternatives(
        subject='رمز التحقق من Relaxia | Relaxia verification code',
        body=render_to_string('core/mail/recovery.txt', context),
        from_email=settings.DEFAULT_FROM_EMAIL, to=[user.email])
    message.attach_alternative(render_to_string('core/mail/recovery.html', context), 'text/html')
    return message.send(fail_silently=False)


def configured():
    # Never advertise sending if production SMTP is not explicitly configured.
    return bool(settings.EMAIL_HOST and settings.DEFAULT_FROM_EMAIL)


@endpoint(['POST'], authenticated=False)
def request_code(request):
    email = normalize_email(request.payload.get('email'))
    if not configured():
        raise ApiError('email_not_configured', 503)
    now = timezone.now()
    key = key_for(email)
    # Durable per-recipient limit independent of client IP. Cooldown prevents
    # repeated mail and limits an attacker invalidating a user's fresh code.
    with transaction.atomic():
        AuthRateLimit.objects.get_or_create(key=key, defaults={'window_start': now})
        limit = AuthRateLimit.objects.select_for_update().get(key=key)
        if now - limit.window_start >= timedelta(hours=1):
            limit.window_start, limit.attempts = now, 0
        prior = EmailRecoveryCode.objects.filter(pk=key).first()
        if limit.attempts >= 3 or (prior and now - prior.issued_at < timedelta(seconds=60)):
            return JsonResponse(GENERIC)
        limit.attempts += 1
        limit.save()
        # Staff recovery remains with the pre-existing flow; cannot use numeric
        # codes to enter admin accounts, and ambiguous addresses never send.
        users = list(email_matches(email).filter(is_active=True)[:2])
        user = users[0] if len(users) == 1 and not users[0].is_staff else None
        code = f'{secrets.randbelow(1_000_000):06d}'
        challenge = EmailRecoveryCode(key=key, user=user, nonce=secrets.token_hex(16),
                                      expires_at=now + TTL, issued_at=now)
        challenge.digest = code_digest(challenge, code, user)
        EmailRecoveryCode.objects.update_or_create(key=key, defaults={
            'user': user, 'nonce': challenge.nonce, 'digest': challenge.digest,
            'expires_at': challenge.expires_at, 'issued_at': now, 'attempts': 0,
            'consumed': False})
    if user:
        try:
            if mail_code(user, code) != 1:
                raise RuntimeError('SMTP send did not report success')
        except Exception:
            # Generic public result, no PII or secret in logs. Do not leave a
            # usable challenge if the transport failed.
            EmailRecoveryCode.objects.filter(pk=key, nonce=challenge.nonce).update(consumed=True)
            logger.warning('Relaxia recovery email transport failed')
    return JsonResponse(GENERIC)


@endpoint(['POST'], authenticated=False)
def confirm_code(request):
    email = normalize_email(request.payload.get('email'))
    code = request.payload.get('code')
    if not isinstance(code, str) or not re.fullmatch(r'[0-9]{6}', code):
        raise ApiError('invalid_reset_code')
    password = password_value(request.payload, 8)
    success = False
    with transaction.atomic():
        challenge = EmailRecoveryCode.objects.select_for_update().filter(pk=key_for(email)).first()
        if challenge and not challenge.consumed and challenge.expires_at > timezone.now() and challenge.attempts < 5:
            user = get_user_model().objects.select_for_update().filter(pk=challenge.user_id, is_active=True, is_staff=False).first()
            correct = constant_time_compare(challenge.digest, code_digest(challenge, code, user))
            if user and correct:
                validate_password(password, user)
                user.set_password(password)
                user.save(update_fields=['password'])
                challenge.consumed = True
                SessionToken.objects.filter(user=user).delete()
                PushDevice.objects.filter(user=user).update(enabled=False)
                success = True
            else:
                challenge.attempts += 1
                challenge.consumed = challenge.attempts >= 5
            challenge.save(update_fields=['attempts', 'consumed'])
    if not success:
        raise ApiError('invalid_reset_code')
    return JsonResponse({'ok': True})


@never_cache
@require_GET
def page(request):
    response = render(request, 'core/recovery.html')
    response['Referrer-Policy'] = 'no-referrer'
    response['X-Robots-Tag'] = 'noindex, nofollow'
    return response
