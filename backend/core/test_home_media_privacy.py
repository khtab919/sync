"""Inconsistent historical privacy flags must fail closed; synthetic fixtures only."""
import tempfile
from datetime import date
from django.core.files.base import ContentFile
from django.contrib.auth import get_user_model
from django.test import TestCase,override_settings
from .admin_test_support import issue_token
from .models import Profile,Wallet,UploadedMedia,Reel,PaidPost

@override_settings(SECURE_SSL_REDIRECT=False)
class HomeMediaPrivacyTests(TestCase):
    def setUp(self):
        self.temp=tempfile.TemporaryDirectory();self.addCleanup(self.temp.cleanup)
        self.override=override_settings(MEDIA_ROOT=self.temp.name);self.override.enable();self.addCleanup(self.override.disable)
        self.author=get_user_model().objects.create_user('synthetic_home_author')
        self.viewer=get_user_model().objects.create_user('synthetic_home_viewer')
        for u in (self.author,self.viewer):
            Profile.objects.create(user=u,date_of_birth=date(1990,1,1));Wallet.objects.create(user=u)
        self.viewer_token=issue_token(self.viewer);self.author_token=issue_token(self.author)
    def upload(self,purpose,mime='video/mp4',content=b'synthetic'):
        u=UploadedMedia(owner=self.author,purpose=purpose,mime=mime,size=len(content))
        u.file.save('fixture',ContentFile(content),save=False);u.save();return u
    def req(self,path,owner=False):
        return self.client.get(path,HTTP_AUTHORIZATION='Bearer '+(self.author_token if owner else self.viewer_token))
    def reel(self,media,**kw):
        data=dict(owner=self.author,media=media,approved=True,active=True,price_cents=0,owner_only=False)
        data.update(kw);return Reel.objects.create(**data)
    def test_inconsistent_private_free_reel_never_public_but_owner_can_open(self):
        raw=self.upload('reel');preview=self.upload('reel_cover','image/jpeg')
        row=self.reel(raw,preview=preview,owner_only=True)
        self.assertEqual(self.client.get('/api/media/'+str(raw.pk)).status_code,403)
        self.assertEqual(self.client.get('/api/media/'+str(preview.pk)).status_code,403)
        self.assertEqual(self.req('/api/reels').json()['items'],[])
        self.assertEqual(self.req('/api/reels?reel_id='+str(row.pk)).json()['items'],[])
        owner=self.req('/api/reels?reel_id='+str(row.pk),True).json()['items'][0]
        self.assertEqual(owner['share_url'],'')
        self.assertEqual(self.client.get(owner['video_url']).status_code,200)
        self.assertEqual(self.client.post('/api/reels/'+str(row.pk)+'/like',
            data='{"enabled":true}',content_type='application/json',HTTP_AUTHORIZATION='Bearer '+self.viewer_token).status_code,404)
    def test_inconsistent_private_photo_preview_not_public(self):
        photo=self.upload('paid_photo','image/jpeg');preview=self.upload('paid_preview','image/jpeg')
        PaidPost.objects.create(owner=self.author,media=photo,preview=preview,
                                active=True,owner_only=True,price_cents=0)
        self.assertEqual(self.client.get('/api/media/'+str(preview.pk)).status_code,403)
        self.assertEqual(self.req('/api/paid-posts').json()['items'],[])
    def test_public_reel_still_has_media_share_and_valid_range_missing_file_fails_closed(self):
        raw=self.upload('reel',content=b'0123456789')
        row=self.reel(raw)
        self.assertTrue(self.req('/api/reels').json()['items'][0]['share_url'].endswith('/s/reel/'+str(row.pk)))
        path='/api/media/'+str(raw.pk)
        r=self.client.get(path,HTTP_RANGE='bytes=2-4')
        self.assertEqual(r.status_code,206);self.assertEqual(b''.join(r.streaming_content),b'234')
        self.assertEqual(self.client.get(path,HTTP_RANGE='bytes='+('9'*5000)+'-').status_code,416)
        raw.file.storage.delete(raw.file.name)
        self.assertEqual(self.client.get(path).status_code,404)
