"""Opt-in authenticated web actions, narrow adapter to existing validated mobile handlers."""
import json
import os
import re
import uuid
from django.http import JsonResponse,Http404
from django.test import RequestFactory
from django.views.decorators.cache import never_cache
from django.views.decorators.csrf import csrf_protect
from django.views.decorators.http import require_http_methods
from django.middleware.csrf import CsrfViewMiddleware
from . import web_portal,views,live,calling,commerce,paid_content,wallet_v2
from .models import LiveBroadcast,SessionToken
from .paging import visible_owners
from .live_stage import public_gift_catalog


def active(request):
    return web_portal.enabled(request) and os.environ.get('RELAXIA_WEB_FULL_ENABLED')=='1'


def marker(request):
    if not active(request):raise Http404()
    user=web_portal.actor(request)
    if not user:raise views.ApiError('authentication_required',401)
    row=SessionToken.objects.get(pk=request.session[web_portal.KEY]['marker'],user=user,digest__startswith='web:')
    return user,row


def secure_room_control(request,session):
    # Signed room control header is not ambient authority; web rooms also
    # require the matching same-origin session and Origin on every mutation.
    if not active(request):raise views.ApiError('web_portal_disabled',403)
    user=web_portal.actor(request)
    if not user or user.pk!=session.user_id or request.session.get(web_portal.KEY,{}).get('marker')!=session.pk:
        raise views.ApiError('authentication_required',401)
    if request.method=='POST':
        if request.headers.get('Origin')!='https://'+request.get_host():raise views.ApiError('origin_required',403)
        check=CsrfViewMiddleware(lambda _:None)
        if check.process_view(request,lambda _:None,(),{}) is not None:raise views.ApiError('csrf_required',403)


def internal(request,row,path,fn,method='GET',data=None,args=()):
    # Build same-origin request in memory, not a network call; exact internal
    # path preserves native feature/mutation/rate guards. No raw bearer exists.
    factory=RequestFactory()
    target=path
    if method=='GET' and request.META.get('QUERY_STRING'):
        target+='?'+request.META['QUERY_STRING']
    req=factory.generic(method,target,json.dumps(data or {}) if method!='GET' else b'',
                        content_type='application/json',secure=True,HTTP_HOST=request.get_host(),
                        REMOTE_ADDR=request.META.get('REMOTE_ADDR','unknown'))
    req._relaxia_web_marker=row.pk
    req._relaxia_web_internal=True
    req.session=request.session
    return fn(req,*args)


def clean(value):
    # Never expose native media grants or arbitrary embedded remote URLs.
    if isinstance(value,list):return [clean(x) for x in value]
    if isinstance(value,dict):
        return {k:clean(v) for k,v in value.items() if k not in ('token','ticket','control','email','admin_permissions','attachment_url','client_key','video_url','media_url','avatar_url','owner_avatar_url','peer_avatar','caller_avatar','callee_avatar','image_url','preview_url','url','grant')}
    return value


def response(result):
    if not isinstance(result,JsonResponse):return JsonResponse({'error':'unsupported_response'},status=502)
    return JsonResponse(clean(json.loads(result.content)),status=result.status_code)


@never_cache
@csrf_protect
@require_http_methods(['GET','POST','PATCH'])
def api(request,action):
    try:
        user,row=marker(request)
        method=request.method
        if method!='GET':
            web_portal.limit('mutation:'+str(user.pk),180)
            if request.content_type!='application/json' or len(request.body)>28*1024*1024:raise views.ApiError('invalid_input')
            data=json.loads(request.body)
            if not isinstance(data,dict):raise views.ApiError('invalid_input')
        else:data={}
        photo = re.fullmatch(r'photos/([1-9][0-9]{0,17})/(comments|like)', action)
        if photo:
            from . import publication
            from reactions.models import PhotoLike
            post = web_portal.post_query(user).select_related('owner').filter(pk=int(photo[1])).first()
            if not post or not web_portal.content_visible(user, post) or not web_portal._content_access(user, post.owner, post):
                raise Http404()
            if photo[2] == 'comments':
                if method not in ('GET', 'POST') or set(data) - {'body'}:
                    raise views.ApiError('invalid_input')
                path = f'/api/publications/photo/{post.pk}/comments'
                return response(internal(request, row, path, publication.comments, method, data, ('photo', post.pk)))
            if method != 'POST' or set(data) != {'liked'} or type(data['liked']) is not bool:
                raise views.ApiError('invalid_input')
            if web_portal.blocked(user, 'messages'):
                raise views.ApiError('feature_restricted', 403)
            if data['liked']:
                PhotoLike.objects.get_or_create(post=post, user=user)
            else:
                PhotoLike.objects.filter(post=post, user=user).delete()
            return JsonResponse({'liked': data['liked']})
        direct={
          'notifications':(wallet_v2.notifications,{'GET','POST'}),
          'conversations':(views.conversations,{'GET'}),
          'accounts/search':(views.search_accounts,{'GET'}),
          'calls':(calling.calls,{'GET','POST'}),
          'me':(views.me,{'GET','PATCH'}),
          'services':(views.services,{'POST'}),
          'reels':(views.reels,{'POST'}),
          'paid-posts':(paid_content.paid_posts,{'POST'}),
          'upload':(commerce.upload,{'POST'}),
        }
        if action=='store' and method=='GET':
            # Real catalog and native bonus policy only; never call payment_info
            # (it contains addresses). No quotes or transfers from this web.
            return JsonResponse({'packages':[{'coins':c,'bonus':commerce.bonus_for(c)} for c in (100,300,1000,2500,5000,10000)],
                                 'gifts':[{k:r[k] for k in ('code','name','price_cents','effect')} for r in public_gift_catalog()],
                                 'payments_enabled':False})
        if action in direct:
            fn,methods=direct[action]
            if method not in methods:raise views.ApiError('method_not_allowed',405)
            if action=='upload' and data.get('purpose') not in ('offer','reel','paid_photo','avatar'):raise views.ApiError('invalid_purpose')
            if action=='me' and method=='PATCH' and set(data)-{'display_name','bio','gender','selected_frame','avatar_id'}:raise views.ApiError('unsupported_profile_field')
            if action=='calls' and method=='POST' and set(data)-{'peer_id','mode'}:raise views.ApiError('invalid_input')
            if action in ('services','reels','paid-posts') and method=='POST':
                if 'image_url' in data:raise views.ApiError('invalid_image_url')
            return response(internal(request,row,'/api/'+action,fn,method,data))
        m=re.fullmatch(r'messages/([1-9][0-9]{0,9})',action)
        if m:
            peer=int(m.group(1))
            if peer in visible_owners(user):raise views.ApiError('recipient_unavailable',404)
            if method not in ('GET','POST') or (method=='POST' and set(data)-{'body','client_key','reply_to'}):raise views.ApiError('invalid_input')
            return response(internal(request,row,'/api/'+action,views.messages,method,data,(peer,)))
        m=re.fullmatch(r'calls/([0-9a-f-]{36})',action)
        if m:
            call=uuid.UUID(m.group(1))
            if method not in ('GET','POST'):raise views.ApiError('method_not_allowed',405)
            return response(internal(request,row,'/api/'+action,calling.call_detail,method,data,(call,)))
        raise Http404()
    except views.ApiError as exc:return JsonResponse({'error':exc.message},status=exc.status)
    except (ValueError,TypeError,SessionToken.DoesNotExist):return JsonResponse({'error':'invalid_input'},status=400)


@never_cache
@csrf_protect
@require_http_methods(['POST'])
def room(request):
    try:
        user,row=marker(request)
        web_portal.limit('room:'+str(user.pk),20)
        action=request.POST.get('action')
        if action=='live_start':
            mode=request.POST.get('mode')
            if mode not in ('audio','video'):raise views.ApiError('invalid_stage_mode')
            if not live.enabled():raise views.ApiError('live_not_configured',503)
            created=internal(request,row,'/api/live',live.broadcasts,'POST',{
                'title':request.POST.get('title',''),'mode':mode,'max_speakers':9 if mode=='audio' else 2,
                'private':False,'gifts_enabled':False,'invite_only':False})
            if created.status_code>=300:return response(created)
            room_id=uuid.UUID(json.loads(created.content)['id'])
            action='live_join'
        elif action in ('live_join','call_join'):
            room_id=uuid.UUID(request.POST.get('id',''))
        else:raise views.ApiError('invalid_input')
        if action=='live_join':
            live_row=LiveBroadcast.objects.filter(pk=room_id,private=False,invite_only=False,price_cents=0).first()
            if not live_row or live_row.owner_id in visible_owners(user):raise views.ApiError('broadcast_unavailable',404)
            result=internal(request,row,f'/api/live/{room_id}/admission',live.admission,'POST',{},(room_id,))
            handler=live.room
        else:
            result=internal(request,row,f'/api/calls/{room_id}/ticket',calling.ticket,'POST',{},(room_id,))
            handler=calling.room
        if result.status_code>=300:return response(result)
        # Ticket exists only in server memory; do not return it to browser, URL or logs.
        raw=json.loads(result.content)['ticket']
        factory=RequestFactory()
        req=factory.post('/web/session-room/',{'ticket':raw},secure=True,HTTP_HOST=request.get_host())
        req.session=request.session
        req.COOKIES=request.COOKIES.copy()
        if request.META.get('CSRF_COOKIE'):req.META['CSRF_COOKIE']=request.META['CSRF_COOKIE']
        return handler(req,room_id)
    except views.ApiError as exc:return JsonResponse({'error':exc.message},status=exc.status)
    except (ValueError,TypeError,KeyError,SessionToken.DoesNotExist):return JsonResponse({'error':'invalid_input'},status=400)
