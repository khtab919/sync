"""First-party, opt-in manual deposits. No card data, browser bearer tokens or automatic credit."""
import hashlib
import io
import os
import re
import secrets
import uuid
from datetime import timedelta
from decimal import Decimal, ROUND_HALF_UP
from urllib.parse import urlsplit

from django.contrib.auth import authenticate, get_user_model
from django.core.files.base import ContentFile
from django.db import IntegrityError, transaction
from django.db.models import Sum
from django.http import Http404, HttpResponse, JsonResponse
from django.shortcuts import render, redirect
from django.middleware.csrf import rotate_token
from django.utils import timezone
from django.views.decorators.cache import never_cache
from django.views.decorators.csrf import csrf_protect
from django.views.decorators.http import require_http_methods

from . import bank_transfer, commerce
from .admin_discipline import enforce
from .admin_security import blocked
from .identity import email_matches, lock_registry, normalize_email
from .models import AdminFeature, AuthRateLimit, Profile, TopUp, TopUpQuote, UploadedMedia
from .views import ApiError, endpoint

User = get_user_model()
SESSION_KEY = 'relaxia_manual_deposit_session_v1'
QUOTE_KEY = 'relaxia_manual_deposit_quote_v1'
HOSTS = {'relaxia.space', 'relaxia-mobile-production.up.railway.app'}
METHODS = {'usdt': 'ext_usdt', 'banktr': 'ext_banktr'}
REVERSE = {v:k for k,v in METHODS.items()}
MIN_USDT = Decimal('15.00')
MAX_RECEIPT = 8 * 1024 * 1024


def valid_iban(value):
    if not re.fullmatch(r'TR[0-9]{24}', value): return False
    return int(''.join(str(ord(c)-55) if c.isalpha() else c for c in value[4:]+value[:4])) % 97 == 1


def configured_url(request):
    # Operational enablement is intentionally a separate flag from deployment readiness.
    if os.environ.get('RELAXIA_DEPOSIT_PORTAL_ENABLED') != '1' or os.environ.get('RELAXIA_DEPOSIT_PORTAL_VERIFIED') != '1': return ''
    raw = os.environ.get('RELAXIA_DEPOSIT_PORTAL_URL', '')
    try: url = urlsplit(raw)
    except ValueError: return ''
    if url.scheme != 'https' or url.netloc not in HOSTS or url.path != '/deposit/' or url.query or url.fragment: return ''
    if raw != 'https://' + url.netloc + '/deposit/' or not request.is_secure() or request.get_host() != url.netloc: return ''
    if not destinations() or AdminFeature.objects.filter(key='payments', enabled=False).exists(): return ''
    return raw


def destinations():
    options = {}
    address = os.environ.get('RELAXIA_DEPOSIT_BEP20_ADDRESS', '').strip()
    if os.environ.get('RELAXIA_DEPOSIT_BEP20_ENABLED') == '1' and re.fullmatch(r'0x[0-9a-fA-F]{40}', address) and address.lower() != '0x'+'0'*40:
        options['usdt'] = {'destination': address, 'title': 'USDT · BEP20', 'recipient': ''}
    iban = os.environ.get('RELAXIA_DEPOSIT_BANK_IBAN', '').replace(' ', '').upper()
    recipient = os.environ.get('RELAXIA_DEPOSIT_BANK_RECIPIENT', '').strip()
    if os.environ.get('RELAXIA_DEPOSIT_BANK_ENABLED') == '1' and valid_iban(iban) and 2 <= len(recipient) <= 120:
        options['banktr'] = {'destination': iban, 'title': 'تحويل بنكي · TRY', 'recipient': recipient}
    return options


def may_deposit(user):
    enforce(user)
    if blocked(user, 'ban') or not Profile.objects.filter(user=user).exists(): raise ApiError('account_restricted', 403)
    if AdminFeature.objects.filter(key='payments', enabled=False).exists(): raise ApiError('feature_maintenance', 503)


@never_cache
@endpoint(['GET'])
def availability(request):
    # Authenticated app only receives the standalone, verified HTTPS origin, never a token or UID.
    url = configured_url(request)
    if url:
        try: may_deposit(request.actor)
        except ApiError: url = ''
    return JsonResponse({'enabled': bool(url), 'url': url})


def limit(key, cap, minutes):
    digest = hashlib.sha256(('deposit-portal:'+key).encode()).hexdigest(); now=timezone.now()
    with transaction.atomic():
        AuthRateLimit.objects.get_or_create(key=digest, defaults={'window_start':now})
        row=AuthRateLimit.objects.select_for_update().get(key=digest)
        if now-row.window_start>=timedelta(minutes=minutes): row.window_start, row.attempts=now,0
        row.attempts+=1; row.save(update_fields=['window_start','attempts'])
        exceeded=row.attempts>cap
    if exceeded: raise ApiError('too_many_attempts',429)


def actor(request):
    data=request.session.get(SESSION_KEY)
    if not isinstance(data,dict): return None
    try:
        if int(data['expires'])<=int(timezone.now().timestamp()): raise ValueError()
        user=User.objects.get(pk=data['user'],is_active=True)
        if not secrets.compare_digest(str(data['auth']),user.get_session_auth_hash()): raise ValueError()
        may_deposit(user)
        return user
    except (KeyError,TypeError,ValueError,User.DoesNotExist,ApiError):
        request.session.pop(SESSION_KEY,None); request.session.pop(QUOTE_KEY,None)
        return None


def login(request):
    # Dedicated portal-only session key; never authenticates into Django admin or API.
    limit('ip:'+str(request.META.get('REMOTE_ADDR','unknown')), 30, 15)
    email=normalize_email(request.POST.get('email')); password=request.POST.get('password','')
    limit('mail:'+email, 8, 15)
    if not isinstance(password,str) or not 1<=len(password)<=128: raise ApiError('invalid_credentials',401)
    matches=list(email_matches(email)[:2])
    if len(matches)!=1:
        User().set_password(password); raise ApiError('invalid_credentials',401)
    user=authenticate(request,username=matches[0].username,password=password)
    if not user: raise ApiError('invalid_credentials',401)
    may_deposit(user)
    request.session.cycle_key()
    rotate_token(request)
    request.session[SESSION_KEY]={'user':user.pk,'auth':user.get_session_auth_hash(),'expires':int((timezone.now()+timedelta(minutes=30)).timestamp())}
    request.session.pop(QUOTE_KEY,None)


def price(method,cents):
    if type(cents) is not int or not 100<=cents<=1000000: raise ApiError('invalid_amount_cents')
    # Both rails share existing native rate sources and bonus calculation. No new bank minimum.
    rate=bank_transfer.transfer_rate() if method=='banktr' else commerce.manual_usdt_rate()
    value=(Decimal(cents)*rate/100).quantize(Decimal('.01'),rounding=ROUND_HALF_UP)
    if not value.is_finite() or value<=0: raise ApiError('invalid_payment_amount')
    if method=='usdt' and value<MIN_USDT: raise ApiError('minimum_15_usdt')
    return value


def make_quote(user,method,cents):
    option=destinations().get(method)
    if not option: raise ApiError('payment_method_unavailable',409)
    payable=price(method,cents)
    with transaction.atomic():
        User.objects.select_for_update().get(pk=user.pk)
        return TopUpQuote.objects.create(user=user,method=METHODS[method],amount_cents=cents,bonus_cents=commerce.bonus_for(cents),payment_amount=payable,payment_currency='USDT' if method=='usdt' else 'TRY',destination=option['destination'],expires_at=timezone.now()+timedelta(minutes=30))


def clean_image(upload):
    if not upload or not 16<=upload.size<=MAX_RECEIPT: raise ApiError('invalid_receipt')
    from PIL import Image, UnidentifiedImageError
    try:
        raw=upload.read(MAX_RECEIPT+1)
        if len(raw)>MAX_RECEIPT: raise ApiError('invalid_receipt')
        with Image.open(io.BytesIO(raw)) as im:
            if im.format not in ('JPEG','PNG','WEBP') or im.width*im.height>25000000: raise ApiError('invalid_receipt')
            im.load(); im.thumbnail((2048,2048)); dest=io.BytesIO(); im.convert('RGB').save(dest,'JPEG',quality=88)
            raw=dest.getvalue()
    except (UnidentifiedImageError,OSError,Image.DecompressionBombError): raise ApiError('invalid_receipt')
    return raw, hashlib.sha256(raw).hexdigest()


def canonical_reference(method,value):
    value=str(value or '').strip()
    if method=='usdt':
        tx=value.lower().removeprefix('0x')
        if not re.fullmatch('[0-9a-f]{64}',tx): raise ApiError('invalid_transaction_hash')
        return '0x'+tx
    if not re.fullmatch(r'[A-Za-z0-9_-]{4,80}',value): raise ApiError('invalid_transaction_reference')
    return 'banktr:'+value


def submit(user,quote_id,reference,upload):
    try: quote_id=uuid.UUID(str(quote_id))
    except (ValueError,TypeError): raise ApiError('invalid_quote')
    preliminary=TopUpQuote.objects.filter(pk=quote_id,user=user,method__in=REVERSE).first()
    if not preliminary: raise ApiError('invalid_quote',404)
    if preliminary.expires_at<=timezone.now(): raise ApiError('quote_expired',409)
    raw,digest=clean_image(upload); stored=None
    try:
        with transaction.atomic():
            # Serialize sanitized receipt comparison across portal users; DB uniqueness still guards transaction and quote.
            lock_registry()
            User.objects.select_for_update().get(pk=user.pk)
            quote=TopUpQuote.objects.select_for_update().filter(pk=quote_id,user=user,method__in=REVERSE).first()
            if not quote: raise ApiError('invalid_quote',404)
            method=REVERSE[quote.method]
            if not destinations().get(method): raise ApiError('payment_method_unavailable',409)
            if quote.expires_at<=timezone.now(): raise ApiError('quote_expired',409)
            if method=='usdt' and (quote.payment_currency!='USDT' or quote.payment_amount<MIN_USDT): raise ApiError('minimum_15_usdt')
            # A receipt for a changed destination must be reviewed through support, never silently redirected.
            if quote.destination!=destinations()[method]['destination']: raise ApiError('destination_changed',409)
            ref=canonical_reference(method,reference)
            if TopUp.objects.filter(quote=quote).exists(): raise ApiError('purchase_already_submitted',409)
            if TopUp.objects.filter(transaction_hash=ref).exists(): raise ApiError('transaction_already_submitted',409)
            # Portal duplicate comparison uses content-derived filenames only on sanitized portal receipts.
            if TopUp.objects.filter(receipt__file__contains='portalproof-'+digest).exists(): raise ApiError('receipt_already_submitted',409)
            used=UploadedMedia.objects.filter(owner=user).aggregate(n=Sum('size'))['n'] or 0
            if used+len(raw)>500*1024*1024: raise ApiError('storage_limit',429)
            receipt=UploadedMedia(owner=user,purpose='receipt',size=len(raw),mime='image/jpeg')
            receipt.file.save('portalproof-'+digest+'.jpg',ContentFile(raw),save=False); stored=receipt.file
            receipt.save()
            row=TopUp.objects.create(user=user,method=method,quote=quote,late_submission=False,amount_cents=quote.amount_cents,bonus_cents=quote.bonus_cents,transaction_hash=ref,receipt=receipt,status='pending')
            return row
    except IntegrityError:
        if stored: stored.delete(save=False)
        raise ApiError('transaction_already_submitted',409)
    except Exception:
        if stored: stored.delete(save=False)
        raise


MESSAGES={'invalid_credentials':'تعذر تسجيل الدخول. تأكد من بياناتك.','too_many_attempts':'محاولات كثيرة. حاول لاحقاً.','minimum_15_usdt':'الحد الأدنى لهذه الطريقة هو 15 USDT.','invalid_amount_cents':'أدخل عدد كوينز صحيحاً ضمن الحد المعروض.','payment_method_unavailable':'الطريقة غير متاحة حالياً.','quote_expired':'انتهت صلاحية الطلب. لا تحول مبلغاً جديداً؛ إذا دفعت سابقاً، تواصل مع الدعم.','invalid_receipt':'أرفق صورة إيصال واضحة بصيغة JPG أو PNG أو WEBP حتى 8 MB.','invalid_transaction_hash':'أدخل معرّف معاملة BEP20 صحيحاً.','invalid_transaction_reference':'أدخل مرجع الحوالة البنكية.','purchase_already_submitted':'تم إرسال إثبات هذا الطلب سابقاً.','transaction_already_submitted':'تم استخدام مرجع المعاملة سابقاً.','receipt_already_submitted':'تم استخدام هذه الصورة سابقاً.','destination_changed':'تغيرت بيانات الاستلام. تواصل مع الدعم قبل أي تحويل جديد.','invalid_quote':'تعذر العثور على طلب صالح.','account_restricted':'الحساب غير متاح لهذه العملية.','feature_maintenance':'الشحن الخارجي غير متاح حالياً.'}


def render_portal(request,user=None,error='',status=200):
    methods=destinations(); quote=None; rows=[]; details=None
    if user:
        rows=TopUp.objects.filter(user=user,quote__method__in=REVERSE).order_by('-created_at')[:15]
        try: quote=TopUpQuote.objects.filter(pk=uuid.UUID(request.session.get(QUOTE_KEY,'')),user=user,method__in=REVERSE,expires_at__gt=timezone.now(),topup__isnull=True).first()
        except (ValueError,TypeError): pass
        if quote:
            details=methods.get(REVERSE[quote.method]);
            if not details or details['destination']!=quote.destination: quote=None; details=None
    response=render(request,'core/deposit_portal.html',{'actor':user,'methods':methods,'quote':quote,'details':details,'rows':rows,'error':error},status=status)
    response['Referrer-Policy']='no-referrer'; response['Content-Security-Policy']="default-src 'none'; style-src 'unsafe-inline'; form-action 'self'; base-uri 'none'; frame-ancestors 'none'"
    return response


@never_cache
@csrf_protect
@require_http_methods(['GET','POST'])
def portal(request):
    if not configured_url(request): raise Http404()
    user=actor(request)
    if request.method=='GET': return render_portal(request,user)
    action=request.POST.get('action')
    try:
        if action=='logout':
            request.session.pop(SESSION_KEY,None); request.session.pop(QUOTE_KEY,None); request.session.cycle_key(); return redirect('/deposit/')
        if action=='login':
            login(request); return redirect('/deposit/')
        if not user: return render_portal(request,None,'سجّل الدخول أولاً.',401)
        may_deposit(user); limit('user:'+str(user.pk),20,15)
        if action=='quote':
            value=request.POST.get('coins','')
            if not re.fullmatch(r'[0-9]{1,7}',value): raise ApiError('invalid_amount_cents')
            quote=make_quote(user,request.POST.get('method'),int(value)); request.session[QUOTE_KEY]=str(quote.pk)
        elif action=='submit':
            submit(user,request.POST.get('quote_id'),request.POST.get('reference'),request.FILES.get('receipt')); request.session.pop(QUOTE_KEY,None)
        else: raise ApiError('invalid_action')
        return redirect('/deposit/')
    except ApiError as exc:
        return render_portal(request,user,MESSAGES.get(exc.message,'تعذرت العملية. حاول لاحقاً أو تواصل مع الدعم.'),exc.status)
