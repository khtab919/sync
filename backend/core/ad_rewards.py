"""AdMob SSV awards personal promotional points, never wallet balance."""

import base64
import json
import os
import re
import uuid
from datetime import timedelta, timezone as utc
from functools import lru_cache
from urllib.parse import parse_qsl

from cryptography.exceptions import InvalidSignature, UnsupportedAlgorithm
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec
from django.contrib.auth import get_user_model
from django.db import IntegrityError, transaction
from django.db.models import Sum
from django.http import JsonResponse
from django.utils import timezone

from .models import AdRewardAttempt
from .views import ApiError, endpoint


ITEM = 'promo_coins'
ADMOB_NATIVE_UNIT = 'ca-app-pub-4967618709234736/9709848254'
ADMOB_REWARDED_UNIT = 'ca-app-pub-4967618709234736/3529426596'
ADMOB_REWARD_ITEM = 'نقطة ترويجية'
ADMOB_REWARD_AMOUNT = 1
ATTEMPT_LIMIT = 5
_TOKEN = re.compile(r'[A-Za-z0-9_-]{1,180}={0,2}')
_EVENT = re.compile(r'[0-9A-Fa-f]{16,128}')


@lru_cache(maxsize=2)
def _public_keys(raw):
    if len(raw) > 25000:
        return {}
    keys = {}
    try:
        for row in json.loads(raw)['keys'][:25]:
            key = serialization.load_der_public_key(base64.b64decode(row['base64'], validate=True))
            if isinstance(key, ec.EllipticCurvePublicKey) and key.curve.name == 'secp256r1':
                keys[str(int(row['keyId']))] = key
    except (KeyError, ValueError, TypeError, RecursionError, UnsupportedAlgorithm):
        return {}
    return keys


def _ad_config():
    if os.getenv('RELAXIA_ADMOB_REWARDED_ENABLED') != '1':
        return None
    unit = os.getenv('RELAXIA_ADMOB_REWARDED_UNIT', '')
    if unit != ADMOB_REWARDED_UNIT or os.getenv('RELAXIA_ADMOB_REWARD_AMOUNT') != str(ADMOB_REWARD_AMOUNT):
        return None
    keys = _public_keys(os.getenv('RELAXIA_ADMOB_PUBLIC_KEYS_JSON', '{}'))
    return (unit, ADMOB_REWARD_AMOUNT, keys) if keys else None


def native_offer():
    if (os.getenv('RELAXIA_ADMOB_NATIVE_ENABLED') == '1' and
            os.getenv('RELAXIA_ADMOB_NATIVE_UNIT') == ADMOB_NATIVE_UNIT):
        return {'enabled': True, 'ad_unit_id': ADMOB_NATIVE_UNIT}
    return {'enabled': False}


def reward_offer():
    config = _ad_config()
    if not config:
        return {'enabled': False}
    unit, amount, _ = config
    return {'enabled': True, 'amount': amount, 'item': ITEM, 'ad_unit_id': unit}


def _private(data):
    response = JsonResponse(data)
    response['Cache-Control'] = 'private, no-store'
    return response


@endpoint(['POST'])
def attempt(request):
    config = _ad_config()
    if not config:
        raise ApiError('rewarded_ads_unavailable', 404)
    if request.payload:
        raise ApiError('invalid_input')
    unit, amount, _ = config
    now = timezone.now()
    today = now.astimezone(utc.utc).replace(hour=0, minute=0, second=0, microsecond=0)
    with transaction.atomic():
        get_user_model().objects.select_for_update().get(pk=request.actor.pk)
        rows = AdRewardAttempt.objects.filter(user=request.actor, created_at__gte=today)
        active = rows.filter(provider_event__isnull=True, expires_at__gt=now,
                             ad_unit_id=unit, amount=amount).order_by('-created_at').first()
        if active is None:
            if rows.count() >= ATTEMPT_LIMIT:
                raise ApiError('reward_attempt_limit', 429)
            active = AdRewardAttempt.objects.create(user=request.actor, created_at=now,
                                                     expires_at=now + timedelta(minutes=15),
                                                     ad_unit_id=unit, amount=amount)
    return _private({'attempt': str(active.pk), 'expires_in': max(1, int((active.expires_at - now).total_seconds()))})


@endpoint(['GET'])
def status(request):
    earned = AdRewardAttempt.objects.filter(user=request.actor, earned_at__isnull=False)
    amount = earned.aggregate(n=Sum('amount'))['n'] or 0
    result = {'promo_coins': amount}
    raw_attempt = request.GET.get('attempt')
    if raw_attempt is not None:
        try:
            attempt_id = uuid.UUID(raw_attempt)
        except ValueError as exc:
            raise ApiError('invalid_input') from exc
        result['confirmed'] = earned.filter(pk=attempt_id).exists()
    return _private(result)


def _verify(query, keys):
    if not query.isascii() or len(query) > 4096:
        raise ApiError('invalid_callback')
    match = re.fullmatch(r'([^\r\n]+)&signature=([^&]+)&key_id=([0-9]{1,20})', query)
    if not match:
        raise ApiError('invalid_callback')
    signed, encoded, key_id = match.groups()
    if not _TOKEN.fullmatch(encoded) or key_id not in keys:
        raise ApiError('invalid_callback_signature', 403)
    try:
        signature = base64.b64decode(encoded + '=' * (-len(encoded) % 4), altchars=b'-_', validate=True)
        keys[key_id].verify(signature, signed.encode('ascii'), ec.ECDSA(hashes.SHA256()))
    except (InvalidSignature, ValueError):
        raise ApiError('invalid_callback_signature', 403)
    pairs = parse_qsl(signed, strict_parsing=True, keep_blank_values=True, errors='strict', max_num_fields=12)
    fields = dict(pairs)
    if len(fields) != len(pairs) or 'signature' in fields or 'key_id' in fields:
        raise ApiError('invalid_callback')
    return fields


@endpoint(['GET'], authenticated=False)
def admob(request):
    config = _ad_config()
    if not config:
        raise ApiError('rewarded_ads_unavailable', 404)
    unit, _, keys = config
    fields = _verify(request.META.get('QUERY_STRING', ''), keys)
    try:
        nonce = uuid.UUID(fields['custom_data'])
    except (KeyError, ValueError):
        raise ApiError('invalid_callback') from None
    event = fields.get('transaction_id', '')
    if (not _EVENT.fullmatch(event) or fields.get('ad_unit') not in (unit, unit.split('/')[1]) or
            fields.get('reward_item') != ADMOB_REWARD_ITEM):
        raise ApiError('unexpected_reward')
    event = event.lower()
    signed_at = fields.get('timestamp', '')
    if not re.fullmatch(r'[0-9]{13,16}', signed_at) or len(signed_at) not in (13, 16):
        raise ApiError('invalid_reward_time')
    millis = int(signed_at) if len(signed_at) == 13 else int(signed_at) // 1000
    now_ms = int(timezone.now().timestamp() * 1000)
    if not now_ms - 86400000 <= millis <= now_ms + 120000:
        raise ApiError('invalid_reward_time')
    try:
        with transaction.atomic():
            row = AdRewardAttempt.objects.select_for_update().get(pk=nonce, user__is_active=True)
            if row.ad_unit_id != unit or str(row.amount) != fields.get('reward_amount'):
                raise ApiError('unexpected_reward', 409)
            if row.provider_event == event:
                return _private({'ok': True})
            if row.provider_event:
                raise ApiError('unexpected_reward', 409)
            if not int(row.created_at.timestamp() * 1000) - 120000 <= millis <= int(row.expires_at.timestamp() * 1000):
                raise ApiError('expired_reward_attempt')
            row.provider_event = event
            row.earned_at = timezone.now()
            row.save(update_fields=['provider_event', 'earned_at'])
    except AdRewardAttempt.DoesNotExist:
        raise ApiError('unknown_reward_attempt', 404) from None
    except IntegrityError:
        raise ApiError('reward_event_reused', 409)
    return _private({'ok': True})
