"""Synthetic account-only follow and private notification regression tests."""
from datetime import timedelta
from unittest.mock import patch

from django.test import TestCase, override_settings
from django.utils import timezone

from .tests import ApiTests
from .models import BenefitGrant, Follow, Profile, PushDelivery, PushDevice, UserBlock, UserNotification
from .views import ApiError, record_follow
from .push import send_one


@override_settings(SECURE_SSL_REDIRECT=False)
class FollowNoticeTests(TestCase):
    post=ApiTests.post

    def setUp(self):
        ApiTests.setUp(self)
        self.path=f'/api/creators/{self.creator.pk}/follow'
        self.recipient_device=PushDevice.objects.create(user=self.creator,token='synthetic-recipient-device')
        self.sender_device=PushDevice.objects.create(user=self.user,token='synthetic-sender-device')

    def notices(self,token):
        return self.client.get('/api/notifications',HTTP_AUTHORIZATION='Bearer '+token).json()['items']

    def test_retry_creates_one_notice_one_outbox_for_actual_recipient(self):
        grant=BenefitGrant.objects.create(user=self.user,actor=self.creator,kind='frame',
            value=110,reason='Synthetic QA entitlement',expires_at=timezone.now()+timedelta(days=1))
        Profile.objects.filter(user=self.user).update(selected_frame=110,display_name='QA Follower')
        for _ in range(2):
            result=self.post(self.path,{'enabled':True})
            self.assertEqual(result.status_code,200)
            self.assertTrue(result.json()['following'])
        self.assertEqual(Follow.objects.count(),1)
        self.assertEqual(UserNotification.objects.filter(kind='follow').count(),1)
        self.assertEqual(PushDelivery.objects.count(),1)
        push=PushDelivery.objects.get()
        self.assertEqual(push.device_id,self.recipient_device.pk)
        self.assertEqual(push.recipient_id,self.creator.pk)
        self.assertEqual(push.category,'follow')
        self.assertEqual(push.target,str(self.user.pk))
        self.assertEqual(self.notices(self.token),[])
        item=self.notices(self.creator_token)[0]
        self.assertEqual(item['actor']['user_id'],self.user.pk)
        self.assertEqual(item['actor']['name'],'QA Follower')
        self.assertEqual(item['actor']['selected_frame'],110)
        self.assertFalse(item['actor']['following'])
        self.assertNotIn('owned_frames',item['actor'])
        grant.expires_at=timezone.now()-timedelta(seconds=1)
        grant.save(update_fields=['expires_at'])
        self.assertEqual(self.notices(self.creator_token)[0]['actor']['selected_frame'],0)
        self.assertEqual(self.post(f'/api/creators/{self.user.pk}/follow',{'enabled':True}, self.creator_token).status_code,200)
        self.assertTrue(self.notices(self.creator_token)[0]['actor']['following'])

    def test_self_invalid_blocked_and_unfollow_do_not_create_extra_notice(self):
        self.assertEqual(self.post(f'/api/creators/{self.user.pk}/follow',{'enabled':True}).status_code,404)
        with self.assertRaises(ApiError):
            record_follow(self.user,self.user)
        self.assertEqual(self.post(self.path,{'enabled':'true'}).status_code,400)
        UserBlock.objects.create(user=self.creator,blocked=self.user)
        self.assertEqual(self.post(self.path,{'enabled':True}).status_code,404)
        with self.assertRaises(ApiError):
            record_follow(self.user,self.creator)
        self.assertFalse(UserNotification.objects.exists())
        self.assertFalse(PushDelivery.objects.exists())
        UserBlock.objects.all().delete()
        self.assertEqual(self.post(self.path,{'enabled':True}).status_code,200)
        for _ in range(2):
            self.assertFalse(self.post(self.path,{'enabled':False}).json()['following'])
        self.assertEqual(UserNotification.objects.filter(kind='follow').count(),1)
        self.assertEqual(PushDelivery.objects.count(),1)
        with patch.dict('os.environ',{'FCM_PROJECT_ID':'synthetic-only'}), patch('core.push.urlopen') as network:
            self.assertTrue(send_one())
            network.assert_not_called()
        self.assertTrue(PushDelivery.objects.get().failed)

    def test_blocked_follow_notice_hides_profile_and_reference(self):
        self.assertEqual(self.post(self.path,{'enabled':True}).status_code,200)
        UserBlock.objects.create(user=self.creator,blocked=self.user)
        item=self.notices(self.creator_token)[0]
        self.assertNotIn('actor',item)
        self.assertEqual(item['reference'],'')
        self.assertEqual(item['body'],'لم يعد الحساب متاحًا')
