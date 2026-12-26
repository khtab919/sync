import io
import shutil
import subprocess
import tempfile
from pathlib import Path
from unittest.mock import patch

from PIL import Image
from django.core.files.base import ContentFile
from django.core.management import call_command
from django.test import TestCase,override_settings
from django.contrib.auth import get_user_model
from .admin_test_support import issue_token
from .models import UploadedMedia,Reel,Profile,Wallet
from .management.commands.backfill_public_reel_covers import actual_frame,cover_one

@override_settings(SECURE_SSL_REDIRECT=False)
class PublicReelCoverTests(TestCase):
    def setUp(self):
        self.directory=tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        self.settings_override=override_settings(MEDIA_ROOT=self.directory.name)
        self.settings_override.enable();self.addCleanup(self.settings_override.disable)
        self.owner=get_user_model().objects.create_user('synthetic_reel_owner',password='TestOnly!123')
        self.viewer=get_user_model().objects.create_user('synthetic_reel_viewer',password='TestOnly!123')
        for u in (self.owner,self.viewer):Profile.objects.create(user=u);Wallet.objects.create(user=u)
        self.token=issue_token(self.viewer)

    def original(self,contents=b'fixture-video',owner=None):
        m=UploadedMedia(owner=owner or self.owner,purpose='reel',mime='video/mp4',size=len(contents))
        m.file.save('fixture.mp4',ContentFile(contents),save=False);m.save()
        return m

    def row(self,media=None,**kwargs):
        defaults=dict(owner=self.owner,media=self.original() if media is None else media,
                      approved=True,active=True,owner_only=False,price_cents=0)
        defaults.update(kwargs)
        return Reel.objects.create(**defaults)

    def listing(self):
        return self.client.get('/api/reels',HTTP_AUTHORIZATION='Bearer '+self.token).json()['items']

    @staticmethod
    def jpeg():
        b=io.BytesIO();Image.new('RGB',(64,96),'#3256ac').save(b,format='JPEG');return b.getvalue()

    def test_dry_run_reads_no_frames_and_excludes_private_paid_unapproved_inactive_or_wrong_owner(self):
        valid=self.row()
        for flags in ({'price_cents':10},{'owner_only':True},{'approved':False},{'active':False}):
            self.row(**flags)
        self.row(media=self.original(owner=self.viewer))
        self.row(media=self.original(b'')) # no source bytes
        with patch('core.management.commands.backfill_public_reel_covers.actual_frame') as frame:
            output=io.StringIO();call_command('backfill_public_reel_covers',stdout=output)
            frame.assert_not_called()
            self.assertIn('selected=1',output.getvalue())
        self.assertFalse(Reel.objects.exclude(preview=None).exists())

    def test_apply_actual_jpeg_existing_fk_public_only_and_idempotent(self):
        if not shutil.which('ffmpeg'):self.skipTest('ffmpeg not installed')
        source=Path(self.directory.name)/'synthetic.mp4'
        subprocess.run(['ffmpeg','-nostdin','-v','error','-f','lavfi','-i','color=c=blue:s=144x256:d=1',
                        '-an','-c:v','libx264','-threads','1','-pix_fmt','yuv420p',str(source)],
                       timeout=15,check=True)
        row=self.row(self.original(source.read_bytes()))
        self.assertEqual(next(x for x in self.listing() if x['id']==row.pk)['preview_url'],'')
        self.assertEqual(cover_one(row.pk),'created')
        row.refresh_from_db()
        self.assertEqual(row.preview.purpose,'reel_cover')
        with row.preview.file.open('rb') as f:
            img=Image.open(f);self.assertEqual(img.format,'JPEG');self.assertTrue(img.width<=320 and img.height<=512)
            r,g,b=img.convert('RGB').getpixel((img.width//2,img.height//2));self.assertGreater(b,r+50)
        url=next(x for x in self.listing() if x['id']==row.pk)['preview_url']
        self.assertTrue(url);self.assertEqual(self.client.get(url).status_code,200)
        self.assertEqual(cover_one(row.pk),'skipped')
        row.price_cents=10;row.save(update_fields=['price_cents'])
        self.assertEqual(next(x for x in self.listing() if x['id']==row.pk)['preview_url'],'')
        self.assertEqual(self.client.get(url).status_code,403)
        row.price_cents=0;row.owner_only=True;row.save(update_fields=['price_cents','owner_only'])
        self.assertEqual(self.client.get(url).status_code,403)
        row.owner_only=False;row.active=False;row.save(update_fields=['owner_only','active'])
        self.assertEqual(self.client.get(url).status_code,403)

    def test_recheck_after_encode_refuses_changed_row(self):
        row=self.row()
        def revoked(_):
            Reel.objects.filter(pk=row.pk).update(price_cents=20)
            return self.jpeg()
        with patch('core.management.commands.backfill_public_reel_covers.actual_frame',side_effect=revoked):
            self.assertEqual(cover_one(row.pk),'skipped')
        row.refresh_from_db();self.assertIsNone(row.preview_id)
        self.assertEqual(UploadedMedia.objects.filter(purpose='reel_cover').count(),0)

    def test_corrupt_source_creates_no_derivative(self):
        row=self.row()
        with patch('core.management.commands.backfill_public_reel_covers.actual_frame',side_effect=ValueError):
            self.assertEqual(cover_one(row.pk),'failure')
        row.refresh_from_db();self.assertIsNone(row.preview_id)

    def test_photo_author_binds_public_owner_profile_and_fallback(self):
        from .models import PaidPost
        profile=Profile.objects.get(user=self.owner)
        profile.display_name='اسم حقيقي تجريبي'
        profile.avatar_url='https://example.invalid/api/media/12345678-1234-1234-1234-123456789abc'
        profile.identity_verified=True
        profile.save()
        media=UploadedMedia(owner=self.owner,purpose='paid_photo',mime='image/jpeg',size=len(self.jpeg()))
        media.file.save('photo.jpg',ContentFile(self.jpeg()),save=False);media.save()
        preview=UploadedMedia(owner=self.owner,purpose='paid_preview',mime='image/jpeg',size=len(self.jpeg()))
        preview.file.save('preview.jpg',ContentFile(self.jpeg()),save=False);preview.save()
        PaidPost.objects.create(owner=self.owner,media=media,preview=preview,price_cents=0)
        def fetch():
            return self.client.get('/api/paid-posts',HTTP_AUTHORIZATION='Bearer '+self.token).json()['items'][0]
        data=fetch()
        self.assertEqual(data['owner_name'],'اسم حقيقي تجريبي')
        self.assertEqual(data['owner_avatar_url'],profile.avatar_url)
        self.assertEqual(data['owner_public_id'],profile.public_id)
        self.assertEqual(data['owner_id'],self.owner.pk)
        self.assertTrue(data['identity_verified'])
        self.assertNotIn('username',data);self.assertNotIn('email',data);self.assertNotIn('phone',data)
        for value in ('member_1234567890abcdef','hidden@example.invalid','+123 456 7890',''):
            Profile.objects.filter(pk=profile.pk).update(display_name=value)
            self.assertEqual(fetch()['owner_name'],'ID: '+profile.public_id)
