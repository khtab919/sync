"""Paid photos and reels. Original bytes never appear in an unpaid feed."""
import io
import os
import subprocess
import uuid
import re
from urllib.parse import urlsplit
from django.core.files.base import ContentFile
from django.db import transaction
from django.http import JsonResponse
from django.db.models import Q, Count
from PIL import Image, ImageFilter, ImageOps, UnidentifiedImageError
from .views import endpoint, ApiError, text, amount, User, profile_json, service_json
from .models import (
    PaidPost, Reel, ContentUnlock, UploadedMedia, Profile,
    Service, UserBlock, FinancialOperation, Follow, PhotoLike, PublicationComment
)
from .paging import page_rows, visible_owners
from .commerce import grant_url


def _photo_preview(media):
    """Create a small downscaled and *heavily* blurred, non-reversible public JPG."""
    try:
        if media.mime.startswith('image/'):
            with media.file.open('rb') as f:
                img=Image.open(f)
                img.load()
        elif media.mime=='video/mp4':
            # ffmpeg ships in the project's Dockerfile. Never a client URL.
            with media.file.open('rb') as f:
                raw=f.read(21*1024*1024)
            if len(raw)>20*1024*1024:
                raise ValueError('oversize_video')
            result=subprocess.run([
                'ffmpeg','-nostdin','-v','error','-ss','0.5','-i','pipe:0',
                '-frames:v','1','-vf','scale=480:-2','-f','image2pipe',
                '-vcodec','mjpeg','pipe:1'
            ],input=raw,capture_output=True,timeout=20,check=True)
            if len(result.stdout)>4*1024*1024:
                raise ValueError('preview_too_large')
            img=Image.open(io.BytesIO(result.stdout))
            img.load()
        else:
            raise ValueError('invalid_preview_type')
        img=ImageOps.exif_transpose(img).convert('RGB')
        img.thumbnail((360,520),Image.Resampling.LANCZOS)
        img=img.filter(ImageFilter.GaussianBlur(radius=28))
        img=img.resize((max(img.width,480),max(img.height,480)))
        out=io.BytesIO()
        img.save(out,format='JPEG',quality=65,optimize=True)
        data=out.getvalue()
        if len(data)>250000:
            raise ValueError('preview_too_large')
    except (ValueError,UnidentifiedImageError,OSError,subprocess.SubprocessError):
        raise ApiError('blurred_preview_unavailable',503)
    preview=UploadedMedia(owner=media.owner,purpose='paid_preview',mime='image/jpeg',size=len(data))
    preview.file.save(uuid.uuid4().hex+'.jpg',ContentFile(data),save=False)
    preview.save()
    return preview


def _content_access(user,owner,content):
    if user.pk==owner.pk:return True
    from .admin_security import blocked
    if blocked(owner,'ban') or blocked(user,'ban'):return False
    if UserBlock.objects.filter(Q(user=user,blocked=owner)|Q(user=owner,blocked=user)).exists():return False
    if content.owner_only or not content.active:return False
    if content.price_cents==0:return True
    if isinstance(content,Reel):
        return ContentUnlock.objects.filter(buyer=user,reel=content,operation__status='settled').exists()
    return ContentUnlock.objects.filter(buyer=user,post=content,operation__status='settled').exists()


def photo_engagement_enabled():
    # Default OFF until the additive migration, backup and rollout are approved.
    import os
    return os.environ.get("RELAXIA_PHOTO_ENGAGEMENT_ENABLED","").lower() in ("1","true")


def _photo_engagement(posts, actor):
    """Page-sized aggregate queries, respecting viewer blocks and active accounts."""
    ids=[p.pk for p in posts]
    if not photo_engagement_enabled():
        return {pk:{} for pk in ids}
    blocked_ids=visible_owners(actor)
    likes=PhotoLike.objects.filter(post_id__in=ids,user__is_active=True).exclude(user_id__in=blocked_ids)
    like_counts=dict(likes.values('post_id').annotate(n=Count('id')).values_list('post_id','n'))
    liked=set(likes.filter(user=actor).values_list('post_id',flat=True))
    comments=PublicationComment.objects.filter(kind='photo',item_id__in=ids,user__is_active=True).exclude(user_id__in=blocked_ids)
    comment_counts=dict(comments.values('item_id').annotate(n=Count('id')).values_list('item_id','n'))
    return {p.pk:{'liked':p.pk in liked,'like_count':like_counts.get(p.pk,0),
        'comment_count':comment_counts.get(p.pk,0)} for p in posts}


def post_json(row,request,identity=None,engagement=None):
    from .public_presence import public_presence
    from .public_name import public_label
    identity=identity if identity is not None else public_presence(row.owner)
    # Use only fields already designated public by the account profile. Never
    # use auth username/email/phone. Legacy contact-like display names fall back
    # to the established public account ID rather than exposing contact details.
    name=identity['name']
    if re.search(r'[^\s@]+@[^\s@]+\.[^\s@]+',name) or re.fullmatch(r'\+?[\d\s().-]{7,}',name):
        name=public_label('',identity['public_id'])
    avatar=identity['avatar_url']
    try:
        parsed=urlsplit(avatar)
        if parsed.scheme!='https' or not parsed.hostname or parsed.username or parsed.password or 'grant=' in parsed.query.lower():avatar=''
    except ValueError:avatar=''
    unlocked=_content_access(request.actor,row.owner,row)
    engagement=engagement if engagement is not None else _photo_engagement([row],request.actor)[row.pk]
    public=bool(row.active and not row.owner_only and row.owner.is_active)
    feature=photo_engagement_enabled()
    return {
        'owner_name':name,'owner_public_id':identity['public_id'],
        'owner_avatar_url':avatar,'owner_frame':identity['selected_frame'],
        'identity_verified':identity['identity_verified'],
        'owner_only':row.owner_only,'comments_allowed':row.comments_allowed,'type':'photo','id':row.pk,'owner_id':row.owner_id,
        'caption':row.caption,'price_cents':row.price_cents,
        'locked':not unlocked,
        'preview_url':request.build_absolute_uri('/api/media/'+str(row.preview_id)),
        'media_url':grant_url(request,row.media) if unlocked else '',
        'created_at':row.created_at.isoformat(),
        'engagement_version':int(feature),
        'can_like':bool(feature and public and unlocked and request.actor.pk!=row.owner_id),
        **(engagement if feature else {}),
        'share_url':request.build_absolute_uri('/s/photo/'+str(row.pk)) if feature and public and row.price_cents==0 and unlocked else '',
    }


@endpoint(['POST'])
def photo_like(request,post_id):
    if not photo_engagement_enabled():raise ApiError('photo_engagement_disabled',503)
    enabled=request.payload.get('enabled')
    if set(request.payload)!={'enabled'} or type(enabled) is not bool:
        raise ApiError('invalid_input')
    with transaction.atomic():
        row=PaidPost.objects.select_for_update().filter(pk=post_id,active=True,owner_only=False,owner__is_active=True).first()
        if not row or row.owner_id in visible_owners(request.actor):
            raise ApiError('photo_unavailable',404)
        if row.owner_id==request.actor.pk:
            raise ApiError('cannot_like_self',403)
        if not _content_access(request.actor,row.owner,row):
            raise ApiError('photo_locked',403)
        if enabled:
            PhotoLike.objects.get_or_create(user=request.actor,post=row)
        else:
            PhotoLike.objects.filter(user=request.actor,post=row).delete()
        # Serialize changing likes per post; count only actual visible, active accounts.
        state=_photo_engagement([row],request.actor)[row.pk]
    return JsonResponse({'liked':state['liked'],'like_count':state['like_count']})


def reel_json(row,request):
    from .reel_booking_review import eligible_reel_service
    booking = eligible_reel_service(row, request.actor)
    booking_detail = None
    if booking:
        # Expose full service details only on the exact authenticated reel read.
        if request.GET.get('reel_id') == str(row.pk):
            from .views import service_json
            booking_detail = service_json(booking, request.actor)
            booking_detail['source_reel_id'] = row.pk
        else:
            booking_detail = {'id':booking.pk, 'title':booking.title, 'category':booking.category}
    unlocked=row.price_cents<=0 or _content_access(request.actor,row.owner,row)
    safe_preview = row.preview_id and (row.price_cents <= 0 or row.preview.purpose == 'paid_preview')
    return {
        'booking_service':booking_detail,
        'owner_only':row.owner_only,'comments_allowed':row.comments_allowed,'id':row.pk,'owner_id':row.owner_id,'caption':row.caption,
        'price_cents':row.price_cents,'locked':not unlocked,
        'preview_url':request.build_absolute_uri('/api/media/'+str(row.preview_id)) if safe_preview else '',
        'preview_safe':bool(safe_preview),
        'video_url':grant_url(request,row.media) if unlocked and row.media_id else (row.video_url if unlocked else ''),
    }


@endpoint(['GET','POST'])
def paid_posts(request):
    if request.method=='GET':
        owner=request.GET.get('owner')
        queryset=PaidPost.objects.filter(active=True,owner_only=False,owner__is_active=True)
        if owner:
            owner_id=int(owner)
            if owner_id in visible_owners(request.actor):
                return JsonResponse({'items':[]})
            queryset=queryset.filter(owner_id=owner_id)
        else:
            queryset=queryset.exclude(owner_id__in=visible_owners(request.actor))
        if request.GET.get('following') == '1':
            queryset = queryset.filter(owner_id__in=Follow.objects.filter(user=request.actor).values('creator_id'))
        posts, next_cursor = page_rows(queryset.select_related('owner','media','preview'), request)
        from .public_presence import public_presence_bulk
        identities=public_presence_bulk(p.owner for p in posts)
        engagement=_photo_engagement(posts,request.actor)
        return JsonResponse({'items':[post_json(p,request,identities[p.owner_id],engagement[p.pk]) for p in posts], 'next_cursor':next_cursor})
    if not Profile.objects.filter(user=request.actor,publishing_allowed=True).exists():
        raise ApiError('publishing_not_allowed',403)
    media_id=uuid.UUID(text(request.payload,'media_id',36,36))
    media=UploadedMedia.objects.filter(pk=media_id,owner=request.actor,purpose='paid_photo').first()
    if not media:raise ApiError('invalid_paid_photo',403)
    cost=request.payload.get('price_cents',0)
    if type(cost) is not int or not 0<=cost<=1000000:raise ApiError('invalid_price_cents')
    caption=request.payload.get('caption','')
    if not isinstance(caption,str) or len(caption)>500:raise ApiError('invalid_caption')
    from .ai_moderation import require_allowed
    require_allowed(actor=request.actor,surface="photo",texts=[caption],media=[media])
    with transaction.atomic():
        UploadedMedia.objects.select_for_update().get(pk=media.pk)
        existing=PaidPost.objects.filter(media=media).first()
        if existing:
            if existing.price_cents!=cost or existing.caption!=caption:raise ApiError('media_already_published',409)
            return JsonResponse({'id':existing.pk,'status':'published','item':post_json(existing,request)})
        from .publication import options,notify
        thumbnail=_photo_preview(media)
        row=PaidPost.objects.create(owner=request.actor,media=media,preview=thumbnail,
                                    caption=caption,price_cents=cost,**options(request.payload))
        notify(request.actor,"photo",row)
    return JsonResponse({'id':row.pk,'status':'published','item':post_json(row,request)},status=201)


@endpoint(['GET','PATCH','DELETE'])
def paid_post_detail(request,post_id):
    if request.method=='GET':
        if not photo_engagement_enabled():raise ApiError('photo_unavailable',404)
        # Deep links are restricted to free public photos, even if an old URL still exists.
        row=PaidPost.objects.filter(pk=post_id,active=True,owner_only=False,owner__is_active=True,price_cents=0).first()
        if not row or row.owner_id in visible_owners(request.actor) or not _content_access(request.actor,row.owner,row):
            raise ApiError('photo_unavailable',404)
        response=JsonResponse({'item':post_json(row,request)})
        response['Cache-Control']='private, no-store'
        return response
    row=PaidPost.objects.filter(pk=post_id,owner=request.actor).first()
    if not row:raise ApiError('post_unavailable',404)
    if request.method=='DELETE':
        row.active=False;row.owner_only=False;row.save(update_fields=['active','owner_only'])
        return JsonResponse({'deleted':True})
    if set(request.payload)-{'caption','price_cents'}:raise ApiError('unsupported_post_field')
    if 'caption' in request.payload:
        row.caption=text(request.payload,'caption',0,500)
        from .ai_moderation import require_allowed
        require_allowed(actor=request.actor,surface="photo_edit",texts=[row.caption])
    if 'price_cents' in request.payload:row.price_cents=amount(request.payload,'price_cents')
    row.save(update_fields=['caption','price_cents'])
    return JsonResponse({'item':post_json(row,request)})


def _target(kind,item_id,request,owned=False):
    if kind=='reel':
        row=Reel.objects.select_related('owner','media','preview').filter(pk=item_id,active=True).first()
    elif kind=='photo':
        row=PaidPost.objects.select_related('owner','media','preview').filter(pk=item_id,active=True).first()
    else:row=None
    if not row or not row.owner.is_active or (kind=='reel' and not row.approved):
        raise ApiError('content_unavailable',404)
    if owned and row.owner_id!=request.actor.pk:raise ApiError('content_unavailable',404)
    if row.owner_id in visible_owners(request.actor):raise ApiError('content_unavailable',404)
    if kind=='reel' and row.price_cents<=0:raise ApiError('not_paid_content',409)
    return row


@endpoint(['POST'])
def unlock(request,kind,item_id):
    row=_target(kind,item_id,request)
    if row.owner_id==request.actor.pk:raise ApiError('cannot_purchase_self',403)
    expected=amount(request.payload,'price_cents')
    key=uuid.UUID(text(request.payload,'request_key',36,36))
    with transaction.atomic():
        # Serialize concurrent purchases from the same customer before checking.
        User.objects.select_for_update().get(pk=request.actor.pk)
        row=_target(kind,item_id,request)
        if _content_access(request.actor,row.owner,row):
            return JsonResponse({'unlocked':True,'already_owned':True,
                'item':reel_json(row,request) if kind=='reel' else post_json(row,request)})
        if expected!=row.price_cents:raise ApiError('paid_price_changed',409)
        from .finance import hold,settle
        payment=hold(request.actor,row.owner,'paid_'+kind,key,kind+':'+str(row.pk),row.price_cents)
        settle(payment)
        ContentUnlock.objects.create(buyer=request.actor,operation=payment,**{('reel' if kind=='reel' else 'post'):row})
    return JsonResponse({'unlocked':True,'already_owned':False,
        'item':reel_json(row,request) if kind=='reel' else post_json(row,request)})


@endpoint(['GET'])
def creator_content(request,creator_id):
    owner=User.objects.filter(pk=creator_id,is_active=True).first()
    if not owner or (creator_id!=request.actor.pk and creator_id in visible_owners(request.actor)):
        raise ApiError('creator_unavailable',404)
    photos=PaidPost.objects.filter(owner=owner).filter(Q(active=True,owner_only=False) | Q(owner=request.actor,owner_only=True)).select_related('owner','media','preview').order_by('-created_at')[:100]
    reels=Reel.objects.filter(owner=owner).filter(Q(active=True,approved=True) | Q(owner=request.actor,owner_only=True)).select_related('owner','media','preview').order_by('-created_at')[:100]
    offers=Service.objects.filter(owner=owner).filter(Q(active=True,approved=True) | Q(owner=request.actor,owner_only=True)).order_by('-created_at')[:100]
    entries=[]
    from .public_presence import public_presence
    identity = public_presence(owner)
    engagement = _photo_engagement(photos,request.actor)
    for p in photos:entries.append({'kind':'photo',**post_json(p,request,identity,engagement[p.pk])})
    for r in reels:entries.append({'kind':'reel',**reel_json(r,request),'created_at':r.created_at.isoformat()})
    for s in offers:entries.append({'kind':'service',**service_json(s,request.actor,identity),'created_at':s.created_at.isoformat()})
    entries.sort(key=lambda x:x['created_at'],reverse=True)
    return JsonResponse({'items':entries[:150]})
