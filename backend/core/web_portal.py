"""Opt-in first-party browser UI. Same accounts/DB and content access as mobile, no bearer in browser."""
import hashlib
import os
import re
import secrets
from datetime import timedelta
from urllib.parse import urlsplit

from django.contrib.auth import get_user_model
from django.db import IntegrityError, transaction
from django.db.models import Q
from django.http import Http404, HttpResponse
from django.middleware.csrf import rotate_token
from django.shortcuts import render, redirect
from django.urls import reverse
from django.utils import timezone
from django.views.decorators.cache import never_cache
from django.views.decorators.csrf import csrf_protect
from django.views.decorators.http import require_http_methods

from . import live, views
from .admin_discipline import enforce
from .admin_security import blocked
from .commerce import stream_media
from .identity import normalize_email
from .live_stage import pk_json
from .models import (AuthRateLimit, SessionToken, Profile, Wallet, Reel, ReelPreference,
                     Service, PaidPost, UploadedMedia, AdminFeature)
from .paid_content import _content_access
from .paging import visible_owners
from .public_presence import public_presence_bulk

User = get_user_model()
KEY = 'relaxia_web_session_v1'
HOSTS = {'relaxia.space', 'relaxia-mobile-production.up.railway.app'}
MAX_ROWS = 24


def pilot_public_id():
    """Mandatory single-account pilot; fail closed on missing/malformed config."""
    if os.environ.get('RELAXIA_WEB_PILOT_ONLY') != '1':
        return ''
    raw = os.environ.get('RELAXIA_WEB_PILOT_PUBLIC_ID', '')
    return raw if re.fullmatch(r'[1-9][0-9]{4}', raw, flags=re.ASCII) else ''


def enabled(request):
    return (os.environ.get('RELAXIA_WEB_ENABLED') == '1' and
            os.environ.get('RELAXIA_WEB_VERIFIED') == '1' and bool(pilot_public_id()) and
            request.is_secure() and request.get_host() in HOSTS)


def signup_enabled():
    # Public account creation requires a separately reviewed rollout. Pilot
    # permits only one existing authenticated user, even if signup flags are set.
    return False


def download_url():
    if os.environ.get('RELAXIA_WEB_APK_VERIFIED') != '1': return ''
    raw = os.environ.get('RELAXIA_WEB_APK_URL', '')
    try: parsed = urlsplit(raw)
    except ValueError: return ''
    if parsed.scheme != 'https' or parsed.query or parsed.fragment or parsed.username or parsed.password or parsed.netloc not in (HOSTS | {'github.com'}): return ''
    if parsed.netloc == 'github.com':
        if not re.fullmatch(r'/khtab919/sync/releases/download/[^/]+/[^/]+[.]apk', parsed.path, flags=re.I): return ''
    elif not re.fullmatch(r'/downloads/[A-Za-z0-9_.-]+[.]apk', parsed.path, flags=re.I): return ''
    if not re.fullmatch('[a-fA-F0-9]{64}', os.environ.get('RELAXIA_WEB_APK_SHA256', '')): return ''
    return raw


def limit(key, cap):
    digest = hashlib.sha256(('relaxia-web:' + key).encode()).hexdigest()
    now = timezone.now()
    with transaction.atomic():
        AuthRateLimit.objects.get_or_create(key=digest, defaults={'window_start': now})
        row = AuthRateLimit.objects.select_for_update().get(key=digest)
        if now-row.window_start >= timedelta(minutes=15):
            row.window_start, row.attempts = now, 0
        row.attempts += 1
        row.save(update_fields=['window_start','attempts'])
        exceeded = row.attempts > cap
    if exceeded: raise views.ApiError('too_many_attempts',429)


def permitted(user):
    enforce(user)
    # Browser customer portal does not create admin sessions or elevated media grants.
    allowed_id = pilot_public_id()
    if (not allowed_id or user.is_staff or user.is_superuser or blocked(user, 'ban') or
            not Profile.objects.filter(user=user,public_id=allowed_id).exists()):
        raise views.ApiError('account_restricted',403)
    live.eligible(user)  # same adult policy and live viewer eligibility


def end_session(request):
    saved = request.session.pop(KEY, None)
    if isinstance(saved, dict) and type(saved.get('marker')) is int:
        SessionToken.objects.filter(pk=saved['marker'], digest=saved.get('digest_marker','')).delete()
    # Dedicated portal state; don't set Django's admin authentication keys.
    request.session.cycle_key()
    rotate_token(request)


def start_session(request,user):
    permitted(user)
    end_session(request)
    expires = timezone.now() + timedelta(minutes=30)
    # Revocable server-side marker only: random digest is not derived from any
    # bearer and no raw token is created. Existing reset/revoke-all destroys it.
    marker = SessionToken.objects.create(user=user,digest='web:'+secrets.token_hex(30),expires_at=expires)
    request.session[KEY] = {'marker':marker.pk, 'digest_marker':marker.digest,
                            'auth':user.get_session_auth_hash()}
    request.session.set_expiry(30*60)


def actor(request):
    saved = request.session.get(KEY)
    if not isinstance(saved,dict): return None
    try:
        marker = SessionToken.objects.select_related('user').get(
            pk=saved['marker'],digest=saved['digest_marker'],expires_at__gt=timezone.now(),user__is_active=True)
        user=marker.user
        if not secrets.compare_digest(str(saved['auth']), user.get_session_auth_hash()): raise ValueError()
        permitted(user)
        return user
    except (SessionToken.DoesNotExist,KeyError,TypeError,ValueError,views.ApiError):
        end_session(request)
        return None


def authenticate_form(request, signup=False):
    limit(('signup' if signup else 'login')+':ip:'+str(request.META.get('REMOTE_ADDR','unknown')), 30)
    email=normalize_email(request.POST.get('email'))
    limit(('signup' if signup else 'login')+':email:'+email, 8)
    p={'email':email,'password':request.POST.get('password','')}
    # Reject admin login before calling the shared helper (which may repair
    # a super-admin profile); no staff account data changed by this portal.
    if signup:
        if not signup_enabled(): raise views.ApiError('registration_paused',503)
        p.update(display_name=request.POST.get('display_name',''),gender=request.POST.get('gender',''),
                 adult_confirmed=request.POST.get('adult_confirmed')=='on',
                 accept_non_explicit_policy=request.POST.get('accept_non_explicit_policy')=='on')
        if p['password'] != request.POST.get('confirm_password'): raise views.ApiError('password_mismatch')
        with transaction.atomic():
            user=views.create_registered_user(p)
            start_session(request,user)
    else:
        from .identity import email_matches
        if email_matches(email).filter(Q(is_staff=True)|Q(is_superuser=True)).exists():
            User().set_password(p['password'][:128]);raise views.ApiError('invalid_credentials',401)
        user=views.authenticate_account(p)
        start_session(request,user)


def owner_allowed(user,owner):
    if not owner.is_active or blocked(owner,'ban') or owner.pk in visible_owners(user):return False
    return True


def feed_query(user):
    return Service.objects.filter(approved=True,active=True,owner_only=False,owner__is_active=True).exclude(category='كورس').exclude(owner_id__in=visible_owners(user))


def reel_query(user):
    return Reel.objects.filter(approved=True,active=True,owner_only=False,owner__is_active=True).exclude(owner_id__in=visible_owners(user)).exclude(pk__in=ReelPreference.objects.filter(user=user,hidden=True).values('reel_id'))


def post_query(user):
    return PaidPost.objects.filter(active=True,owner_only=False,owner__is_active=True).exclude(owner_id__in=visible_owners(user))


def content_visible(user, row):
    return owner_allowed(user,row.owner) and not row.owner_only and row.active and (not hasattr(row,'approved') or row.approved)


def route(kind,row,variant):
    return reverse('relaxia-web-media',args=(kind,row.pk,variant))


def browse(user, tab, before):
    # Read-only queries, shared visibility/identity/access helpers. No financial,
    # broadcast synchronization, presence mutation, provider call or view counters.
    if tab=='feed':
        qs=feed_query(user)
    elif tab=='reels':
        qs=reel_query(user)
    elif tab=='photos':
        qs=post_query(user)
    else:
        return [], None
    if before: qs=qs.filter(pk__lt=before)
    qs=qs.select_related('preview') if tab in ('reels','photos') else qs
    rows=list(qs.select_related('owner','owner__profile').order_by('-pk')[:MAX_ROWS+1])
    next_cursor=rows[MAX_ROWS-1].pk if len(rows)>MAX_ROWS else None
    rows=rows[:MAX_ROWS]
    face=public_presence_bulk(row.owner for row in rows)
    cards=[]
    for row in rows:
        if not content_visible(user,row):continue
        identity=face[row.owner_id]
        card={'id':row.pk,'name':identity['name'],'level':identity['level'],'verified':identity['identity_verified'],
              'price':row.price_cents}
        if tab=='feed':
            card.update(title=row.title,description=row.description,category=row.category,
                        image=route('service',row,'image') if row.image_id else '')
        else:
            allowed=_content_access(user,row.owner,row)
            card.update(title=row.caption,comments=row.comments_allowed,locked=not allowed,
                        image=route('reel' if tab=='reels' else 'photo',row,'preview') if row.preview_id and (allowed or row.preview.purpose=='paid_preview') else '')
            if allowed and row.media_id:
                if tab=='reels':card['video']=route('reel',row,'original')
                else:card['image']=route('photo',row,'original')
        cards.append(card)
    if tab == 'photos' and cards and os.environ.get('RELAXIA_WEB_FULL_ENABLED') == '1':
        from reactions.models import PhotoLike
        liked = set(PhotoLike.objects.filter(user=user, post_id__in=[c['id'] for c in cards])
                    .values_list('post_id', flat=True))
        for card in cards:
            card['liked'] = card['id'] in liked
    return cards,next_cursor


def listed_live(user):
    # Current verified server snapshot only; do not call synchronize(), which
    # can settle charges or mutate live state. Private/paid/invited rooms omitted.
    if not live.enabled() or AdminFeature.objects.filter(key='live',enabled=False).exists(): return [], False
    rows=list(live.LiveBroadcast.objects.filter(
        status='active',owner__is_active=True,private=False,invite_only=False,price_cents=0,password_hash='',
        started_at__isnull=False,host_missing_at__isnull=True,last_checked_at__gt=timezone.now()-timedelta(seconds=30)
    ).exclude(owner_id__in=visible_owners(user)).select_related('owner','owner__profile').order_by('-viewers','-created_at')[:50])
    faces=public_presence_bulk(row.owner for row in rows)
    result=[]
    for row in rows:
        try:live.authorized(row,user)
        except views.ApiError:continue
        if not owner_allowed(user,row.owner):continue
        pk=pk_json(row)
        result.append({'id':str(row.pk),'title':row.title,'name':faces[row.owner_id]['name'],'mode':row.mode,
                      'viewers':row.viewers,'pk':{'scores':pk['scores'],'ends_at':pk['ends_at']} if pk and pk['active'] else None})
    return result,True


def headers(response):
    response['Content-Security-Policy']="default-src 'none'; style-src 'self'; script-src 'self'; connect-src 'self'; img-src 'self'; media-src 'self'; form-action 'self'; base-uri 'none'; frame-ancestors 'none'"
    response['Referrer-Policy']='no-referrer'
    response['X-Robots-Tag']='noindex, nofollow'
    return response


@never_cache
@csrf_protect
@require_http_methods(['GET','POST'])
def portal(request):
    if not enabled(request):raise Http404()
    user=actor(request); error=''; status=200
    view=request.GET.get('view','')
    if view not in ('login','signup','feed','reels','photos','live','profile','publish','messages','notifications','store','calls',''):view=''
    if request.method=='POST':
        action=request.POST.get('action')
        if action=='logout':
            end_session(request)
            return redirect('relaxia-web')
        if user or action not in ('login','signup'):return HttpResponse(status=400)
        try:
            authenticate_form(request,signup=action=='signup')
            return redirect('relaxia-web')
        except (views.ApiError,IntegrityError,ValueError,TypeError) as exc:
            view=action
            code=getattr(exc,'message','')
            error={'too_many_attempts':'محاولات كثيرة، حاول بعد قليل.','registration_paused':'إنشاء الحساب غير متاح حالياً.',
                'adult_policy_required':'يلزم تأكيد السن وسياسة المحتوى.','password_mismatch':'كلمتا المرور غير متطابقتين.',
                'invalid_password':'كلمة المرور لا تحقق الشروط.','password_too_common':'اختر كلمة مرور أقوى.'}.get(code,
                'تعذر تسجيل الدخول. تحقق من البيانات.' if action=='login' else 'تعذر إنشاء الحساب. تحقق من البيانات أو حاول تسجيل الدخول.')
            status=429 if code=='too_many_attempts' else 400
    context={'page':view,'error':error,'signup_enabled':signup_enabled(),'download':download_url(),'person':None}
    if user:
        tab=view if view in ('feed','reels','photos','live','profile','publish','messages','notifications','store','calls') else 'feed'
        profile=views.profile_json(user,user)
        wallet=Wallet.objects.filter(user=user).first()
        context.update(page=tab,person={'name':profile['display_name'],'level':profile['level'],'id':profile['public_id'],
                         'bio':profile['bio'],'verified':profile['identity_verified'],'followers':profile['followers_count'],
                         'balance':wallet.balance_cents-wallet.reserved_cents if wallet else None}, full_enabled=os.environ.get('RELAXIA_WEB_FULL_ENABLED')=='1')
        raw=request.GET.get('before','');before=int(raw) if raw.isascii() and raw.isdigit() and len(raw)<=18 and int(raw)>0 else None
        if tab in ('feed','reels','photos'): context['cards'],context['next_cursor']=browse(user,tab,before)
        if tab == 'feed' and not before:
            context['rooms'], context['live_available'] = listed_live(user)
            context['suggestions'] = browse(user, 'reels', None)[0][:12]
            context['community'] = browse(user, 'photos', None)[0][:6]
        if tab=='live': context['rooms'],context['live_available']=listed_live(user)
    return headers(render(request,'core/web_portal.html',context,status=status))


@never_cache
@require_http_methods(['GET','HEAD'])
def media(request,kind,item_id,variant):
    if not enabled(request):raise Http404()
    user=actor(request)
    if not user:raise Http404()
    options={'reel':reel_query,'photo':post_query,'service':feed_query}
    if kind not in options:raise Http404()
    row=options[kind](user).filter(pk=item_id).select_related('owner').first()
    if not row or not content_visible(user,row):raise Http404()
    if kind=='service' and variant=='image': asset=row.image
    elif kind in ('reel','photo') and variant=='preview': asset=row.preview
    elif kind in ('reel','photo') and variant=='original' and _content_access(user,row.owner,row):asset=row.media
    else:raise Http404()
    if not asset or asset.owner_id!=row.owner_id:raise Http404()
    if variant=='preview' and (asset.pk==row.media_id or asset.purpose not in ('paid_preview','offer')):raise Http404()
    if variant=='preview' and asset.purpose!='paid_preview' and not _content_access(user,row.owner,row):raise Http404()
    if kind=='service' and asset.purpose!='offer':raise Http404()
    if asset.mime not in ('image/jpeg','image/png','image/webp','video/mp4'):raise Http404()
    if variant!='original' and not asset.mime.startswith('image/'):raise Http404()
    return stream_media(request,asset)
