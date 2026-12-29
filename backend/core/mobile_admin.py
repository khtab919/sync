"""Native administrator API. Permissions are checked for every request."""
from django.contrib.admin.models import LogEntry, CHANGE
from django.db import transaction
from django.db.models import Q
from django.http import JsonResponse
from .views import endpoint, ApiError, User, text, amount
from .models import Profile, Wallet, SessionToken, Service, Reel, PaidPost, BalanceAdjustment


def require_admin(request):
    from .admin_security import require,route_scope
    require(request,route_scope(request),request.method!='GET')


def audit(actor, obj, message):
    from .admin_security import event
    event(actor,'administrative_action',getattr(obj,'pk',''),(getattr(actor,'_admin_reason','')+' · '+message).strip(' ·'),details={'change':message})
    LogEntry.objects.log_actions(user_id=actor.pk, queryset=[obj], action_flag=CHANGE, change_message=message)


def account_json(user):
    profile, _ = Profile.objects.get_or_create(user=user)
    wallet, _ = Wallet.objects.get_or_create(user=user)
    from .admin_security import blocked
    return {'id': user.pk,'public_id':profile.public_id, 'username': user.username, 'email': user.email, 'display_name': profile.display_name or user.username, 'gender':profile.gender,'publishing_allowed':profile.publishing_allowed,
            'bio': profile.bio, 'avatar_url': profile.avatar_url, 'selected_frame': profile.selected_frame,
            'created_at':user.date_joined,'identity_verified':profile.identity_verified,'active': user.is_active and not blocked(user,'ban'), 'creator': profile.creator, 'live_moderator':user.has_perm('core.moderate_livebroadcast'), 'broadcast_allowed':profile.broadcast_allowed, 'protected': user.is_superuser,
            'balance_cents': wallet.balance_cents, 'reserved_cents': wallet.reserved_cents}


@endpoint(['GET'])
def accounts(request):
    require_admin(request)
    query = request.GET.get('q', '').strip().removeprefix('@')[:100]
    try:
        offset = max(0, min(int(request.GET.get('offset', 0)), 1000000))
    except ValueError:
        raise ApiError('invalid_offset')
    users = User.objects.order_by('-id')
    if query:
        users = users.filter(Q(username__icontains=query) | Q(email__icontains=query) | Q(profile__display_name__icontains=query) | Q(profile__public_id=query))
    return JsonResponse({'items': [redacted(account_json(u),request) for u in users[offset:offset + 50]], 'total': users.count(), 'offset': offset})


@endpoint(['GET', 'POST'])
def account(request, user_id):
    require_admin(request)
    user = User.objects.filter(pk=user_id).first()
    if not user:
        raise ApiError('account_unavailable', 404)
    if request.method == 'POST':
        action = request.payload.get('action')
        if action not in ('ban', 'unban', 'creator_on', 'creator_off', 'publishing_on', 'publishing_off', 'broadcast_on','broadcast_off','moderator_on','moderator_off','verification_on','verification_off','credit'):
            raise ApiError('invalid_action')
        with transaction.atomic():
            locked = {u.pk: u for u in User.objects.select_for_update().filter(pk__in=sorted({user_id, request.actor.pk})).order_by("pk")}
            user = locked[user_id]
            if user.is_superuser and action!='credit':raise ApiError('protected_account',403)
            if action in ('ban', 'unban', 'creator_on', 'creator_off', 'publishing_on', 'publishing_off') and (user.is_superuser or user.pk == request.actor.pk):
                raise ApiError('protected_account', 403)
            if action in ('ban', 'unban'):
                user.is_active = action == 'unban'
                user.save(update_fields=['is_active'])
                if action == 'ban':
                    SessionToken.objects.filter(user=user).delete()
            elif action in ('moderator_on','moderator_off'):
                if not request.actor.is_superuser or user.is_superuser or user==request.actor:raise ApiError('protected_account',403)
                from django.contrib.auth.models import Permission
                permission=Permission.objects.get(content_type__app_label='core',codename='moderate_livebroadcast')
                if action=='moderator_on':user.is_staff=True;user.save(update_fields=['is_staff']);user.user_permissions.add(permission)
                else:user.user_permissions.remove(permission)
            elif action in ('verification_on','verification_off'):
                why=text(request.payload,'reason',3,300);profile,_=Profile.objects.get_or_create(user=user);profile.identity_verified=action=='verification_on';profile.save(update_fields=['identity_verified']);audit(request.actor,user,'Verification decision: '+why)
            elif action in ('broadcast_on','broadcast_off'):
                profile,_=Profile.objects.get_or_create(user=user);profile.broadcast_allowed=action=='broadcast_on';profile.save(update_fields=['broadcast_allowed'])
            elif action in ('creator_on', 'creator_off', 'publishing_on', 'publishing_off'):
                profile, _ = Profile.objects.get_or_create(user=user)
                profile.publishing_allowed = action in ('creator_on','publishing_on')
                if action.startswith('creator_'):profile.creator = action == 'creator_on'
                profile.save(update_fields=['creator','publishing_allowed'])
            else:
                cents = amount(request.payload, 'amount_cents')
                reason = text(request.payload, 'reason', 3, 300)
                # A retry must not credit the same request twice. The same admin/request
                # pair is serialized by the administrator row lock in every credit request.
                request_key = text(request.payload, 'request_key', 36, 36)
                import uuid
                try:
                    request_key = str(uuid.UUID(request_key))
                except ValueError:
                    raise ApiError('invalid_request_key')
                previous = BalanceAdjustment.objects.filter(administrator=request.actor, request_key=request_key).first()
                if previous:
                    if previous.user_id != user.pk or previous.amount_cents != cents or previous.reason != reason:
                        raise ApiError('credit_request_conflict', 409)
                else:
                    Wallet.objects.get_or_create(user=user)
                    wallet = Wallet.objects.select_for_update().get(user=user)
                    wallet.balance_cents += cents
                    wallet.save(update_fields=['balance_cents'])
                    BalanceAdjustment.objects.create(user=user, administrator=request.actor, amount_cents=cents, reason=reason, request_key=request_key)
                    audit(request.actor, user, f'Credit {cents} USD cents: {reason}')
            if action != 'credit':
                audit(request.actor, user, action)
    data = account_json(user)
    from .admin_security import scopes
    if 'finance.view' in scopes(request.actor):
        data['credit_history'] = [
            {'coins': a.amount_cents, 'reason': a.reason,
             'administrator': a.administrator.username, 'at': a.created_at.isoformat()}
            for a in BalanceAdjustment.objects.filter(user=user)
                .select_related('administrator').order_by('-created_at')[:10]
        ]
    data['services'] = list(Service.objects.filter(owner=user).values('id', 'title', 'approved', 'active')[:100])
    data['reels'] = list(Reel.objects.filter(owner=user).values('id', 'approved')[:100])
    return JsonResponse(redacted(data,request))


@endpoint(['GET', 'POST'])
def moderation(request):
    require_admin(request)
    if request.method == 'POST':
        kind = request.payload.get('kind')
        approved = request.payload.get('approved')
        if kind not in ('service', 'reel', 'photo') or type(approved) is not bool:
            raise ApiError('invalid_action')
        model = {'service': Service, 'reel': Reel, 'photo': PaidPost}[kind]
        with transaction.atomic():
            obj = model.objects.select_for_update().filter(pk=amount(request.payload, 'id')).first()
            if not obj:
                raise ApiError('content_unavailable', 404)
            if kind == 'photo':
                # Only remove confirmed, publicly visible photos. No access to private drafts,
                # no implicit republishing of a previously hidden or owner-deleted photo.
                if obj.owner_only or not obj.active or not obj.owner.is_active:
                    raise ApiError('content_unavailable', 404)
                action = request.payload.get('action')
                if approved or action not in (None, 'hide', 'remove'):
                    raise ApiError('invalid_action')
                obj.active = False
                obj.save(update_fields=['active'])
                audit(request.actor, obj, 'hidden public photo' if action != 'remove' else 'removed public photo from publication')
                return JsonResponse({'removed': True} if action == 'remove' else {'hidden': True})
            if request.payload.get("action") == "remove":
                obj.active = False
                obj.approved = False
                obj.owner_only = False
                obj.save(update_fields=["active", "approved", "owner_only"])
                audit(request.actor, obj, "removed from publication")
                return JsonResponse({"removed": True})
            if not obj.active:
                raise ApiError("content_unavailable", 404)
            obj.approved = approved
            obj.save(update_fields=['approved'])
            audit(request.actor, obj, 'approved' if approved else 'hidden')
    services = Service.objects.filter(active=True).exclude(category='كورس').select_related('owner').order_by('approved', '-id')[:100]
    reels = Reel.objects.filter(active=True).select_related('owner').order_by('approved', '-id')[:100]
    if request.GET.get('kind') == 'photo':
        photos = PaidPost.objects.filter(active=True, owner_only=False, owner__is_active=True).select_related('owner', 'preview').order_by('-id')[:100]
        response = JsonResponse({'items': [dict(id=o.pk, kind='photo', title='صورة #' + str(o.pk), owner_id=o.owner_id, approved=True, url=request.build_absolute_uri(f'/api/media/{o.preview_id}')) for o in photos]})
        response['Cache-Control'] = 'private, no-store'
        return response
    from .commerce import grant_url
    response = JsonResponse({'items': [dict(id=o.pk, kind='service', title=o.title, owner=o.owner.username, approved=o.approved, url=grant_url(request, o.image) if o.image_id else o.image_url) for o in services] + [dict(id=o.pk, kind='reel', title='ريلز #' + str(o.pk), owner=o.owner.username, approved=o.approved, url=grant_url(request, o.media) if o.media_id else o.video_url) for o in reels]})
    response['Cache-Control'] = 'private, no-store'
    return response


def redacted(data,request):
    from .admin_security import scopes
    if 'finance.view' not in scopes(request.actor):
        data.pop('balance_cents',None);data.pop('reserved_cents',None)
    return data
