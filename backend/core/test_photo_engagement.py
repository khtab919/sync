"""Synthetic-only checks for public/paid photo engagement and share authorization."""
import json
from datetime import date
import uuid
from unittest.mock import patch
from django.contrib.auth import get_user_model
from django.test import TestCase, override_settings
from .admin_test_support import issue_token
from .models import (PaidPost, PhotoLike, Profile, UploadedMedia, UserBlock, Wallet,
                     PublicationComment, Reel, ReelPreference, ContentUnlock, FinancialOperation)
from .paid_content import reel_json


@override_settings(SECURE_SSL_REDIRECT=False)
class PhotoEngagementTests(TestCase):
    @classmethod
    def setUpTestData(cls):
        User=get_user_model()
        cls.owner=User.objects.create_user('photo-owner')
        cls.viewer=User.objects.create_user('photo-viewer')
        cls.other=User.objects.create_user('photo-other')
        for user in [cls.owner,cls.viewer,cls.other]:
            Profile.objects.create(user=user,date_of_birth=date(1990,1,1),display_name='Synthetic '+user.username,
                                   identity_verified=user==cls.owner)
            Wallet.objects.create(user=user)
        original=UploadedMedia.objects.create(owner=cls.owner,purpose='paid_photo',mime='image/jpeg',size=20)
        preview=UploadedMedia.objects.create(owner=cls.owner,purpose='paid_preview',mime='image/jpeg',size=20)
        cls.post=PaidPost.objects.create(owner=cls.owner,media=original,preview=preview,price_cents=0,caption='synthetic caption only')
    def setUp(self):
        flag=patch.dict("os.environ",{"RELAXIA_PHOTO_ENGAGEMENT_ENABLED":"1"})
        flag.start(); self.addCleanup(flag.stop)
        self.tokens={u.pk:issue_token(u) for u in [self.owner,self.viewer,self.other]}
    def req(self,user,path,method='GET',payload=None):
        kwargs={'HTTP_AUTHORIZATION':'Bearer '+self.tokens[user.pk]}
        if method=='GET':return self.client.get(path,**kwargs)
        return self.client.post(path,data=json.dumps(payload),content_type='application/json',**kwargs)
    @property
    def like_path(self):return f'/api/paid-posts/{self.post.pk}/like'
    @property
    def detail_path(self):return f'/api/paid-posts/{self.post.pk}'
    @property
    def share_path(self):return f'/s/photo/{self.post.pk}'

    def test_default_off_does_not_create_or_delete_reactions_or_expose_unavailable_counts(self):
        PhotoLike.objects.create(user=self.viewer,post=self.post)
        with patch.dict("os.environ",{"RELAXIA_PHOTO_ENGAGEMENT_ENABLED":""}):
            row=self.req(self.viewer,"/api/paid-posts").json()["items"][0]
            self.assertEqual(row["engagement_version"],0)
            self.assertFalse(row["can_like"])
            self.assertNotIn("like_count",row)
            self.assertEqual(row["share_url"],"")
            self.assertEqual(self.req(self.viewer,self.like_path,"POST",{"enabled":False}).status_code,503)
            self.assertEqual(self.req(self.viewer,self.detail_path).status_code,404)
            self.assertEqual(self.client.get(self.share_path).status_code,404)
            self.assertEqual(PhotoLike.objects.count(),1)

    def test_idempotent_like_unlike_and_counts(self):
        for _ in range(3):
            response=self.req(self.viewer,self.like_path,'POST',{'enabled':True})
            self.assertEqual(response.status_code,200,response.content)
            self.assertEqual(response.json(),{'liked':True,'like_count':1})
        self.assertEqual(PhotoLike.objects.count(),1)
        response=self.req(self.other,self.like_path,'POST',{'enabled':True})
        self.assertEqual(response.json()['like_count'],2)
        for _ in range(2):
            result=self.req(self.viewer,self.like_path,'POST',{'enabled':False})
            self.assertEqual(result.json(),{'liked':False,'like_count':1})
        self.assertEqual(PhotoLike.objects.count(),1)
        self.assertEqual(self.req(self.owner,self.like_path,'POST',{'enabled':True}).status_code,403)
        self.assertEqual(self.req(self.viewer,self.like_path,'POST',{'enabled':1}).status_code,400)
        self.assertEqual(self.client.post(self.like_path,data='{"enabled":true}',content_type='application/json').status_code,401)

    def test_actual_feed_counts_and_public_identity(self):
        PhotoLike.objects.create(user=self.viewer,post=self.post)
        PhotoLike.objects.create(user=self.other,post=self.post)
        PublicationComment.objects.create(user=self.other,kind='photo',item_id=self.post.pk,body='synthetic')
        PublicationComment.objects.create(user=self.viewer,kind='photo',item_id=self.post.pk,body='synthetic')
        UserBlock.objects.create(user=self.viewer,blocked=self.other)
        row=self.req(self.viewer,'/api/paid-posts').json()['items'][0]
        self.assertEqual(row['owner_name'],'Synthetic photo-owner')
        self.assertEqual(row['owner_public_id'],self.owner.profile.public_id)
        self.assertTrue(row['identity_verified'])
        self.assertEqual(row['like_count'],1)
        self.assertTrue(row['liked'])
        self.assertEqual(row['comment_count'],1)
        comments=self.req(self.viewer,f'/api/publications/photo/{self.post.pk}/comments').json()
        self.assertEqual(comments['comment_count'],1)
        self.assertEqual(len(comments['items']),1)

    def test_paid_locked_private_and_bidirectional_blocks(self):
        self.post.price_cents=100;self.post.save(update_fields=['price_cents'])
        self.assertEqual(self.req(self.viewer,self.like_path,'POST',{'enabled':True}).status_code,403)
        row=self.req(self.viewer,'/api/paid-posts').json()['items'][0]
        self.assertTrue(row['locked']);self.assertFalse(row['can_like']);self.assertEqual(row['share_url'],'')
        self.assertEqual(self.req(self.viewer,self.detail_path).status_code,404)
        self.assertEqual(self.client.get(self.share_path).status_code,404)
        self.post.price_cents=0;self.post.owner_only=True;self.post.save(update_fields=['price_cents','owner_only'])
        self.assertEqual(self.req(self.viewer,self.like_path,'POST',{'enabled':True}).status_code,404)
        self.assertEqual(self.client.get(self.share_path).status_code,404)
        self.post.owner_only=False;self.post.save(update_fields=['owner_only'])
        UserBlock.objects.create(user=self.owner,blocked=self.viewer)
        self.assertEqual(self.req(self.viewer,self.like_path,'POST',{'enabled':True}).status_code,404)
        self.assertEqual(self.req(self.viewer,self.detail_path).status_code,404)
        self.assertEqual(PhotoLike.objects.count(),0)

    def test_settled_buyer_can_like_but_not_share_paid_original(self):
        self.post.price_cents=100;self.post.save(update_fields=['price_cents'])
        Wallet.objects.filter(user=self.viewer).update(balance_cents=1000)
        path=f'/api/content/photo/{self.post.pk}/unlock'
        unlock=self.req(self.viewer,path,'POST',{'price_cents':100,'request_key':str(uuid.uuid4())})
        self.assertEqual(unlock.status_code,200,unlock.content)
        before=Wallet.objects.get(user=self.viewer).balance_cents
        self.assertEqual(self.req(self.viewer,self.like_path,'POST',{'enabled':True}).status_code,200)
        row=self.req(self.viewer,'/api/paid-posts').json()['items'][0]
        self.assertTrue(row['liked'])
        self.assertEqual(row['share_url'],'')
        self.assertEqual(Wallet.objects.get(user=self.viewer).balance_cents,before)
        self.assertEqual(ContentUnlock.objects.filter(post=self.post,buyer=self.viewer).count(),1)

    def test_public_share_only_canonical_reference_and_current_visibility(self):
        row=self.req(self.viewer,self.detail_path).json()['item']
        self.assertEqual(row['share_url'],'http://testserver'+self.share_path)
        landing=self.client.get(self.share_path)
        self.assertEqual(landing.status_code,200)
        self.assertIn(f'intent://photo/{self.post.pk}',landing.content.decode())
        self.assertNotIn(self.post.caption,landing.content.decode())
        self.assertNotIn(str(self.post.media_id),landing.content.decode())
        self.assertEqual(landing.headers['Cache-Control'],'no-store')
        self.assertEqual(self.client.get(self.detail_path).status_code,401)
        self.post.active=False;self.post.save(update_fields=['active'])
        self.assertEqual(self.client.get(self.share_path).status_code,404)
        self.assertEqual(self.req(self.viewer,self.detail_path).status_code,404)
        self.assertNotIn('share_count',row)

    def test_reel_preview_and_recorded_unique_view_count(self):
        raw=UploadedMedia.objects.create(owner=self.owner,purpose='offer',mime='image/jpeg',size=20)
        reel=Reel.objects.create(owner=self.owner,video_url='https://example.invalid/v',preview=raw,
                                 price_cents=100,active=True,approved=True)
        row=self.req(self.viewer,'/api/reels').json()['items'][0]
        self.assertFalse(row['preview_safe']);self.assertEqual(row['preview_url'],'')
        reel.price_cents=0;reel.save(update_fields=['price_cents'])
        ReelPreference.objects.create(user=self.owner,reel=reel,watch_seconds=180)
        ReelPreference.objects.create(user=self.viewer,reel=reel,watch_seconds=3)
        ReelPreference.objects.create(user=self.other,reel=reel,watch_seconds=2)
        row=self.req(self.viewer,'/api/reels').json()['items'][0]
        self.assertTrue(row['preview_safe'])
        self.assertEqual(row['view_count'],1)
        self.assertEqual(row['view_count_kind'],'signed_in_watch_3s')

# PostgreSQL concurrency test; SQLite cannot prove row-level serialization.
from concurrent.futures import ThreadPoolExecutor
from threading import Barrier
from unittest import skipUnless
from django.db import connection, close_old_connections
from django.test import TransactionTestCase, Client

@skipUnless(connection.vendor=='postgresql','Requires PostgreSQL row-level locking')
@override_settings(SECURE_SSL_REDIRECT=False)
class ConcurrentPhotoLikeTests(TransactionTestCase):
    def setUp(self):
        flag=patch.dict("os.environ",{"RELAXIA_PHOTO_ENGAGEMENT_ENABLED":"1"})
        flag.start();self.addCleanup(flag.stop)
    def test_two_duplicate_requests_commit_one_real_like(self):
        User=get_user_model()
        owner=User.objects.create_user('concurrent-photo-owner')
        viewer=User.objects.create_user('concurrent-photo-viewer')
        for user in (owner,viewer):
            Profile.objects.create(user=user,date_of_birth=date(1990,1,1))
            Wallet.objects.create(user=user)
        media=UploadedMedia.objects.create(owner=owner,purpose='paid_photo',mime='image/jpeg',size=20)
        preview=UploadedMedia.objects.create(owner=owner,purpose='paid_preview',mime='image/jpeg',size=20)
        photo=PaidPost.objects.create(owner=owner,media=media,preview=preview,price_cents=0)
        token=issue_token(viewer)
        barrier=Barrier(2)
        def send():
            close_old_connections()
            try:
                barrier.wait(timeout=10)
                r=Client().post(f'/api/paid-posts/{photo.pk}/like',data='{"enabled":true}',
                                content_type='application/json',HTTP_AUTHORIZATION='Bearer '+token)
                return r.status_code,r.json()
            finally:
                close_old_connections()
        with ThreadPoolExecutor(max_workers=2) as pool:
            results=list(pool.map(lambda _:send(),range(2)))
        self.assertEqual(results,[(200,{'liked':True,'like_count':1})]*2)
        self.assertEqual(PhotoLike.objects.filter(post=photo,user=viewer).count(),1)
