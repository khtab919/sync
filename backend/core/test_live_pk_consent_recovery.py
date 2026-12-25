"""Recreated PK consent verification using synthetic users/provider only."""
import os
import uuid
from datetime import timedelta
from unittest.mock import patch
from django.test import TestCase, override_settings
from django.utils import timezone
from . import live, test_live as fixtures
from .models import LiveAdmission, LiveBroadcast, LiveSeat, LivePK, LivePKInvitation, LiveGiftEvent, FinancialOperation, Wallet


@override_settings(SECURE_SSL_REDIRECT=False)
class PKConsentRecoveryTests(TestCase):
    setUp=fixtures.LiveBroadcastTests.setUp
    request=fixtures.LiveBroadcastTests.request
    create=fixtures.LiveBroadcastTests.create
    join=fixtures.LiveBroadcastTests.join

    def event(self,row,kind,user=None,**values):
        return self.request(f'/api/live/{row.pk}/events',{'action':kind,**values},user)

    def state(self,row,user=None):return self.request(f'/api/live/{row.pk}/events',user=user).json()

    def room(self, approved=True):
        row=self.create();row.max_speakers=3;row.max_viewers=3;row.gifts_enabled=True
        row.save(update_fields=['max_speakers','max_viewers','gifts_enabled'])
        self.assertEqual(self.join(row,self.viewer).status_code,200)
        self.assertEqual(self.join(row,self.other).status_code,200)
        if approved:
            a=LiveAdmission.objects.get(broadcast=row,user=self.other)
            LiveSeat.objects.create(admission=a,mode='audio',status='approved',seat_number=1)
            self.parts.append({'identity':str(a.pk),'tracks':[{'type':'AUDIO','source':'MICROPHONE','muted':False}]})
        live.synchronize(row,True)
        return row

    def invite(self,row,key=None,target=None,duration=60):
        response=self.event(row,'pk_invite',target_id=target or self.other.pk,
                            duration=duration,request_key=key or str(uuid.uuid4()))
        self.assertEqual(response.status_code,200,response.content)
        return response.json()['pk_invitation']['id']

    def test_disabled_preserves_legacy_start_and_rejects_new_actions(self):
        with patch.dict(os.environ,{'LAYALI_PK_INVITES_ENABLED':'0'}):
            row=self.room()
            self.assertFalse(self.state(row)['pk_invites_enabled'])
            self.assertEqual(self.event(row,'pk_invite',target_id=self.other.pk,duration=60,request_key=str(uuid.uuid4())).status_code,409)
            self.assertEqual(self.event(row,'pk_start',teams=[[self.owner.pk],[self.other.pk]],duration=60).status_code,200)
            self.assertEqual(LivePKInvitation.objects.count(),0)

    def test_invite_private_and_explicit_accept_creates_one_round(self):
        with patch.dict(os.environ,{'LAYALI_PK_INVITES_ENABLED':'1'}):
            row=self.room()
            self.assertEqual(self.event(row,'pk_start',teams=[[self.owner.pk],[self.other.pk]],duration=60).status_code,409)
            self.assertIn(self.other.pk,self.state(row)['pk_invite_candidates'])
            invitation=self.invite(row)
            self.assertEqual(LivePK.objects.count(),0)
            self.assertEqual(self.state(row,self.other)['pk_invitation']['status'],'pending')
            self.assertIsNone(self.state(row,self.viewer)['pk_invitation'])
            self.assertEqual(self.state(row,self.viewer)['pk_invite_candidates'],[])
            self.assertEqual(self.event(row,'pk_accept',invitation_id=invitation).status_code,403)
            self.assertEqual(self.event(row,'pk_accept',self.viewer,invitation_id=invitation).status_code,404)
            for _ in range(2):
                self.assertEqual(self.event(row,'pk_accept',self.other,invitation_id=invitation).status_code,200)
            self.assertEqual(LivePK.objects.count(),1)
            self.assertEqual(LivePK.objects.get().teams,[[self.owner.pk],[self.other.pk]])
            self.assertEqual(self.state(row)['pk']['scores'],[0,0])
            self.assertEqual(FinancialOperation.objects.count(),0)

    def test_idempotency_pending_conflict_and_invalid_target(self):
        with patch.dict(os.environ,{'LAYALI_PK_INVITES_ENABLED':'1'}):
            row=self.room();key=str(uuid.uuid4());invitation=self.invite(row,key)
            self.assertEqual(self.invite(row,key),invitation)
            self.assertEqual(self.event(row,'pk_invite',target_id=self.other.pk,duration=180,request_key=key).status_code,409)
            self.assertEqual(self.event(row,'pk_invite',target_id=self.other.pk,duration=60,request_key=str(uuid.uuid4())).status_code,409)
            self.assertEqual(self.event(row,'pk_invite',self.viewer,target_id=self.other.pk,duration=60,request_key=str(uuid.uuid4())).status_code,403)
            self.assertEqual(self.event(row,'pk_invite',target_id=self.owner.pk,duration=60,request_key=str(uuid.uuid4())).status_code,400)
            self.assertEqual(LivePKInvitation.objects.count(),1)

    def test_decline_cancel_and_expiry_never_start(self):
        with patch.dict(os.environ,{'LAYALI_PK_INVITES_ENABLED':'1'}):
            row=self.room();a=self.invite(row)
            self.assertEqual(self.event(row,'pk_decline',self.other,invitation_id=a).status_code,200)
            self.assertEqual(self.event(row,'pk_accept',self.other,invitation_id=a).status_code,409)
            b=self.invite(row);self.assertEqual(self.event(row,'pk_cancel_invite',self.other,invitation_id=b).status_code,403)
            self.assertEqual(self.event(row,'pk_cancel_invite',invitation_id=b).status_code,200)
            c=self.invite(row)
            LivePKInvitation.objects.filter(pk=c).update(expires_at=timezone.now()-timedelta(seconds=1))
            self.assertEqual(self.state(row,self.other)['pk_invitation']['status'],'expired')
            self.assertEqual(self.event(row,'pk_accept',self.other,invitation_id=c).status_code,409)
            self.assertNotEqual(self.invite(row),c)
            self.assertEqual(LivePK.objects.count(),0)

    def test_disconnected_guest_or_cross_room_id_cannot_accept(self):
        with patch.dict(os.environ,{'LAYALI_PK_INVITES_ENABLED':'1'}):
            row=self.room();a=self.invite(row)
            self.parts=self.parts[:1]
            self.assertEqual(self.event(row,'pk_accept',self.other,invitation_id=a).status_code,409)
            self.assertEqual(LivePK.objects.count(),0)
            # Same participant admitted in a distinct room cannot use the invitation ID.
            second=LiveBroadcast.objects.create(owner=self.owner,title='Synthetic second room',
                mode='video',status='active',max_speakers=3,started_at=timezone.now())
            source=LiveAdmission.objects.get(broadcast=row,user=self.other)
            LiveAdmission.objects.create(broadcast=second,user=self.other,session=source.session)
            self.assertEqual(self.event(second,'pk_decline',self.other,invitation_id=a).status_code,404)

    def test_only_approved_connected_guest_is_eligible(self):
        with patch.dict(os.environ,{'LAYALI_PK_INVITES_ENABLED':'1'}):
            row=self.room(False)
            self.assertEqual(self.state(row)['pk_invite_candidates'],[])
            self.assertEqual(self.event(row,'pk_invite',target_id=self.other.pk,duration=60,request_key=str(uuid.uuid4())).status_code,409)
            self.assertEqual(LivePKInvitation.objects.count(),0)

    def test_real_settled_gift_scores_and_explicit_end_keep_original_money_semantics(self):
        with patch.dict(os.environ,{'LAYALI_PK_INVITES_ENABLED':'1'}):
            row=self.room();a=self.invite(row)
            self.assertEqual(self.event(row,'pk_accept',self.other,invitation_id=a).status_code,200)
            payload={'gift_code':'rose','price_cents':100,'confirmed':True,
                      'request_key':str(uuid.uuid4()),'recipient_id':self.other.pk}
            for _ in range(2):self.assertEqual(self.event(row,'gift',self.viewer,**payload).status_code,200)
            self.assertEqual(LiveGiftEvent.objects.count(),1)
            self.assertEqual(self.state(row)['pk']['scores'],[0,100])
            self.assertEqual((Wallet.objects.get(user=self.viewer).balance_cents,Wallet.objects.get(user=self.other).balance_cents),(900,80))
            self.assertEqual(self.event(row,'pk_end',self.viewer,invitation_id=a).status_code,404)
            for _ in range(2):self.assertEqual(self.event(row,'pk_end',self.other,invitation_id=a).status_code,200)
            self.assertFalse(self.state(row)['pk']['active'])
            self.assertEqual(self.state(row)['pk']['scores'],[0,100])

    def test_room_close_cancels_pending_without_financial_operation(self):
        with patch.dict(os.environ,{'LAYALI_PK_INVITES_ENABLED':'1'}):
            row=self.room();a=self.invite(row);live.close(row)
            self.assertEqual(LivePKInvitation.objects.get(pk=a).status,'cancelled')
            self.assertEqual(LivePK.objects.count(),0)
            self.assertEqual(FinancialOperation.objects.count(),0)
