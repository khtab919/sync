"""Canonical existing room identity and bounded comments, synthetic fixtures."""
import uuid
from datetime import timedelta
from django.test import TestCase, override_settings
from django.utils import timezone
from . import test_live as fixtures
from .models import BenefitGrant, Profile, LiveAdmission, LiveComment, FinancialOperation


@override_settings(SECURE_SSL_REDIRECT=False)
class LiveIdentityCommentRecoveryTests(TestCase):
    setUp=fixtures.LiveBroadcastTests.setUp
    request=fixtures.LiveBroadcastTests.request
    create=fixtures.LiveBroadcastTests.create
    join=fixtures.LiveBroadcastTests.join

    def event(self,row,p,user=None):
        return self.request(f'/api/live/{row.pk}/events',p,user)

    def test_canonical_frame_in_host_card_pinned_gift_and_supporter(self):
        row=self.create();row.gifts_enabled=True;row.save(update_fields=['gifts_enabled'])
        self.join(row,self.viewer)
        for u in (self.owner,self.viewer):
            BenefitGrant.objects.create(user=u,actor=self.owner,kind='frame',value=110,expires_at=timezone.now()+timedelta(days=1))
            Profile.objects.filter(user=u).update(selected_frame=110)
        self.assertEqual(self.request(f'/api/live/{row.pk}',user=self.viewer).json()['owner_frame'],110)
        self.assertEqual(self.event(row,{'action':'comment','text':'Synthetic pinned comment'},self.viewer).status_code,200)
        comment=LiveComment.objects.get(broadcast=row,user=self.viewer)
        self.assertEqual(self.event(row,{'action':'pin_comment','comment_id':comment.pk}).status_code,200)
        data={'action':'gift','gift_code':'rose','price_cents':100,'confirmed':True,
              'request_key':str(uuid.uuid4()),'recipient_id':self.owner.pk}
        self.assertEqual(self.event(row,data,self.viewer).status_code,200)
        result=self.request(f'/api/live/{row.pk}/events',user=self.viewer).json()
        self.assertEqual(result['pinned_comment']['selected_frame'],110)
        self.assertEqual(result['gift_events'][0]['sender_identity']['selected_frame'],110)
        self.assertEqual(result['gift_events'][0]['recipient_identity']['selected_frame'],110)
        self.assertEqual(result['top_supporters'][0]['selected_frame'],110)
        self.assertNotIn('owned_frames',result['gift_events'][0]['sender_identity'])
        BenefitGrant.objects.filter(user=self.viewer,kind='frame').update(expires_at=timezone.now()-timedelta(seconds=1))
        result=self.request(f'/api/live/{row.pk}/events',user=self.viewer).json()
        self.assertEqual(result['pinned_comment']['selected_frame'],0)
        self.assertEqual(result['gift_events'][0]['sender_identity']['selected_frame'],0)
        self.assertEqual(result['top_supporters'][0]['selected_frame'],0)
        self.assertEqual(FinancialOperation.objects.filter(kind='live_gift').count(),1)

    def test_comment_flood_bound_and_refunded_admission_rejected(self):
        row=self.create(True);self.join(row,self.viewer)
        for n in range(5):
            self.assertEqual(self.event(row,{'action':'comment','text':f'Synthetic message {n}'},self.viewer).status_code,200)
        self.assertEqual(self.event(row,{'action':'comment','text':'Too many'},self.viewer).status_code,429)
        self.assertEqual(LiveComment.objects.filter(broadcast=row,user=self.viewer).count(),5)
        admission=LiveAdmission.objects.get(broadcast=row,user=self.viewer)
        from . import finance
        finance.refund(admission.operation,'Synthetic test only')
        self.assertEqual(self.event(row,{'action':'comment','text':'Refunded'},self.viewer).status_code,403)
        self.assertEqual(LiveComment.objects.filter(broadcast=row,user=self.viewer).count(),5)
