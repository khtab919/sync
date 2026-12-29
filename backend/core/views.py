from .public_name import public_name, public_label
import hashlib
import json
import secrets
import uuid
from datetime import date, timedelta
from functools import wraps
from django.contrib.auth import authenticate, get_user_model
from django.contrib.auth.password_validation import validate_password
from django.core.exceptions import ValidationError,ObjectDoesNotExist
from django.db import IntegrityError, connection, transaction
from django.db.models import Q, Count, F
from django.http import JsonResponse
from django.utils import timezone
from django.views.decorators.csrf import csrf_exempt
from .paging import visible_owners, page_rows
from .models import Profile, Service, Booking, Wallet, Withdrawal, Message, Reel, ReelLike, Report, SessionToken, AuthRateLimit, ServiceReaction, Follow, SupportTicket

User = get_user_model()

class ApiError(Exception):
    def __init__(self, message, status=400):
        self.message, self.status = message, status

def endpoint(methods, authenticated=True):
    def decorate(fn):
        @csrf_exempt
        @wraps(fn)
        def wrapped(request, *args, **kwargs):
            if request.method not in methods:
                response = JsonResponse({'error': 'method_not_allowed'}, status=405)
                response['Allow'] = ', '.join(methods)
                return response
            try:
                from .app_release import gate
                update = gate(request)
                if update is not None: return update
                if authenticated:
                    # Only a private, server-created adapter can attach a web
                    # session marker; never accept this from headers or body.
                    marker = getattr(request, '_relaxia_web_marker', None)
                    if marker is not None and getattr(request, '_relaxia_web_internal', False) is True:
                        token = SessionToken.objects.select_related('user').filter(pk=marker, digest__startswith='web:',expires_at__gt=timezone.now(),user__is_active=True,user__is_staff=False,user__is_superuser=False).first()
                    else:
                        header = request.headers.get('Authorization', '')
                        if not header.startswith('Bearer ') or len(header) > 256:
                            raise ApiError('authentication_required', 401)
                        digest = hashlib.sha256(header[7:].encode()).hexdigest()
                        token = SessionToken.objects.select_related('user').filter(digest=digest, expires_at__gt=timezone.now(), user__is_active=True).first()
                    if not token:
                        raise ApiError('invalid_session', 401)
                    request.actor = token.user
                    request.api_token = token
                    from .admin_discipline import enforce
                    enforce(request.actor)
                if not authenticated and request.method == 'POST':
                    limited = False
                    ip = request.headers.get('X-Real-IP', request.META.get('REMOTE_ADDR', 'unknown'))
                    key = hashlib.sha256((ip + request.path).encode()).hexdigest()
                    now = timezone.now()
                    with transaction.atomic():
                        AuthRateLimit.objects.get_or_create(key=key, defaults={'window_start': now})
                        limiter = AuthRateLimit.objects.select_for_update().get(key=key)
                        if now - limiter.window_start >= timedelta(minutes=15):
                            limiter.window_start, limiter.attempts = now, 0
                        limiter.attempts += 1
                        limiter.save()
                        limited = limiter.attempts > 20
                    if limited:
                        raise ApiError('too_many_attempts', 429)
                request.payload = {}
                if request.method in ('POST', 'PATCH'):
                    if request.content_type != 'application/json':
                        raise ApiError('json_required', 415)
                    request.payload = json.loads(request.body)
                    if not isinstance(request.payload, dict):
                        raise ApiError('json_object_required')
                if authenticated:
                    from .request_limits import enforce
                    enforce(request)
                    from . import admin_security as security
                    if request.path.startswith('/api/admin/') and not request.path.startswith('/api/admin/control/') and request.path!='/api/admin/auth':
                        security.require(request,security.route_scope(request),request.method!='GET')
                        if request.method!='GET':
                            target=security.financial_target(request)
                            if security.approval_required(request,target):
                                pending=security.prepare_approval(request,target)
                                if pending:return pending
                                with transaction.atomic():
                                    security.financial_approval(request,target)
                                    return fn(request,*args,**kwargs)
                    if request.path!='/api/my-cases':security.check_operation(request)
                return fn(request, *args, **kwargs)
            except ApiError as exc:
                return JsonResponse({'error': exc.message}, status=exc.status)
            except (ValueError, TypeError, KeyError, ValidationError):
                return JsonResponse({'error': 'invalid_input'}, status=400)
            except ObjectDoesNotExist:
                return JsonResponse({'error':'resource_unavailable'},status=404)
            except IntegrityError:
                return JsonResponse({'error': 'conflict'}, status=409)
        return wrapped
    return decorate

def text(data, key, minimum=1, maximum=300):
    value = data.get(key)
    if not isinstance(value, str) or not minimum <= len(value.strip()) <= maximum:
        raise ApiError('invalid_' + key)
    return value.strip()

def amount(data, key):
    value = data.get(key)
    if type(value) is not int or not 1 <= value <= 1000000:
        raise ApiError('invalid_' + key)
    return value

def password_value(data, minimum=1):
    value = data.get('password')
    if not isinstance(value, str) or not value.strip() or not minimum <= len(value) <= 128:
        raise ApiError('invalid_password')
    return value

def issue_token(user):
    raw = secrets.token_urlsafe(48)
    SessionToken.objects.create(user=user, digest=hashlib.sha256(raw.encode()).hexdigest(), expires_at=timezone.now() + (timedelta(hours=1) if user.is_staff else timedelta(days=7)))
    return raw

@endpoint(['GET'], authenticated=False)
def health(request):
    with connection.cursor() as cursor:
        cursor.execute('SELECT 1')
    return JsonResponse({'status': 'ok', 'registration_version': 6, 'avatar_upload_version':1, 'identity_required': False, 'brand': 'Relaxia', 'mobile_admin_version': 2, 'commerce_version': 1, 'calls_version': 2, 'messaging_version': 3, 'message_requests_version':1, 'paid_chat_version':1, 'shop_version': 2, 'live_version':2, 'booking_payment_version':1, 'pagination_version':1, 'upload_version':3, 'push_version':1, 'account_version':1, 'build':'11.6', 'revision':__import__('os').environ.get('RELEASE_COMMIT','development')})

def create_registered_user(p):
    """Shared mobile/web account validation. Caller must issue its own scoped session."""
    from .identity import normalize_email,email_matches,lock_registry
    gender=p.get('gender')
    if gender not in ('male','female'):raise ApiError('invalid_gender')
    modern='display_name' in p
    display_name=text(p,'display_name' if modern else 'username',2,100 if modern else 50)
    from .ai_moderation import require_allowed
    # Registration has no authenticated actor yet; moderate public names after
    # syntax validation through a harmless synthetic audit identifier.
    from types import SimpleNamespace
    require_allowed(actor=SimpleNamespace(pk=0),surface="registration",texts=[display_name])
    if modern:
        username='member_'+secrets.token_hex(8)
    else:
        username=' '.join(display_name.split()).removeprefix('@')
        import unicodedata
        if len(username)<2 or not all(unicodedata.category(c)[0] in 'LMN' or c in '._- ' for c in username):raise ApiError('invalid_username')
        if username.lower()=='super_admin':raise ApiError('username_unavailable',409)
    email=normalize_email(p.get('email'))
    password = password_value(p, 8)
    if p.get('accept_non_explicit_policy') is not True:
        raise ApiError('adult_policy_required')
    born = None
    if 'date_of_birth' in p:
        # Compatibility with existing clients; supplied dates remain validated.
        born = date.fromisoformat(text(p, 'date_of_birth', 10, 10))
        today = timezone.localdate()
        age = today.year - born.year - ((today.month, today.day) < (born.month, born.day))
        if born > today or not 18 <= age <= 120:
            raise ApiError('adult_policy_required')
    elif p.get('adult_confirmed') is not True:
        raise ApiError('adult_policy_required')
    user = User(username=username, email=email)
    from django.contrib.auth.password_validation import MinimumLengthValidator, CommonPasswordValidator
    try:
        validate_password(password, user=user, password_validators=[MinimumLengthValidator(8), CommonPasswordValidator()])
    except ValidationError as error:
        codes = {item.code for item in error.error_list}
        raise ApiError('password_too_common' if 'password_too_common' in codes else 'invalid_password')
    with transaction.atomic():
        lock_registry()
        if email_matches(email).exists():raise ApiError('email_unavailable',409)
        # Case-insensitive handles must be unique even during concurrent requests.
        if User.objects.filter(username__iexact=username).exists():
            raise ApiError('username_unavailable', 409)
        user.username = username.lower()
        user.set_password(password)
        user.save()
        Profile.objects.create(user=user, date_of_birth=born,display_name=display_name,gender=gender)
        Wallet.objects.create(user=user)
    return user

@endpoint(['POST'], authenticated=False)
def register(request):
    with transaction.atomic():
        user = create_registered_user(request.payload)
        token = issue_token(user)
    return JsonResponse({'token':token,'user_id':user.pk,'public_id':user.profile.public_id},status=201)

def authenticate_account(p):
    """Shared email/password, uniqueness and account discipline validation."""
    from .identity import normalize_email,email_matches,lock_registry
    email=normalize_email(p.get('email'));password=password_value(p)
    matches=list(email_matches(email)[:2])
    if len(matches)!=1:
        User().set_password(password)
        raise ApiError('invalid_credentials',401)
    user=authenticate(username=matches[0].username,password=password)
    if user is None:
        raise ApiError('invalid_credentials', 401)
    from .admin_discipline import enforce
    enforce(user)
    if user.is_staff and user.is_superuser:
        with transaction.atomic():
            lock_registry()
            Profile.objects.get_or_create(user=user)
            Wallet.objects.get_or_create(user=user)
    elif not Profile.objects.filter(user=user).exists():
        raise ApiError('invalid_credentials', 401)
    return user

@endpoint(['POST'], authenticated=False)
def login(request):
    user = authenticate_account(request.payload)
    return JsonResponse({'token': issue_token(user), 'user_id': user.pk})

@endpoint(['POST'])
def logout(request):
    from .models import PushDevice
    token=request.payload.get("push_token")
    if isinstance(token,str):PushDevice.objects.filter(user=request.actor,token=token).update(enabled=False)
    request.api_token.delete()
    return JsonResponse({'ok': True})

def profile_json(user, viewer):
    profile = Profile.objects.get(user=user)
    from .public_presence import public_presence
    from .follow_requests import pending
    identity = public_presence(user)
    return {
        'account_restricted':__import__('core.admin_security',fromlist=['blocked']).blocked(user,'ban') if user==viewer else False,
        'id': user.pk,'public_id':profile.public_id,'username': user.username if user==viewer else '',
        'display_name': identity['name'],
        'gender': profile.gender, 'publishing_allowed':profile.publishing_allowed, 'bio': profile.bio, 'email': user.email if user == viewer else '', 'creator': profile.creator,
        'identity_verified': profile.identity_verified,
        'selected_frame': identity['selected_frame'],
        'level': identity['level'], 'earned_level': identity['earned_level'],
        'level_color': identity['level_color'], 'vip_tier': identity['vip_tier'],
        'xp_points': identity['xp_points'], 'level_start_xp': identity['level_start_xp'],
        'next_level_xp': identity['next_level_xp'],
        'owned_frames': identity['owned_frames'] if user==viewer else [],
        'avatar_url': profile.avatar_url, 'chat_price_cents': profile.chat_price_cents,
        'followers_count': Follow.objects.filter(creator=user, user__is_active=True).count(),
        'following_count': Follow.objects.filter(user=user, creator__is_active=True).count(),
        'service_count': Service.objects.filter(owner=user, approved=True, active=True).count(),
        'reel_count': Reel.objects.filter(owner=user, approved=True).count(),
        'following': Follow.objects.filter(user=viewer, creator=user).exists(),
        'follow_pending': pending(viewer, user),
        'is_staff': user.is_staff if user == viewer else False,
        'is_admin': bool(__import__('core.admin_security',fromlist=['scopes']).scopes(user)) if user==viewer else False,
        'admin_permissions':__import__('core.admin_security',fromlist=['scopes']).scopes(user) if user==viewer else [],
        'admin_scope':('full' if user.is_superuser else 'live') if user==viewer and user.is_staff else '',
    }

@endpoint(['GET'])
def public_identities(request):
    from .public_presence import public_presence_bulk
    raw = request.GET.get('ids', '').split(',')
    if not 1 <= len(raw) <= 100 or any(not value.isascii() or not value.isdigit()
                                       or len(value) > 10 for value in raw):
        raise ApiError('invalid_input')
    users = User.objects.filter(pk__in={int(value) for value in raw}, is_active=True,
                                profile__isnull=False).exclude(pk__in=visible_owners(request.actor))
    fields = ('user_id', 'name', 'avatar_url', 'selected_frame', 'level', 'vip_tier', 'identity_verified')
    identities = public_presence_bulk(users)
    return JsonResponse({'items': [{key: row[key] for key in fields} for row in identities.values()]})


@endpoint(['GET', 'PATCH'])
def me(request):
    profile = Profile.objects.get(user=request.actor)
    if request.method == 'PATCH':
        p = request.payload
        if set(p) - {'bio', 'display_name', 'selected_frame', 'chat_price_cents', 'avatar_url', 'email','username','gender','avatar_id','current_password'}:
            raise ApiError('unsupported_profile_field')
        if 'email' in p and str(p['email']).strip().lower()!=request.actor.email.strip().lower() and not request.actor.check_password(p.get('current_password','')):raise ApiError('reauthentication_required',403)
        if 'gender' in p and p['gender'] not in ('male','female'):raise ApiError('invalid_gender')
        if 'chat_price_cents' in p and (type(p['chat_price_cents']) is not int or not 0 <= p['chat_price_cents'] <= 500000 or not profile.publishing_allowed):
            raise ApiError('invalid_chat_price')
        if 'selected_frame' in p:
            from .profile_levels import can_equip_frame
            frame_id = p['selected_frame']
            if type(frame_id) is not int or not (0 <= frame_id <= 100 or frame_id in range(110, 201, 10)):
                raise ApiError('invalid_frame')
            if not can_equip_frame(request.actor, frame_id):
                raise ApiError('frame_locked',403)
        avatar_url = p.get('avatar_url', profile.avatar_url)
        if not isinstance(avatar_url, str) or len(avatar_url) > 500:
            raise ApiError('invalid_image_url')
        if 'avatar_id' in p:
            from .models import UploadedMedia
            media=UploadedMedia.objects.filter(pk=uuid.UUID(text(p,'avatar_id',36,36)),owner=request.actor,purpose='avatar').first()
            if not media:raise ApiError('invalid_avatar',403)
            avatar_url=request.build_absolute_uri(f'/api/media/{media.pk}')
        if avatar_url:
            from django.core.validators import URLValidator
            try:
                URLValidator(schemes=['https'])(avatar_url)
            except ValidationError:
                raise ApiError('invalid_image_url')
        email = request.actor.email
        if 'email' in p:
            from django.core.validators import validate_email
            email = text(p, 'email', 3, 150)
            try:
                validate_email(email)
            except ValidationError:
                raise ApiError('invalid_email')
        from .identity import normalize_email,normalize_handle,email_matches,lock_registry
        email=normalize_email(email) if 'email' in p else email
        handle=normalize_handle(p['username']) if 'username' in p and str(p['username']).strip().removeprefix('@')!=request.actor.username else request.actor.username
        if request.actor.username=='super_admin' and handle!=request.actor.username:raise ApiError('protected_username',403)
        if handle=='super_admin' and request.actor.username!='super_admin':raise ApiError('username_unavailable',409)
        # Validate the whole patch before persisting any changes.
        bio = text(p, 'bio', 0, 300) if 'bio' in p else profile.bio
        name = text(p, 'display_name', 1, 100) if 'display_name' in p else profile.display_name
        if handle!=request.actor.username and not name:name=request.actor.username
        from .ai_moderation import require_allowed
        require_allowed(actor=request.actor,surface="profile",
            texts=[name if 'display_name' in p else '',bio if 'bio' in p else ''],
            media=[media] if 'avatar_id' in p else [],
            external_media=bool('avatar_url' in p and avatar_url and avatar_url != profile.avatar_url and 'avatar_id' not in p))
        profile.gender = p.get("gender", profile.gender)
        profile.bio, profile.display_name = bio, name
        profile.avatar_url = avatar_url
        if 'selected_frame' in p:
            profile.selected_frame = p['selected_frame']
            profile.frame_choice_explicit = True
        profile.chat_price_cents = p.get('chat_price_cents', profile.chat_price_cents)
        with transaction.atomic():
            lock_registry()
            if 'email' in p and email!=request.actor.email.strip().lower() and email_matches(email).exclude(pk=request.actor.pk).exists():raise ApiError('email_unavailable',409)
            if 'username' in p and User.objects.filter(username__iexact=handle).exclude(pk=request.actor.pk).exists():raise ApiError('username_unavailable',409)
            if 'username' in p:
                request.actor.username=handle;request.actor.save(update_fields=['username'])
            profile.save()
            if 'email' in p:
                request.actor.email = email
                request.actor.save(update_fields=['email'])
    return JsonResponse(profile_json(request.actor, request.actor))

def service_json(service, viewer, identity=None):
    from .public_presence import public_presence
    if identity is None:
        identity = public_presence(service.owner)
    return {'owner_only':service.owner_only,'comments_allowed':service.comments_allowed,'duration_minutes':service.duration_minutes,'terms':service.terms,'id': service.pk, 'owner_id': service.owner_id,
            'owner_name': identity['name'], 'level':identity['level'], 'vip_tier':identity['vip_tier'], 'identity_verified':identity['identity_verified'],
            'owner_frame': identity['selected_frame'], 'owner_avatar_url': identity['avatar_url'], 'title': service.title,
            'description': service.description, 'price_cents': service.price_cents,
            'image_url': service.image_url, 'category': service.category,
            'liked': ServiceReaction.objects.filter(service=service, user=viewer, kind='like').exists(),
            'saved': ServiceReaction.objects.filter(service=service, user=viewer, kind='save').exists(),
            'like_count': ServiceReaction.objects.filter(service=service, kind='like', user__is_active=True).count()}

@endpoint(['GET', 'POST'])
def services(request):
    if request.method == 'GET':
        from .feed_ranking import rank_feed
        queryset = Service.objects.filter(approved=True, active=True, owner__is_active=True).exclude(category='كورس').exclude(owner_id__in=visible_owners(request.actor)).select_related('owner')
        if request.GET.get('owner'):queryset=queryset.filter(owner_id=int(request.GET['owner']))
        q = request.GET.get('q', '').strip()[:100]
        if q: queryset = queryset.filter(Q(title__icontains=q)|Q(description__icontains=q)|Q(owner__profile__display_name__icontains=q, owner__profile__display_name__iregex=r'^(?!@)(?!.*member_[0-9a-f]{16}).+$')|Q(owner__profile__public_id=q))
        if request.GET.get('following') == '1': queryset = queryset.filter(owner_id__in=Follow.objects.filter(user=request.actor).values('creator_id'))
        rows, next_cursor = page_rows(queryset, request)
        ids = [row.pk for row in rows]
        likes = dict(ServiceReaction.objects.filter(
            service_id__in=ids, kind='like', user__is_active=True
        ).values('service_id').annotate(n=Count('id')).values_list('service_id', 'n'))
        completed = dict(Booking.objects.filter(
            service_id__in=ids, status='completed'
        ).values('service_id').annotate(n=Count('id')).values_list('service_id', 'n'))
        followed = Follow.objects.filter(user=request.actor).values_list('creator_id', flat=True)
        ordered = rank_feed(rows, likes=likes, bookings=completed,
                            following=followed, viewer_id=request.actor.pk)
        from .public_presence import public_presence_bulk
        identities = public_presence_bulk(row.owner for row in ordered)
        return JsonResponse({'items': [service_json(row, request.actor, identities[row.owner_id]) for row in ordered], 'next_cursor':next_cursor})
    if not Profile.objects.filter(user=request.actor, publishing_allowed=True).exists():
        raise ApiError('creator_account_required', 403)
    p = request.payload
    image_url = p.get('image_url', '')
    if image_url:
        from django.core.validators import URLValidator
        URLValidator(schemes=['https'])(image_url)
        if len(image_url) > 500:
            raise ApiError('invalid_image_url')
    category = p.get('category', 'خدمة')
    if category not in ('خدمة', 'منتج', 'جلسة'):
        raise ApiError('invalid_category')
    from .models import UploadedMedia
    media = None
    if p.get('image_id'):
        media = UploadedMedia.objects.filter(pk=uuid.UUID(text(p, 'image_id', 36, 36)), owner=request.actor, purpose='offer').first()
        if not media:
            raise ApiError('invalid_image')
        image_url = request.build_absolute_uri(f'/api/media/{media.pk}')
    duration=p.get('duration_minutes',30)
    if type(duration) is not int or not 1<=duration<=1440:raise ApiError('invalid_duration')
    terms=p.get('terms','')
    if not isinstance(terms,str) or len(terms)>600:raise ApiError('invalid_terms')
    from .ai_moderation import require_allowed
    require_allowed(actor=request.actor,surface="service",
        texts=[p.get('title'),p.get('description'),terms],media=[media],
        external_media=bool(image_url and media is None))
    from .publication import options,notify
    key=uuid.UUID(str(p['publish_key'])) if p.get('publish_key') else None
    with transaction.atomic():
        User.objects.select_for_update().get(pk=request.actor.pk)
        existing=Service.objects.filter(owner=request.actor,publish_key=key).first() if key else None
        if existing:return JsonResponse({'id':existing.pk,'status':'published','item':service_json(existing,request.actor)})
        service=Service.objects.create(duration_minutes=duration,terms=terms,image=media,owner=request.actor,
            title=text(p,'title',3,150),description=text(p,'description',10,600),price_cents=amount(p,'price_cents'),
            image_url=image_url,category=category,approved=not p.get("owner_only",False),publish_key=key,**options(p))
        notify(request.actor,'service',service)
    return JsonResponse({'id':service.pk,'status':'published','item':service_json(service,request.actor)},status=201)

@endpoint(['POST'])
def reaction(request, service_id):
    service = Service.objects.filter(pk=service_id, active=True, approved=True, owner__is_active=True).exclude(category='كورس').first()
    if service is None:
        raise ApiError('service_unavailable', 404)
    kind = request.payload.get('kind')
    enabled = request.payload.get('enabled')
    if kind not in ('like', 'save') or type(enabled) is not bool:
        raise ApiError('invalid_reaction')
    if enabled:
        ServiceReaction.objects.get_or_create(user=request.actor, service=service, kind=kind)
    else:
        ServiceReaction.objects.filter(user=request.actor, service=service, kind=kind).delete()
    return JsonResponse(service_json(service, request.actor))

@endpoint(['GET'])
def saved(request):
    ids = ServiceReaction.objects.filter(user=request.actor, kind='save').values_list('service_id', flat=True)
    rows = Service.objects.filter(pk__in=ids, active=True, approved=True, owner__is_active=True).exclude(owner_id__in=visible_owners(request.actor)).exclude(category='كورس').select_related('owner').order_by('-id')[:100]
    return JsonResponse({'items': [service_json(row, request.actor) for row in rows]})

@endpoint(['GET'])
def creators(request):
    from .models import UserBlock,AccountSanction
    blocked_ids=list(UserBlock.objects.filter(user=request.actor).values_list('blocked_id',flat=True))+list(UserBlock.objects.filter(blocked=request.actor).values_list('user_id',flat=True))
    bans=AccountSanction.objects.filter(kind='ban',revoked_at__isnull=True).filter(Q(expires_at__isnull=True)|Q(expires_at__gt=timezone.now())).values('user_id')
    users=User.objects.filter(is_active=True,profile__isnull=False).exclude(pk__in=blocked_ids).exclude(pk__in=bans)
    q=request.GET.get('q','').strip().removeprefix('@')[:100]
    if q:users=users.filter(Q(profile__display_name__icontains=q, profile__display_name__iregex=r'^(?!@)(?!.*member_[0-9a-f]{16}).+$')|Q(profile__public_id=q))
    users=users.order_by('id')[:100]
    return JsonResponse({'items': [profile_json(user, request.actor) for user in users]})

@endpoint(['GET'])
def creator_detail(request, creator_id):
    from .models import UserBlock
    from .admin_security import blocked
    creator = User.objects.select_related('profile').filter(
        pk=creator_id, is_active=True, profile__isnull=False
    ).first()
    if (creator is None or blocked(creator, 'ban') or
        UserBlock.objects.filter(
            Q(user=request.actor, blocked=creator) |
            Q(user=creator, blocked=request.actor)
        ).exists()):
        raise ApiError('creator_unavailable', 404)
    return JsonResponse(profile_json(creator, request.actor))


@transaction.atomic
def record_follow(actor, creator):
    from .follow_requests import request_or_follow
    request_or_follow(actor, creator)

@endpoint(['POST'])
def follow(request, creator_id):
    creator = User.objects.filter(pk=creator_id, is_active=True).first()
    from .admin_security import blocked
    from .models import UserBlock
    if creator is None or creator == request.actor or blocked(creator,'ban') or UserBlock.objects.filter(Q(user=request.actor,blocked=creator)|Q(user=creator,blocked=request.actor)).exists():
        raise ApiError('creator_unavailable', 404)
    enabled = request.payload.get('enabled')
    if type(enabled) is not bool:
        raise ApiError('invalid_follow')
    if enabled:
        record_follow(request.actor, creator)
    else:
        from .follow_requests import cancel
        cancel(request.actor, creator)
    return JsonResponse(profile_json(creator, request.actor))

@endpoint(['GET'])
def conversations(request):
    from .models import BenefitGrant
    from django.db.models import OuterRef, Subquery, Case, When, IntegerField
    latest = Message.objects.filter(Q(sender=OuterRef('pk'),recipient=request.actor)|Q(sender=request.actor,recipient=OuterRef('pk'))).order_by('-id')
    peers = User.objects.filter(Q(pk__in=Message.objects.filter(sender=request.actor).values('recipient_id'))|Q(pk__in=Message.objects.filter(recipient=request.actor).values('sender_id')),is_active=True, profile__isnull=False).exclude(pk=request.actor.pk).exclude(pk__in=visible_owners(request.actor)).annotate(last_id=Subquery(latest.values('id')[:1])).filter(last_id__isnull=False).select_related('profile').order_by('-last_id')
    from . import message_requests as requests
    mode=request.GET.get("inbox","legacy")
    if mode not in ("legacy","main","requests","ignored"):
        raise ApiError("invalid_inbox")
    request_unread=requests.request_inbox_unread(request.actor.pk,peers.values("pk"))
    peers=requests.inbox_filter(request.actor.pk,peers,mode)
    before=request.GET.get('before')
    if before: peers=peers.filter(last_id__lt=int(before))
    peers=list(peers[:101]); more=len(peers)>100; peers=peers[:100]
    messages={m.pk:m for m in Message.objects.filter(pk__in=[u.last_id for u in peers]).select_related('attachment','call')}
    unread=dict(Message.objects.filter(recipient=request.actor,read_at__isnull=True,deleted_at__isnull=True,sender_id__in=[u.pk for u in peers]).values('sender_id').annotate(n=Count('id')).values_list('sender_id','n'))
    from .public_presence import public_presence_bulk
    identities = public_presence_bulk(peers)
    result=[]
    for peer in peers:
        m=messages[peer.last_id]; profile=peer.profile
        preview='حُذفت هذه الرسالة' if m.deleted_at else ('مكالمة' if m.call_id else ('رسالة صوتية' if m.attachment_id and m.attachment.mime.startswith('audio') else 'مرفق' if m.attachment_id else m.body))
        result.append({'id':peer.pk,'public_id':profile.public_id,'username':'','display_name':public_label(profile.display_name, profile.public_id),'level':identities[peer.pk]['level'],'vip_tier':identities[peer.pk]['vip_tier'],'selected_frame':identities[peer.pk]['selected_frame'],'avatar_url':profile.avatar_url,'last_message':preview,'unread_count':unread.get(peer.pk,0),'is_mine':m.sender_id==request.actor.pk,'delivered_at':m.delivered_at.isoformat() if m.delivered_at else None,'read_at':m.read_at.isoformat() if m.read_at else None,'created_at':m.created_at})
    return JsonResponse({'items':result,'next_cursor':str(peers[-1].last_id) if more else None,'requests_unread':request_unread})

@endpoint(['GET', 'POST'])
def support(request):
    if request.method == 'POST':
        row = SupportTicket.objects.create(user=request.actor, body=text(request.payload, 'body', 3, 2000))
        return JsonResponse({'id': row.pk}, status=201)
    return JsonResponse({'items': list(SupportTicket.objects.filter(user=request.actor).order_by('-id').values('id', 'body', 'reply', 'created_at')[:100])})

@endpoint(['GET', 'POST'])
def bookings(request):
    if request.method == 'GET':
        rows=Booking.objects.filter(Q(buyer=request.actor)|Q(service__owner=request.actor)).select_related('service__owner__profile','buyer__profile','operation').order_by('-created_at')[:100]
        return JsonResponse({'items':[{'id':r.pk,'service_id':r.service_id,'title':r.service.title,'owner_name':public_name(r.service.owner),'buyer_name':public_name(r.buyer),'owner_id':r.service.owner_id, 'owner':r.service.owner_id==request.actor.pk,'status':r.status,'price_cents':r.price_cents,'duration_minutes':r.duration_minutes,'terms':r.terms_snapshot,'payment_status':r.operation.status if r.operation_id else 'unpaid','created_at':r.created_at} for r in rows]})
    from . import finance
    from .platform_features import blocked
    service=Service.objects.select_related('owner').filter(pk=amount(request.payload,'service_id'),approved=True,active=True,owner__is_active=True).exclude(category__in=['تعليم','كورس']).first()
    if not service or service.owner_id==request.actor.pk or blocked(request.actor,service.owner):raise ApiError('service_unavailable',404)
    has_reel_source = "source_reel_id" in request.payload
    reel_id = request.payload.get("source_reel_id")
    if has_reel_source and (type(reel_id) is not int or reel_id <= 0):
        raise ApiError("service_unavailable", 404)
    # Reel-origin bookings must use the same explicit confirmed flow; never
    # create an unpaid pending transaction just from tapping a CTA.
    if has_reel_source and request.payload.get("confirmed") is not True:
        raise ApiError("booking_confirmation_required",400)
    paid=request.payload.get('confirmed') is True
    if paid and (type(request.payload.get('price_cents')) is not int or request.payload['price_cents']!=service.price_cents):raise ApiError('paid_price_changed',409)
    key=uuid.UUID(text(request.payload,'request_key',36,36)) if paid else None
    with transaction.atomic():
        list(User.objects.select_for_update().filter(pk__in=sorted([request.actor.pk,service.owner_id])).order_by('pk'))
        if has_reel_source:
            from .reel_booking_review import eligible_reel_service
            # Lock the service then exact reel. Changes to review digest,
            # visibility, terms/price, and link now cannot race reservation.
            locked_service = Service.objects.select_for_update().select_related("owner").filter(pk=service.pk, owner_id=service.owner_id).first()
            reel = Reel.objects.select_for_update().filter(pk=reel_id, booking_service_id=service.pk).first()
            if reel is None or locked_service is None:
                raise ApiError("service_unavailable",404)
            reel.booking_service = locked_service
            candidate = eligible_reel_service(reel, request.actor)
            if candidate is None or candidate.pk != service.pk:
                raise ApiError("service_unavailable",404)
            service = locked_service
            if type(request.payload.get("price_cents")) is not int or request.payload["price_cents"] != service.price_cents:
                raise ApiError("paid_price_changed",409)
        if key:
            previous=Booking.objects.filter(buyer=request.actor,request_key=key).first()
            if previous:
                if previous.service_id!=service.pk:raise ApiError('payment_request_conflict',409)
                return JsonResponse({'id':previous.pk,'status':previous.status,'price_cents':previous.price_cents})
        booking=Booking.objects.create(buyer=request.actor,service=service,price_cents=service.price_cents,request_key=key,terms_snapshot=service.terms or service.description,duration_minutes=service.duration_minutes)
        if paid:
            booking.operation=finance.hold(request.actor,service.owner,'booking',key,str(booking.pk),service.price_cents);booking.status='paid_reserved';booking.save(update_fields=['operation','status'])
    return JsonResponse({'id':booking.pk,'status':booking.status,'price_cents':booking.price_cents},status=201)

@endpoint(['GET', 'POST'])
def messages(request, peer_id):
    from .commerce import message_json
    from .models import UploadedMedia
    peer = User.objects.filter(pk=peer_id, is_active=True).first()
    if not peer or peer == request.actor:
        raise ApiError('recipient_unavailable', 404)
    if request.method == 'GET':
        rows, next_cursor = page_rows(Message.objects.filter(Q(sender=request.actor, recipient=peer) | Q(sender=peer, recipient=request.actor)).select_related('attachment', 'call', 'sender__profile', 'recipient__profile','reply_to'), request)
        peer_profile = Profile.objects.filter(user=peer).first()
        return JsonResponse({'peer': {'id':peer.pk,'public_id':peer_profile.public_id if peer_profile else '', 'username':'','display_name':public_name(peer),'avatar_url':peer_profile.avatar_url if peer_profile else '', 'creator':bool(peer_profile and peer_profile.creator), 'chat_price_cents':peer_profile.chat_price_cents if peer_profile else 0, 'online':bool(peer_profile and peer_profile.last_active_at and peer_profile.last_active_at > timezone.now()-timedelta(seconds=25)), 'last_active_at':peer_profile.last_active_at if peer_profile else None}, 'items': [message_json(request, row) for row in rows], 'next_cursor':next_cursor, 'request':__import__('core.message_requests',fromlist=['state_for']).state_for(request.actor.pk,peer.pk)})
    from .platform_features import blocked
    if blocked(request.actor,peer):raise ApiError('recipient_unavailable',403)
    submitted_body=request.payload.get('body','')
    if not isinstance(submitted_body,str) or len(submitted_body)>2000:raise ApiError('invalid_body')
    client_key = uuid.UUID(text(request.payload,'client_key',36,36)) if request.payload.get('client_key') else None
    with transaction.atomic():
        people={u.pk:u for u in User.objects.select_for_update().filter(pk__in=sorted([request.actor.pk,peer.pk])).order_by('pk')}
        peer=people.get(peer.pk)
        if not peer or not peer.is_active or not people[request.actor.pk].is_active:raise ApiError('recipient_unavailable',404)
        if client_key:
            previous = Message.objects.filter(sender=request.actor, client_key=client_key).first()
            if previous:
                if previous.recipient_id != peer.pk or previous.body != request.payload.get('body','').strip() or previous.reply_to_id != request.payload.get('reply_to') or previous.media_price_cents != request.payload.get('media_price_cents',0) or (str(previous.attachment_id) if previous.attachment_id else None) != request.payload.get('attachment_id'):
                    raise ApiError('message_request_conflict', 409)
                return JsonResponse(message_json(request, previous))
        profile=Profile.objects.select_for_update().filter(user=peer).first()
        if not profile:raise ApiError('recipient_unavailable',404)
        price=profile.chat_price_cents
        if price and request.api_token.digest.startswith('web:'):raise ApiError('web_financial_actions_disabled',403)
        if price and (not client_key or type(request.payload.get('price_consent')) is not int or request.payload['price_consent']!=price):
            raise ApiError('paid_price_changed',409)
        p = request.payload
        attachment = None
        if p.get('attachment_id'):
            attachment = UploadedMedia.objects.filter(pk=uuid.UUID(text(p, 'attachment_id', 36, 36)), owner=request.actor, purpose__in=['chat_image', 'chat_audio', 'chat_video']).first()
            if not attachment:
                raise ApiError('invalid_attachment')
        body = p.get('body', '')
        if not isinstance(body, str) or len(body) > 2000:
            raise ApiError('invalid_body')
        if p.get('start_call') is True:
            raise ApiError('update_app_for_internal_calls', 409)
        if not body.strip() and not attachment:
            raise ApiError('invalid_body')
        if attachment:
            existing = Message.objects.filter(attachment=attachment).first()
            if existing:
                if existing.sender_id == request.actor.pk and existing.recipient_id == peer.pk:
                    return JsonResponse(message_json(request, existing))
                raise ApiError('attachment_already_used', 409)
        reply=None
        if p.get('reply_to') is not None:
            reply=Message.objects.filter(pk=amount(p,'reply_to')).filter(Q(sender=request.actor,recipient=peer)|Q(sender=peer,recipient=request.actor)).first()
            if not reply:raise ApiError('invalid_reply')
        media_price=p.get('media_price_cents',0)
        if type(media_price) is not int or not 0<=media_price<=1000000:raise ApiError('invalid_media_price')
        if media_price and (not attachment or attachment.purpose not in ('chat_image','chat_video') or not Profile.objects.filter(user=request.actor,publishing_allowed=True).exists()):raise ApiError('creator_account_required',403)
        from .message_requests import before_send
        before_send(request.actor.pk,peer.pk)
        message=Message.objects.create(sender=request.actor,recipient=peer,body=body.strip(),attachment=attachment,client_key=client_key,media_price_cents=media_price,reply_to=reply)
        if price:
            from .commerce import charge_chat
            charge_chat(message,'message',request.actor,peer,price)
    return JsonResponse(message_json(request, message), status=201)

@endpoint(['GET'])
def message_request_count(request):
    from .message_requests import unread_count
    return unread_count(request)

@endpoint(['POST'])
def message_request_decision(request, peer_id):
    from .message_requests import decide
    return decide(request,peer_id)

@endpoint(['POST'])
def delivered(request, peer_id):
    ids = request.payload.get('ids')
    if not isinstance(ids,list) or len(ids)>100 or not all(type(value) is int and value>0 for value in ids):
        raise ApiError('invalid_message_ids')
    Message.objects.filter(pk__in=ids,sender_id=peer_id,recipient=request.actor,delivered_at__isnull=True).update(delivered_at=timezone.now())
    return JsonResponse({'ok':True})

@endpoint(['GET', 'POST'])
def reels(request):
    from .models import UploadedMedia
    from .reel_booking_review import feature_enabled, eligible_creator_service
    if request.method == 'GET' and request.GET.get('booking_choices') == '1':
        enabled = bool(feature_enabled() and Profile.objects.filter(user=request.actor,publishing_allowed=True).exists())
        choices = []
        if enabled:
            candidates=Service.objects.filter(owner=request.actor, approved=True, active=True,
                owner_only=False, category__in=('خدمة','جلسة')).exclude(reel_booking_review_digest='').select_related('owner').order_by('-pk')[:100]
            choices=[{'id':service.pk,'owner_id':service.owner_id,'title':service.title,'category':service.category,
                'price_cents':service.price_cents,'duration_minutes':service.duration_minutes}
                for service in candidates if eligible_creator_service(service,request.actor)]
        return JsonResponse({'booking_choices_version':1,'enabled':enabled,'items':choices})
    if request.method == 'POST':
        if 'booking_service_id' in request.payload and not feature_enabled():
            raise ApiError('reel_booking_service_unavailable',503)
        if not Profile.objects.filter(user=request.actor, publishing_allowed=True).exists():
            raise ApiError('creator_account_required', 403)
        media = UploadedMedia.objects.filter(pk=uuid.UUID(text(request.payload, 'media_id', 36, 36)), owner=request.actor, purpose='reel').first()
        if not media:
            raise ApiError('invalid_media')
        from .paid_content import _photo_preview
        price=request.payload.get('price_cents',0)
        if type(price) is not int or not 0<=price<=1000000:
            raise ApiError('invalid_price_cents')
        caption=request.payload.get('caption','')
        if not isinstance(caption,str) or len(caption)>500:raise ApiError('invalid_caption')
        from .ai_moderation import require_allowed
        from .publication import cover
        selected_cover=cover(request.payload,request.actor)
        require_allowed(actor=request.actor,surface="reel",texts=[caption],media=[media,selected_cover])
        booking_service_id=request.payload.get('booking_service_id')
        if 'booking_service_id' in request.payload and (
            type(booking_service_id) is not int or booking_service_id <= 0 or not feature_enabled()
            or price != 0 or request.payload.get('owner_only',False) is not False
        ):
            raise ApiError('reel_booking_service_unavailable',400)
        with transaction.atomic():
            type(media).objects.select_for_update().get(pk=media.pk)
            booking_service=None
            if booking_service_id is not None:
                # Publication is explicit creator choice and locks the exact reviewed service
                # before persisting. Never attach or modify an old reel by inference.
                booking_service=Service.objects.select_for_update().select_related('owner').filter(
                    pk=booking_service_id,owner=request.actor).first()
                if not eligible_creator_service(booking_service,request.actor):
                    raise ApiError('reel_booking_service_unavailable',404)

            existing=Reel.objects.filter(media=media).first()
            if existing:
                if existing.price_cents!=price or existing.caption!=caption or existing.booking_service_id!=booking_service_id:
                    raise ApiError('media_already_published',409)
                return JsonResponse({'id':existing.pk,'status':'published'})
            from .publication import options,notify,cover
            preview=(_photo_preview(selected_cover or media) if price>0 else selected_cover)
            reel=Reel.objects.create(
                owner=request.actor,media=media,booking_service=booking_service,
                video_url=request.build_absolute_uri(f'/api/media/{media.pk}'),
                approved=not request.payload.get("owner_only",False),caption=caption,price_cents=price,preview=preview,**options(request.payload)
            )
            notify(request.actor,'reel',reel)
        return JsonResponse({'id': reel.pk, 'status': 'published'}, status=201)
    from .feed_ranking import rank_feed
    from .models import ReelPreference
    queryset=Reel.objects.filter(approved=True,active=True,owner_only=False,owner__is_active=True).exclude(owner_id__in=visible_owners(request.actor)).select_related('owner','owner__profile','preview','booking_service__owner')
    queryset=queryset.exclude(pk__in=ReelPreference.objects.filter(user=request.actor,hidden=True).values('reel_id'))
    if request.GET.get('owner'):queryset=queryset.filter(owner_id=int(request.GET['owner']))
    if request.GET.get('saved')=='1':queryset=queryset.filter(pk__in=ReelPreference.objects.filter(user=request.actor,saved=True).values('reel_id'))
    if request.GET.get('reel_id'):queryset=(queryset | Reel.objects.filter(owner=request.actor,owner_only=True)).filter(pk=int(request.GET['reel_id']))
    q=request.GET.get('q','').strip().removeprefix('@')[:100]
    if q:queryset=queryset.filter(Q(caption__icontains=q)|Q(owner__profile__display_name__icontains=q, owner__profile__display_name__iregex=r'^(?!@)(?!.*member_[0-9a-f]{16}).+$')|Q(owner__profile__public_id=q))
    if request.GET.get('following')=='1':queryset=queryset.filter(owner_id__in=Follow.objects.filter(user=request.actor).values('creator_id'))
    reels,next_cursor=page_rows(queryset,request)
    reel_ids = [reel.pk for reel in reels]
    saved_ids=set(ReelPreference.objects.filter(user=request.actor,reel_id__in=reel_ids,saved=True).values_list('reel_id',flat=True))
    likes = dict(ReelLike.objects.filter(
        reel_id__in=reel_ids, user__is_active=True
    ).values('reel_id').annotate(n=Count('id')).values_list('reel_id', 'n'))
    liked_ids = set(ReelLike.objects.filter(
        user=request.actor, reel_id__in=reel_ids
    ).values_list('reel_id', flat=True))
    following_ids = set(Follow.objects.filter(
        user=request.actor, creator_id__in=[r.owner_id for r in reels]
    ).values_list('creator_id', flat=True))
    reels = rank_feed(reels, likes=likes, following=following_ids,
                      viewer_id=request.actor.pk)[:100]
    # Recorded unique signed-in viewers with >=3s client-reported watch time.
    # These are not ad impressions, money, or XP; exclude owner and blocked users.
    viewer_counts=dict(ReelPreference.objects.filter(reel_id__in=reel_ids,user__is_active=True,watch_seconds__gte=3)
        .exclude(user_id=F('reel__owner_id')).exclude(user_id__in=visible_owners(request.actor))
        .values('reel_id').annotate(n=Count('user_id',distinct=True)).values_list('reel_id','n'))
    # Count only the same actual visible comments returned by the existing comment endpoint.
    from .models import PublicationComment
    comment_counts=dict(PublicationComment.objects.filter(kind='reel',item_id__in=reel_ids,user__is_active=True)
        .exclude(user_id__in=visible_owners(request.actor)).values('item_id').annotate(n=Count('id')).values_list('item_id','n'))
    # Real reaction records only; no fabricated metrics.
    items = []
    from .public_presence import public_presence_bulk
    identities = public_presence_bulk(reel.owner for reel in reels)
    for reel in reels:
        identity = identities[reel.owner_id]
        items.append({
            'saved':reel.pk in saved_ids, 'share_url':request.build_absolute_uri('/s/reel/'+str(reel.pk)) if reel.approved and reel.active and not reel.owner_only and reel.price_cents==0 else '', 'caption':reel.caption, 'id': reel.pk, 'owner_id': reel.owner_id,
            **__import__('core.paid_content',fromlist=['reel_json']).reel_json(reel,request),
            'owner_name': identity['name'],
            'owner_username': '',
            'owner_public_id': identity['public_id'],
            'identity_verified': identity['identity_verified'],
            'following': reel.owner_id in following_ids,
            'avatar_url': identity['avatar_url'],
            'selected_frame': identity['selected_frame'], 'level':identity['level'], 'vip_tier':identity['vip_tier'],
            'created_at': reel.created_at.isoformat(),
            'liked': reel.pk in liked_ids,
            'like_count': likes.get(reel.pk, 0),
            'comment_count': comment_counts.get(reel.pk,0) if reel.comments_allowed else None,
            'view_count': viewer_counts.get(reel.pk,0),
            'view_count_kind':'signed_in_watch_3s'
        })
    return JsonResponse({'items': items, 'next_cursor':next_cursor})

@endpoint(['POST'])
def reel_like(request, reel_id):
    reel = Reel.objects.filter(
        pk=reel_id, approved=True, active=True, owner_only=False, owner__is_active=True
    ).first()
    if reel is None or reel.owner_id in visible_owners(request.actor):
        raise ApiError('reel_unavailable', 404)
    enabled = request.payload.get('enabled')
    if type(enabled) is not bool:
        raise ApiError('invalid_reaction')
    if reel.owner_id == request.actor.pk:
        raise ApiError('cannot_like_own_reel', 403)
    if enabled:
        ReelLike.objects.get_or_create(reel=reel, user=request.actor)
    else:
        ReelLike.objects.filter(reel=reel, user=request.actor).delete()
    count = ReelLike.objects.filter(reel=reel, user__is_active=True).count()
    return JsonResponse({'reel_id': reel.pk, 'liked': enabled,
                         'like_count': count})


@endpoint(['GET'])
def wallet(request):
    row = Wallet.objects.get(user=request.actor)
    from .promotions import balance
    from .wallet_v2 import withdrawal_request_eligible
    return JsonResponse({'withdrawal_eligible':withdrawal_request_eligible(request.actor),'promotional_points':balance(request.actor),'promotional_withdrawable':False,'withdrawable_coins':row.withdrawable(), 'currency': 'USD', 'balance_cents': row.balance_cents, 'reserved_cents': row.reserved_cents, 'available_cents': row.balance_cents - row.reserved_cents})

@endpoint(['GET', 'POST'])
def withdrawals(request):
    if request.method == 'GET':
        return JsonResponse({'items': list(Withdrawal.objects.filter(user=request.actor).order_by('-created_at').values('id', 'amount_cents', 'status', 'created_at', 'payout_reference','processed_at')[:100])})
    if not Profile.objects.filter(user=request.actor, publishing_allowed=True).exists():
        raise ApiError('creator_account_required', 403)
    p = request.payload
    key = uuid.UUID(text(p, 'request_key', 36, 36))
    cents = amount(p, 'amount_cents')
    destination = text(p, 'destination', 5, 300)
    with transaction.atomic():
        row = Wallet.objects.select_for_update().get(user=request.actor)
        existing = Withdrawal.objects.filter(user=request.actor, request_key=key).first()
        if existing:
            if existing.amount_cents != cents or existing.destination != destination:
                raise ApiError('idempotency_conflict', 409)
            return JsonResponse({'id': existing.pk, 'status': existing.status})
        if cents > row.balance_cents - row.reserved_cents:
            raise ApiError('insufficient_funds', 409)
        row.reserved_cents += cents
        row.save(update_fields=['reserved_cents'])
        withdrawal = Withdrawal.objects.create(user=request.actor, amount_cents=cents, destination=destination, request_key=key)
    return JsonResponse({'id': withdrawal.pk, 'status': 'pending'}, status=201)

@endpoint(['POST'])
def reports(request):
    p = request.payload
    kind = text(p, 'target_type', 1, 32)
    target_id = amount(p, 'target_id')
    model = {'service': Service, 'reel': Reel, 'user': User, 'message': Message}.get(kind)
    if model is None:
        raise ApiError('invalid_target')
    queryset = model.objects.filter(pk=target_id)
    if model is Message:
        queryset = queryset.filter(Q(sender=request.actor) | Q(recipient=request.actor))
    elif model is Reel:
        from .models import ReelPreference
        queryset = queryset.filter(active=True,approved=True,owner_only=False,owner__is_active=True)
        queryset = queryset.exclude(owner=request.actor).exclude(owner_id__in=visible_owners(request.actor))
        queryset = queryset.exclude(pk__in=ReelPreference.objects.filter(user=request.actor,hidden=True).values('reel_id'))
    if not queryset.exists():
        raise ApiError('target_unavailable', 404)
    report = Report.objects.create(reporter=request.actor, target_type=kind, target_id=target_id, reason=text(p, 'reason', 3, 500))
    return JsonResponse({'id': report.pk}, status=201)

@endpoint(['GET'])
def incoming_messages(request):
    from .commerce import message_json
    from .message_requests import incoming_peer_filter
    rows=Message.objects.filter(recipient=request.actor,delivered_at__isnull=True,sender__is_active=True).exclude(incoming_peer_filter(request.actor.pk,'sender_id',('pending','ignored','declined'))).select_related('sender__profile','recipient__profile','attachment','call','reply_to').order_by('id')[:100]
    return JsonResponse({'items':[message_json(request,row) for row in rows]})

@endpoint(['POST'])
def acknowledge_messages(request):
    ids=request.payload.get('ids')
    if not isinstance(ids,list) or len(ids)>100 or not all(type(value) is int and value>0 for value in ids):raise ApiError('invalid_message_ids')
    Message.objects.filter(pk__in=ids,recipient=request.actor,delivered_at__isnull=True).update(delivered_at=timezone.now())
    return JsonResponse({'ok':True})


@endpoint(['POST'])
def presence(request):
    Profile.objects.filter(user=request.actor).update(last_active_at=timezone.now())
    return JsonResponse({'ok':True})


@endpoint(['POST'])
def read_messages(request, peer_id):
    ids=request.payload.get('ids')
    if not isinstance(ids,list) or len(ids)>100 or not all(type(i) is int and i>0 for i in ids):
        raise ApiError('invalid_message_ids')
    now=timezone.now()
    with transaction.atomic():
        rows=Message.objects.filter(pk__in=ids,sender_id=peer_id,recipient=request.actor)
        rows.filter(delivered_at__isnull=True).update(delivered_at=now)
        rows.filter(read_at__isnull=True).update(read_at=now)
    return JsonResponse({'ok':True})


@endpoint(['GET'])
def search_accounts(request):
    from .models import UserBlock,AccountSanction
    q=request.GET.get('q','').strip().removeprefix('@')[:100]
    if len(q)<2:return JsonResponse({'items':[]})
    users=User.objects.filter(is_active=True,profile__isnull=False)
    if len(q)==5 and q.isascii() and q.isdigit():users=users.filter(profile__public_id=q)
    else:users=users.filter(profile__display_name__icontains=q).exclude(profile__display_name__iregex=r'(^@|member_[0-9a-f]{16})')
    blocked_ids=list(UserBlock.objects.filter(user=request.actor).values_list('blocked_id',flat=True))+list(UserBlock.objects.filter(blocked=request.actor).values_list('user_id',flat=True))
    bans=AccountSanction.objects.filter(kind='ban',revoked_at__isnull=True).filter(Q(expires_at__isnull=True)|Q(expires_at__gt=timezone.now())).values('user_id')
    users=users.exclude(pk__in=blocked_ids).exclude(pk__in=bans).select_related('profile').order_by('id')[:50]
    return JsonResponse({'items':[profile_json(u,request.actor) for u in users]})


@endpoint(['PATCH','DELETE'])
def reel_detail(request,reel_id):
    row=Reel.objects.filter(pk=reel_id,owner=request.actor).first()
    if row is None:raise ApiError('reel_unavailable',404)
    if request.method=='DELETE':
        row.active=False;row.owner_only=False;row.save(update_fields=['active','owner_only'])
        return JsonResponse({'deleted':True})
    if set(request.payload)-{'caption','price_cents'}:raise ApiError('unsupported_reel_field')
    if 'caption' in request.payload:
        row.caption=text(request.payload,'caption',0,500)
        from .ai_moderation import require_allowed
        require_allowed(actor=request.actor,surface="reel_edit",texts=[row.caption])
    if 'price_cents' in request.payload:
        value=request.payload['price_cents']
        if type(value) is not int or not 0<=value<=1000000:raise ApiError('invalid_price_cents')
        if value>0 and row.preview_id is None:
            from .paid_content import _photo_preview
            row.preview=_photo_preview(row.media)
        row.price_cents=value
    row.save(update_fields=['caption','price_cents','preview'])
    return JsonResponse({'id':row.pk,'status':'updated'})


@endpoint(['PATCH','DELETE'])
def service_detail(request,service_id):
    row=Service.objects.filter(pk=service_id,owner=request.actor).first()
    if row is None:raise ApiError('service_unavailable',404)
    if request.method=='DELETE':
        row.active=False;row.owner_only=False;row.save(update_fields=['active','owner_only'])
        return JsonResponse({'deleted':True})
    p=request.payload
    if set(p)-{'title','description','price_cents','duration_minutes','terms','category'}:
        raise ApiError('unsupported_service_field')
    if 'title' in p:row.title=text(p,'title',3,150)
    if 'description' in p:row.description=text(p,'description',10,600)
    if 'price_cents' in p:row.price_cents=amount(p,'price_cents')
    if 'duration_minutes' in p:
        if type(p['duration_minutes']) is not int or not 1<=p['duration_minutes']<=1440:
            raise ApiError('invalid_duration')
        row.duration_minutes=p['duration_minutes']
    if 'terms' in p:row.terms=text(p,'terms',0,600)
    if 'category' in p:
        if p['category'] not in ('خدمة','جلسة','منتج'):raise ApiError('invalid_category')
        row.category=p['category']
    from .ai_moderation import require_allowed
    if set(p)&{'title','description','terms'}:
        require_allowed(actor=request.actor,surface="service_edit",texts=[row.title,row.description,row.terms])
    row.save(update_fields=['title','description','price_cents','duration_minutes','terms','category'])
    return JsonResponse(service_json(row,request.actor))
