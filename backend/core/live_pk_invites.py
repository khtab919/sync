"""Explicit same-room PK consent; scores remain existing settled gift events.

This feature is disabled unless the operator explicitly enables it. No payment,
reward, balance, grant or cross-room media operation is performed here.
"""
import os
import uuid
from datetime import timedelta
from django.db import transaction
from django.db.models import Q
from django.utils import timezone

from .models import LiveAdmission, LiveBroadcast, LivePK, LivePKInvitation, LiveSeat
from .views import ApiError

DURATIONS=(60,180,300)
INVITE_SECONDS=30


def enabled():
    return os.environ.get('LAYALI_PK_INVITES_ENABLED')=='1'


def uuid_value(value):
    if not isinstance(value,str) or len(value)!=36:
        raise ApiError('invalid_input')
    try:return uuid.UUID(value)
    except (ValueError,TypeError):raise ApiError('invalid_input')


def active_round(row,now):
    return LivePK.objects.filter(broadcast=row,cancelled_at__isnull=True,ends_at__gt=now).exists()


def eligible_candidates(row,now):
    return LiveSeat.objects.filter(admission__broadcast=row,status='approved',
        admission__connected=True,admission__banned=False,
        admission__user__is_active=True,admission__session__expires_at__gt=now).exclude(
        admission__user_id=row.owner_id)


def eligible_target(row,target_id,now):
    from .live import authorized,eligible
    seat=eligible_candidates(row,now).select_related('admission__user').filter(
        admission__user_id=target_id).first()
    if not seat:raise ApiError('pk_target_unavailable',409)
    authorized(row,seat.admission.user)
    eligible(seat.admission.user,True)
    return seat.admission.user


def invitation_snapshot(row,user):
    if not enabled():
        return {'pk_invites_enabled':False,'pk_invitation':None,'pk_invite_candidates':[]}
    now=timezone.now()
    invite=LivePKInvitation.objects.filter(broadcast=row).filter(
        Q(host=user)|Q(target=user)).order_by('-created_at','-pk').first()
    value=None
    if invite:
        status='expired' if invite.status=='pending' and invite.expires_at<=now else invite.status
        value={'id':str(invite.pk),'host_id':invite.host_id,'target_id':invite.target_id,
               'duration':invite.duration,'expires_at':invite.expires_at,'status':status,
               'round_id':invite.round_id}
    candidates=[]
    if user.pk==row.owner_id and row.status=='active':
        candidates=list(eligible_candidates(row,now).values_list('admission__user_id',flat=True))
    return {'pk_invites_enabled':True,'pk_invitation':value,'pk_invite_candidates':candidates}


def action(request,row,admission):
    from .live import authorized,eligible,synchronize
    if not enabled():raise ApiError('pk_invites_disabled',409)
    p=request.payload;kind=p.get('action');actor=request.actor
    # Only invite or accept needs a fresh authoritative SFU presence check.
    if kind in ('pk_invite','pk_accept'):
        synchronize(row,True)
    with transaction.atomic():
        current=LiveBroadcast.objects.select_for_update().get(pk=row.pk)
        authorized(current,actor)
        own=LiveAdmission.objects.filter(pk=admission.pk,broadcast=current,user=actor,banned=False).first()
        if not own:raise ApiError('admission_required',403)
        now=timezone.now()
        if kind=='pk_invite':
            if actor.pk!=current.owner_id:raise ApiError('owner_required',403)
            eligible(actor,True)
            target_id=p.get('target_id');duration=p.get('duration');key=uuid_value(p.get('request_key'))
            if type(target_id) is not int or target_id<=0 or target_id==actor.pk or type(duration) is not int or duration not in DURATIONS:
                raise ApiError('invalid_pk_invitation')
            old=LivePKInvitation.objects.filter(broadcast=current,host=actor,request_key=key).first()
            if old:
                if old.target_id!=target_id or old.duration!=duration:raise ApiError('pk_request_conflict',409)
                return
            if current.status!='active':raise ApiError('host_not_transmitting',409)
            if active_round(current,now):raise ApiError('pk_already_active',409)
            target=eligible_target(current,target_id,now)
            LivePKInvitation.objects.filter(broadcast=current,status='pending',expires_at__lte=now).update(status='expired',updated_at=now)
            if LivePKInvitation.objects.filter(broadcast=current,status='pending').exists():raise ApiError('pk_invite_pending',409)
            LivePKInvitation.objects.create(broadcast=current,host=actor,target=target,request_key=key,
                duration=duration,expires_at=now+timedelta(seconds=INVITE_SECONDS))
            return
        invitation_id=uuid_value(p.get('invitation_id'))
        invite=LivePKInvitation.objects.select_for_update().filter(pk=invitation_id,broadcast=current).first()
        if not invite or actor.pk not in (invite.host_id,invite.target_id):
            raise ApiError('pk_invitation_unavailable',404)
        if kind=='pk_accept':
            if actor.pk!=invite.target_id:raise ApiError('pk_target_required',403)
            if invite.status=='accepted' and invite.round_id:return
            if invite.status!='pending' or invite.expires_at<=now:raise ApiError('pk_invitation_not_pending',409)
            if current.status!='active' or invite.host_id!=current.owner_id:raise ApiError('host_not_transmitting',409)
            eligible(current.owner,True)
            eligible_target(current,actor.pk,now)
            if active_round(current,now):raise ApiError('pk_already_active',409)
            round=LivePK.objects.create(broadcast=current,teams=[[invite.host_id],[invite.target_id]],
                ends_at=now+timedelta(seconds=invite.duration))
            invite.status='accepted';invite.round=round
            invite.save(update_fields=['status','round','updated_at'])
            return
        if kind=='pk_decline':
            if actor.pk!=invite.target_id:raise ApiError('pk_target_required',403)
            final='declined'
        elif kind=='pk_cancel_invite':
            if actor.pk!=invite.host_id:raise ApiError('owner_required',403)
            final='cancelled'
        elif kind=='pk_end':
            if invite.status!='accepted' or not invite.round_id:raise ApiError('pk_invitation_not_accepted',409)
            LivePK.objects.filter(pk=invite.round_id,broadcast=current,cancelled_at__isnull=True,
                ends_at__gt=now).update(cancelled_at=now)
            return
        else:raise ApiError('invalid_action')
        if invite.status==final:return
        if invite.status!='pending' or invite.expires_at<=now:raise ApiError('pk_invitation_not_pending',409)
        invite.status=final;invite.save(update_fields=['status','updated_at'])
