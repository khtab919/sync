"""Verify canonical non-live public face projections retain existing permissions."""
from datetime import timedelta
from django.test import TestCase, override_settings
from django.utils import timezone
from . import test_live as fixtures
from .models import BenefitGrant, Profile, Reel, UserBlock, UserNotification

@override_settings(SECURE_SSL_REDIRECT=False)
class RecoveredPublicFaceTests(TestCase):
    setUp=fixtures.LiveBroadcastTests.setUp
    request=fixtures.LiveBroadcastTests.request

    def grant(self,user):
        BenefitGrant.objects.create(user=user,actor=self.owner,kind='frame',value=110,expires_at=timezone.now()+timedelta(days=1))
        Profile.objects.filter(user=user).update(selected_frame=110)

    def test_peer_and_publication_comment_frame_current_and_privacy_preserved(self):
        self.grant(self.viewer)
        peer=self.request(f'/api/messages/{self.viewer.pk}',user=self.owner).json()['peer']
        self.assertEqual(peer['selected_frame'],110)
        reel=Reel.objects.create(owner=self.owner,approved=True,active=True,video_url='https://example.invalid/video',caption='Synthetic')
        path=f'/api/publications/reel/{reel.pk}/comments'
        response=self.request(path,{'body':'Synthetic comment'},self.viewer)
        self.assertEqual(response.status_code,200,response.content)
        identity=response.json()['items'][0]
        self.assertEqual((identity['selected_frame'],identity['user_id']),(110,self.viewer.pk))
        self.assertNotIn('owned_frames',identity)
        BenefitGrant.objects.filter(user=self.viewer,kind='frame').update(expires_at=timezone.now()-timedelta(seconds=1))
        self.assertEqual(self.request(path,user=self.owner).json()['items'][0]['selected_frame'],0)
        UserBlock.objects.create(user=self.owner,blocked=self.viewer)
        self.assertEqual(self.request(path,user=self.owner).json()['items'],[])

    def test_follow_notice_actor_only_when_authorized_and_content_owner_current(self):
        self.grant(self.viewer);self.grant(self.owner)
        self.assertEqual(self.request(f'/api/creators/{self.owner.pk}/follow',{'enabled':True},self.viewer).status_code,200)
        follow=next(r for r in self.request('/api/notifications').json()['items'] if r['kind']=='follow')
        self.assertEqual(follow['actor']['selected_frame'],110)
        self.assertEqual(follow['actor']['user_id'],self.viewer.pk)
        self.assertFalse(any('actor' in r for r in self.request('/api/notifications',user=self.other).json()['items']))
        UserBlock.objects.create(user=self.owner,blocked=self.viewer)
        follow=next(r for r in self.request('/api/notifications').json()['items'] if r['kind']=='follow')
        self.assertNotIn('actor',follow)
        reel=Reel.objects.create(owner=self.owner,approved=True,active=True,video_url='https://example.invalid/video',caption='Synthetic')
        item=next(r for r in self.request(f'/api/creators/{self.owner.pk}/content',user=self.other).json()['items'] if r['kind']=='reel' and r['id']==reel.pk)
        self.assertEqual(item['selected_frame'],110)
