from django.db import transaction
from django.db.models import Sum,Count
from django.http import JsonResponse,HttpResponse
from .models import Reel,ReelPreference,ReelLike
from .views import endpoint,ApiError
from .paging import visible_owners

@endpoint(['POST'])
def reel_action(request,reel_id):
    reel=Reel.objects.filter(pk=reel_id,approved=True,active=True,owner_only=False,owner__is_active=True).exclude(owner_id__in=visible_owners(request.actor)).first()
    if not reel:raise ApiError('reel_unavailable',404)
    with transaction.atomic():
        row,_=ReelPreference.objects.get_or_create(user=request.actor,reel=reel)
        row=ReelPreference.objects.select_for_update().get(pk=row.pk)
        action=request.payload.get('action')
        if action in ('saved','hidden'):
            if type(request.payload.get('enabled')) is not bool:raise ApiError('invalid_input')
            setattr(row,action,request.payload['enabled'])
        elif action=='watch':
            seconds=request.payload.get('seconds')
            if type(seconds) is not int or not 0<=seconds<=180:raise ApiError('invalid_input')
            row.watch_seconds=max(row.watch_seconds,seconds)
        else:raise ApiError('invalid_action')
        row.save()
    return JsonResponse({'saved':row.saved,'hidden':row.hidden})

@endpoint(['GET'])
def insights(request):
    rows=Reel.objects.filter(owner=request.actor)
    engagement=ReelPreference.objects.filter(reel__in=rows).exclude(user=request.actor)
    return JsonResponse({'reels':rows.count(),'likes':ReelLike.objects.filter(reel__in=rows).exclude(user=request.actor).count(),'viewers':engagement.filter(watch_seconds__gte=3).values('user_id').distinct().count(),'watch_seconds':engagement.aggregate(n=Sum('watch_seconds'))['n'] or 0,'measurement':'Unique signed-in viewers; watch time is client-reported, capped per viewer and reel. Not used for money or XP.'})

def share(request,kind,target):
    # A neutral landing page; private content still requires app authentication.
    if kind not in ('reel','profile','live','photo'):return HttpResponse(status=404)
    from django.utils.html import escape
    import re
    if not re.fullmatch('[a-zA-Z0-9-]{1,100}',target):return HttpResponse(status=404)
    if kind=='reel':
        if not re.fullmatch(r'[1-9][0-9]{0,9}',target) or int(target)>2147483647:
            return HttpResponse(status=404)
        from .admin_security import blocked
        reel=Reel.objects.select_related('owner').filter(pk=int(target),active=True,approved=True,owner_only=False,owner__is_active=True,price_cents=0).first()
        if not reel or blocked(reel.owner,'ban'):
            return HttpResponse(status=404)
    if kind=='photo':
        from .paid_content import photo_engagement_enabled
        if not photo_engagement_enabled():return HttpResponse(status=404)
        # Neutral landing only, no account name, caption, media, grant URL or purchase link.
        # Current authenticated actor checks are enforced by GET /api/paid-posts/<id>.
        if not re.fullmatch(r'[1-9][0-9]{0,9}',target) or int(target)>2147483647:
            return HttpResponse(status=404)
        from .models import PaidPost
        from .admin_security import blocked
        post=PaidPost.objects.select_related('owner').filter(pk=int(target),active=True,owner_only=False,owner__is_active=True,price_cents=0).first()
        if not post or blocked(post.owner,'ban'):
            return HttpResponse(status=404)
    url='intent://'+kind+'/'+target+'#Intent;scheme=relaxia;package=com.aistudio.layalilounge.x9m4kp;end'
    response=HttpResponse('<!doctype html><html lang="ar" dir="rtl"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Relaxia</title><body style="font-family:sans-serif;text-align:center;padding:48px;background:#f5f7fc;color:#173477"><h1>Relaxia</h1><p>افتح الرابط في التطبيق لعرض المحتوى بعد تسجيل الدخول.</p><p><a href="'+escape(url)+'">فتح Relaxia</a></p><p>يتطلب تثبيت التطبيق على هاتف أندرويد.</p></body></html>')
    if kind in ('photo','reel'):
        response['Cache-Control']='no-store'
        response['X-Robots-Tag']='noindex, nofollow'
    return response
