"""No-schema 39/40 compatibility and reel privacy regression; synthetic only."""
import json
from datetime import date
from django.contrib.auth import get_user_model
from django.test import TestCase, override_settings
from .admin_test_support import issue_token
from .models import (Profile, Wallet, Reel, ReelLike, ReelPreference, UploadedMedia,
                     PublicationComment, UserBlock, Report)


@override_settings(SECURE_SSL_REDIRECT=False)
class ReelNoSchemaCompatibilityTests(TestCase):
    @classmethod
    def setUpTestData(cls):
        User=get_user_model()
        cls.owner=User.objects.create_user('compat-reel-owner')
        cls.viewer=User.objects.create_user('compat-reel-viewer')
        cls.other=User.objects.create_user('compat-reel-other')
        for user in [cls.owner,cls.viewer,cls.other]:
            Profile.objects.create(user=user,date_of_birth=date(1990,1,1),display_name='Synthetic fixture',publishing_allowed=True)
            Wallet.objects.create(user=user)
        cls.reel=Reel.objects.create(owner=cls.owner,approved=True,active=True,caption='Synthetic caption',video_url='https://fixture.invalid/video.mp4')
    def setUp(self):
        self.tokens={u.pk:issue_token(u) for u in [self.owner,self.viewer,self.other]}
    def req(self,user,path,body=None):
        kw={'HTTP_AUTHORIZATION':'Bearer '+self.tokens[user.pk]}
        if body is None:return self.client.get(path,**kw)
        return self.client.post(path,data=json.dumps(body),content_type='application/json',**kw)
    def action(self,action,enabled=None,seconds=None):
        data={'action':action}
        if enabled is not None:data['enabled']=enabled
        if seconds is not None:data['seconds']=seconds
        return self.req(self.viewer,f'/api/reels/{self.reel.pk}/action',data)
    def report(self,user=None):
        return self.req(user or self.viewer,'/api/reports',{'target_type':'reel','target_id':self.reel.pk,'reason':'Synthetic reason'})
    def feed(self):
        return self.req(self.viewer,f'/api/reels?reel_id={self.reel.pk}').json()['items']
    def test_39_ordinary_publish_and_40_booking_capability_off_never_silent(self):
        choices=self.req(self.owner,'/api/reels?booking_choices=1').json()
        self.assertEqual(choices,{'booking_choices_version':1,'enabled':False,'items':[]})
        upload=UploadedMedia.objects.create(owner=self.owner,purpose='reel',mime='video/mp4',size=123)
        payload={'media_id':str(upload.pk),'price_cents':0,'caption':'Synthetic new caption','owner_only':False,'comments_allowed':True}
        before=Reel.objects.count()
        bad=self.req(self.owner,'/api/reels',dict(payload,booking_service_id=91))
        self.assertEqual(bad.status_code,503)
        self.assertEqual(Reel.objects.count(),before)
        good=self.req(self.owner,'/api/reels',payload)
        self.assertEqual(good.status_code,201,good.content)
        row=self.req(self.viewer,'/api/reels?reel_id='+str(good.json()['id'])).json()['items'][0]
        self.assertEqual(row['caption'],payload['caption'])
        self.assertFalse(row.get('booking_service'))
    def test_save_hide_unhide_and_watch_authoritative(self):
        self.assertEqual(self.action('saved',True).json(),{'saved':True,'hidden':False})
        self.assertEqual(self.action('hidden',True).json(),{'saved':True,'hidden':True})
        self.assertEqual(self.feed(),[])
        self.assertEqual(self.action('hidden',False).json(),{'saved':True,'hidden':False})
        self.assertEqual(self.action('saved',False).json(),{'saved':False,'hidden':False})
        self.assertEqual(self.action('watch',seconds=3).status_code,200)
        self.assertEqual(self.action('watch',seconds=1).status_code,200)
        self.assertEqual(ReelPreference.objects.get().watch_seconds,3)
        self.assertEqual(self.feed()[0]['view_count'],1)
    def test_like_idempotent_and_actual_comment_count(self):
        like=f'/api/reels/{self.reel.pk}/like'
        for _ in range(2):
            r=self.req(self.viewer,like,{'enabled':True})
            self.assertEqual(r.json(),{'reel_id':self.reel.pk,'liked':True,'like_count':1})
        self.assertEqual(ReelLike.objects.count(),1)
        self.assertEqual(self.req(self.owner,like,{'enabled':True}).status_code,403)
        comment=f'/api/publications/reel/{self.reel.pk}/comments'
        self.assertEqual(self.req(self.viewer,comment).json()['comment_count'],0)
        self.assertEqual(self.req(self.viewer,comment,{'body':'Synthetic comment'}).json()['comment_count'],1)
        PublicationComment.objects.create(kind='reel',item_id=self.reel.pk,user=self.other,body='Synthetic hidden')
        block=UserBlock.objects.create(user=self.viewer,blocked=self.other)
        self.assertEqual(self.feed()[0]['comment_count'],1)
        self.assertEqual(self.req(self.viewer,comment).json()['comment_count'],1)
        block.delete()
        self.assertEqual(self.feed()[0]['comment_count'],2)
        for _ in range(2):
            self.assertEqual(self.req(self.viewer,like,{'enabled':False}).json()['like_count'],0)
    def test_private_inactive_unapproved_and_blocked_deny_all_nonowner_actions(self):
        for key,val in [('owner_only',True),('active',False),('approved',False)]:
            prev=getattr(self.reel,key)
            Reel.objects.filter(pk=self.reel.pk).update(**{key:val})
            self.assertEqual(self.feed(),[],key)
            self.assertEqual(self.action('saved',True).status_code,404,key)
            self.assertEqual(self.action('hidden',True).status_code,404,key)
            self.assertEqual(self.action('watch',seconds=3).status_code,404,key)
            self.assertEqual(self.req(self.viewer,f'/api/reels/{self.reel.pk}/like',{'enabled':True}).status_code,404,key)
            self.assertEqual(self.req(self.viewer,f'/api/publications/reel/{self.reel.pk}/comments').status_code,404,key)
            self.assertEqual(self.report().status_code,404,key)
            self.assertEqual(self.client.get('/s/reel/'+str(self.reel.pk)).status_code,404,key)
            Reel.objects.filter(pk=self.reel.pk).update(**{key:prev})
        block=UserBlock.objects.create(user=self.owner,blocked=self.viewer)
        self.assertEqual(self.feed(),[])
        self.assertEqual(self.action('saved',True).status_code,404)
        self.assertEqual(self.report().status_code,404)
        block.delete()
        self.assertFalse(ReelPreference.objects.exists())
        self.assertFalse(ReelLike.objects.exists())
        self.assertFalse(Report.objects.exists())
    def test_report_requires_visible_other_reel_and_share_is_free_public_only(self):
        self.assertEqual(self.report(self.owner).status_code,404)
        self.assertEqual(self.action('hidden',True).status_code,200)
        self.assertEqual(self.report().status_code,404)
        self.assertEqual(self.action('hidden',False).status_code,200)
        self.assertEqual(self.report().status_code,201)
        self.assertEqual(Report.objects.get().target_id,self.reel.pk)
        path='/s/reel/'+str(self.reel.pk)
        self.assertEqual(self.client.get(path).status_code,200)
        Reel.objects.filter(pk=self.reel.pk).update(price_cents=100)
        self.assertEqual(self.feed()[0]['share_url'],'')
        self.assertEqual(self.client.get(path).status_code,404)
