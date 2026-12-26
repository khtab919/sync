"""Private peer-to-peer product semantics on the existing LiveKit transport.
No provider credentials in the client, recording, room listing or data grants.
Explicit default-off rollout; existing direct TURN calls remain independent.
"""
import logging,os,re
from urllib.parse import urlsplit
from .views import ApiError
from . import live
log=logging.getLogger(__name__)

def origin():
    try:
        u=urlsplit(os.environ.get('LIVEKIT_PUBLIC_URL',''))
        if u.scheme not in ('wss','ws') or not u.hostname or not re.fullmatch(r'[A-Za-z0-9.-]+',u.hostname) or u.username or u.password or u.query or u.fragment:return ''
        if u.port is not None and not 1<=u.port<=65535:return ''
        if u.scheme=='ws' and os.environ.get('LAYALI_TESTING')!='1':return ''
        return f'{u.scheme}://{u.netloc}'
    except ValueError:return ''

def configured():
    return bool(origin() and os.environ.get('LIVEKIT_INTERNAL_URL') and os.environ.get('LIVEKIT_API_KEY') and os.environ.get('LIVEKIT_API_SECRET'))

def enabled():
    return os.environ.get('LAYALI_PRIVATE_CALL_LIVEKIT_ENABLED')=='1' and configured()

def connect_origins():
    ws=origin()
    return ws+' '+ws.replace('wss://','https://',1).replace('ws://','http://',1) if ws else ''

def room_name(call_id):return 'private-call-'+str(call_id)

def identity(user_id):return 'private-member-'+str(user_id)

def grant(call,user_id,session_id):
    if not enabled() or call.status!='accepted' or user_id not in (call.caller_id,call.callee_id):
        raise ApiError('call_not_accepted',409)
    name=room_name(call.pk)
    # No auto egress, agents or recording. Enforce exactly two participants.
    live.provider('CreateRoom',{'name':name,'empty_timeout':30,'departure_timeout':5,'max_participants':2})
    sources=['microphone']+(['camera'] if call.mode=='video' else [])
    token=live.jwt_token({'roomJoin':True,'room':name,'canPublish':True,'canSubscribe':True,'canPublishData':False,'canPublishSources':sources},identity(user_id),metadata={'kind':'private_call','call':str(call.pk),'session':session_id},ttl=45)
    peer=call.callee_id if user_id==call.caller_id else call.caller_id
    return {'url':os.environ['LIVEKIT_PUBLIC_URL'],'token':token,'peer':identity(peer)}

def teardown(call_id,caller_id,callee_id):
    if not configured():return
    name=room_name(call_id)
    # Remove each identity before deleting the room. LiveKit Cloud invalidates
    # prior participant tokens; short application JWT TTL bounds prejoin replay.
    # Existing app grants stop at ended status. Failures never resurrect a call.
    for user in (caller_id,callee_id):
        try:live.provider('RemoveParticipant',{'room':name,'identity':identity(user)},name)
        except ApiError:log.warning('private call participant cleanup failed')
    try:live.provider('DeleteRoom',{'room':name})
    except ApiError:log.warning('private call room cleanup failed')

def authorize_gateway(request,data,metadata):
    """Same existing gateway, strict independent private-call audience.
    A live-room admission token can never enter a private call or vice versa."""
    from .models import InternalCall,SessionToken
    from .platform_features import blocked
    from django.utils import timezone
    if not enabled() or metadata.get('kind')!='private_call':raise ValueError()
    session=SessionToken.objects.select_related('user').get(pk=metadata['session'],expires_at__gt=timezone.now(),user__is_active=True)
    call=InternalCall.objects.select_related('caller','callee').get(pk=metadata['call'],status='accepted',caller__is_active=True,callee__is_active=True)
    if session.user_id not in (call.caller_id,call.callee_id):raise ValueError()
    peer=call.callee if session.user_id==call.caller_id else call.caller
    if blocked(session.user,peer):raise ValueError()
    if session.digest.startswith('web:'):
        from .web_full import secure_room_control
        secure_room_control(request,session)
    expected={'roomJoin':True,'room':room_name(call.pk),'canPublish':True,'canSubscribe':True,'canPublishData':False,'canPublishSources':['microphone']+(['camera'] if call.mode=='video' else [])}
    if data.get('video')!=expected or data.get('sub')!=identity(session.user_id):raise ValueError()
