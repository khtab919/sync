import os
import tempfile
from datetime import timedelta
from unittest.mock import patch
from django.contrib.auth import get_user_model
from django.core.files.base import ContentFile
from django.test import TestCase, Client, override_settings
from django.utils import timezone
from .models import Profile, Wallet, SessionToken, Service, Reel, UploadedMedia, UserBlock, PaidPost, LiveBroadcast, LivePK
from .web_portal import KEY

HOST='relaxia-mobile-production.up.railway.app'
ENV={'RELAXIA_WEB_ENABLED':'1','RELAXIA_WEB_VERIFIED':'1','RELAXIA_WEB_PILOT_ONLY':'1'}
PASS='Synthetic-Only!832'
@override_settings(ALLOWED_HOSTS=[HOST,'testserver'], SECURE_SSL_REDIRECT=False)
class WebPortalTests(TestCase):
    def setUp(self):
        self.env=patch.dict(os.environ,ENV);self.env.start();self.addCleanup(self.env.stop)
        self.temp=tempfile.TemporaryDirectory();self.addCleanup(self.temp.cleanup)
        self.storage=override_settings(MEDIA_ROOT=self.temp.name);self.storage.enable();self.addCleanup(self.storage.disable)
        U=get_user_model()
        self.u=U.objects.create_user('web_fixture','web@example.invalid',PASS)
        self.v=U.objects.create_user('other_fixture','other@example.invalid',PASS)
        for u,n,c in [(self.u,'Test Member',1234),(self.v,'Test Other',56789)]:
            Profile.objects.create(user=u,display_name=n);Wallet.objects.create(user=u,balance_cents=c)
        os.environ['RELAXIA_WEB_PILOT_PUBLIC_ID']=self.u.profile.public_id
        self.c=Client(enforce_csrf_checks=True,HTTP_HOST=HOST)
    def get(self,path='/web/'):return self.c.get(path,secure=True)
    def csrf(self,view='login'):
        self.get('/web/?view='+view)
        if 'csrftoken' not in self.c.cookies: self.get('/web/?view=login')
        return self.c.cookies['csrftoken'].value
    def post(self,data,view='login'):
        data={**data,'csrfmiddlewaretoken':self.csrf(view)}
        return self.c.post('/web/',data,secure=True,HTTP_REFERER='https://'+HOST+'/web/?view='+view)
    def signin(self):return self.post({'action':'login','email':'web@example.invalid','password':PASS})
    def asset(self,purpose,mime='image/jpeg'):
        a=UploadedMedia(owner=self.v,purpose=purpose,size=12,mime=mime);a.file.save('synthetic.bin',ContentFile(b'synthetic-12'),save=False);a.save();return a
    def test_01_off_and_host_https_fail_closed(self):
        with patch.dict(os.environ,{'RELAXIA_WEB_ENABLED':'0'}):self.assertEqual(self.get().status_code,404)
        self.assertEqual(self.c.get('/web/',secure=False).status_code,404)
        self.assertEqual(self.c.get('/web/',secure=True,HTTP_HOST='testserver').status_code,404)
        self.assertContains(self.get(),'تحميل التطبيق');self.assertContains(self.get(),'إنشاء حساب');self.assertContains(self.get(),'تسجيل الدخول')
    def test_02_csrf_login_and_own_balance_no_token(self):
        self.assertEqual(self.c.post('/web/',{'action':'login','email':'web@example.invalid','password':PASS},secure=True).status_code,403)
        self.assertEqual(self.post({'action':'login','email':'web@example.invalid','password':'wrong'}).status_code,400)
        self.assertEqual(self.signin().status_code,302)
        response=self.get('/web/?view=profile');self.assertContains(response,'Test Member');self.assertContains(response,'1234');self.assertNotContains(response,'56789');self.assertNotContains(response,'web@example.invalid')
        session=self.c.session[KEY];self.assertNotContains(response,session['digest_marker']);self.assertNotIn('_auth_user_id',self.c.session);self.assertNotContains(response,'Bearer');self.assertIn('no-store',response['Cache-Control'])
    def test_03_logout_and_revoke_and_expiry(self):
        self.signin();marker=self.c.session[KEY]['marker'];self.assertEqual(self.post({'action':'logout'}).status_code,302)
        self.assertFalse(SessionToken.objects.filter(pk=marker).exists());self.assertNotContains(self.get(),'Test Member')
        self.signin();SessionToken.objects.filter(user=self.u).delete();self.assertNotContains(self.get(),'Test Member')
        self.signin();SessionToken.objects.filter(pk=self.c.session[KEY]['marker']).update(expires_at=timezone.now()-timedelta(seconds=1));self.assertNotContains(self.get(),'Test Member')
    def test_04_signup_is_blocked_even_if_rollout_flags_are_set(self):
        p={'action':'signup','display_name':'New Member','gender':'female','email':'new@example.invalid','password':PASS,'confirm_password':PASS,'adult_confirmed':'on','accept_non_explicit_policy':'on'}
        self.assertEqual(self.post(p,'signup').status_code,400)
        with patch.dict(os.environ,{'RELAXIA_WEB_SIGNUP_ENABLED':'1','RELAXIA_WEB_SIGNUP_POLICY_VERIFIED':'1'}):
            self.assertEqual(self.post(p,'signup').status_code,400)
            self.assertEqual(self.post({**p,'email':' WEB@example.invalid '},'signup').status_code,400)
            self.assertNotContains(self.get('/web/?view=signup'),'name="confirm_password"')
            self.assertEqual(get_user_model().objects.count(),2)
            self.assertNotIn(KEY,self.c.session)
    def test_05_feed_and_blocked_owner(self):
        Service.objects.create(owner=self.v,title='Public fixture',description='public',price_cents=10,approved=True)
        Service.objects.create(owner=self.v,title='Owner only fixture',description='private',price_cents=10,approved=True,owner_only=True)
        Service.objects.create(owner=self.v,title='Unapproved fixture',description='unapproved',price_cents=10)
        self.signin();r=self.get('/web/?view=feed');self.assertContains(r,'Public fixture');self.assertNotContains(r,'Owner only fixture');self.assertNotContains(r,'Unapproved fixture')
        UserBlock.objects.create(user=self.v,blocked=self.u);self.assertNotContains(self.get('/web/?view=feed'),'Public fixture')
    def test_06_paid_media_never_leaks_original_and_range_checks(self):
        original=self.asset('reel','video/mp4');preview=self.asset('paid_preview')
        reel=Reel.objects.create(owner=self.v,media=original,preview=preview,video_url='https://example.invalid/private-file',caption='Paid fixture',price_cents=10,approved=True)
        endpoint=f'/web/asset/reel/{reel.pk}/original/'
        self.assertEqual(self.get(endpoint).status_code,404);self.signin();r=self.get('/web/?view=reels')
        self.assertContains(r,'Paid fixture');self.assertContains(r,'محتوى مقفل');self.assertNotContains(r,endpoint);self.assertNotContains(r,'private-file');self.assertNotContains(r,'grant=')
        self.assertEqual(self.get(endpoint).status_code,404)
        self.assertEqual(self.get(f'/web/asset/reel/{reel.pk}/preview/').status_code,200)
        reel.price_cents=0;reel.save(update_fields=['price_cents']);self.assertContains(self.get('/web/?view=reels'),endpoint)
        r=self.c.get(endpoint,secure=True,HTTP_RANGE='bytes=0-3');self.assertEqual(r.status_code,206);self.assertEqual(b''.join(r.streaming_content),b'synt')
        UserBlock.objects.create(user=self.v,blocked=self.u);self.assertEqual(self.get(endpoint).status_code,404)
    def test_07_staff_cannot_authenticate_customer_portal(self):
        get_user_model().objects.create_superuser('staff_fixture','admin@example.invalid',PASS)
        self.assertEqual(self.post({'action':'login','email':'admin@example.invalid','password':PASS}).status_code,400)
        self.assertNotIn(KEY,self.c.session)
    def test_08_pk_fresh_public_snapshots_no_provider(self):
        self.signin();now=timezone.now();room=LiveBroadcast.objects.create(owner=self.v,title='Public Room',status='active',started_at=now,last_checked_at=now,viewers=7)
        LivePK.objects.create(broadcast=room,teams=[[self.u.pk],[self.v.pk]],ends_at=now+timedelta(minutes=1))
        LiveBroadcast.objects.create(owner=self.v,title='Private Room',status='active',private=True,started_at=now,last_checked_at=now)
        LiveBroadcast.objects.create(owner=self.v,title='Stale Room',status='active',started_at=now,last_checked_at=now-timedelta(minutes=1))
        with patch('core.live.enabled',return_value=True),patch('core.live.provider') as provider:
            r=self.get('/web/?view=live');self.assertContains(r,'Public Room');self.assertContains(r,'PK');self.assertNotContains(r,'Private Room');self.assertNotContains(r,'Stale Room');provider.assert_not_called()

    def json_action(self,path,data=None,method='POST',csrf=True):
        import json
        kw={'secure':True,'HTTP_ORIGIN':'https://'+HOST}
        if csrf:kw['HTTP_X_CSRFTOKEN']=self.c.cookies['csrftoken'].value
        if method=='GET':return self.c.get('/web/api/'+path+'/',**kw)
        return getattr(self.c,method.lower())('/web/api/'+path+'/',json.dumps(data or {}),content_type='application/json',**kw)

    def test_09_full_feature_off_and_authenticated_sections(self):
        self.signin()
        self.assertEqual(self.json_action('store',method='GET').status_code,404)
        with patch.dict(os.environ,{'RELAXIA_WEB_FULL_ENABLED':'1'}):
            for view in ('publish','messages','calls','notifications','store','profile'):
                self.assertEqual(self.get('/web/?view='+view).status_code,200)
            self.assertEqual(self.json_action('store',method='GET').status_code,200)
            self.assertEqual(self.json_action('me',{'display_name':'Updated'},method='PATCH',csrf=False).status_code,403)
            self.assertEqual(self.json_action('admin/accounts',method='GET').status_code,404)
            self.assertEqual(self.json_action('wallet',method='GET').status_code,404)
            self.assertEqual(self.json_action('me',{'is_staff':True},method='PATCH').status_code,400)
            self.assertEqual(self.json_action('me',{'display_name':'Updated Name'},method='PATCH').status_code,200)
            self.assertEqual(Profile.objects.get(user=self.u).display_name,'Updated Name')
            token=self.c.session[KEY]['digest_marker']
            self.assertTrue(token.startswith('web:'))
            self.assertEqual(self.c.get('/api/me',secure=True,HTTP_AUTHORIZATION='Bearer '+token).status_code,401)

    def test_10_free_text_messages_and_paid_block(self):
        from .models import Message,FinancialOperation
        self.signin()
        with patch.dict(os.environ,{'RELAXIA_WEB_FULL_ENABLED':'1'}):
            import uuid
            data={'body':'Synthetic hello','client_key':str(uuid.uuid4())}
            self.assertEqual(self.json_action('messages/'+str(self.v.pk),data).status_code,201)
            self.assertEqual(Message.objects.filter(sender=self.u,recipient=self.v).count(),1)
            self.assertIn('Synthetic hello',str(self.json_action('messages/'+str(self.v.pk),method='GET').json()))
            Profile.objects.filter(user=self.v).update(chat_price_cents=30)
            self.assertEqual(self.json_action('messages/'+str(self.v.pk),{**data,'client_key':str(uuid.uuid4())}).status_code,403)
            self.assertEqual(FinancialOperation.objects.count(),0)
            UserBlock.objects.create(user=self.v,blocked=self.u)
            self.assertEqual(self.json_action('messages/'+str(self.v.pk),method='GET').status_code,404)

    def test_11_actual_publish_permissions_and_own_asset(self):
        import base64,io,uuid
        from PIL import Image
        self.signin()
        with patch.dict(os.environ,{'RELAXIA_WEB_FULL_ENABLED':'1'}):
            image=io.BytesIO();Image.new('RGB',(16,16),(25,45,80)).save(image,'JPEG')
            result=self.json_action('upload',{'purpose':'offer','data':base64.b64encode(image.getvalue()).decode()})
            self.assertEqual(result.status_code,201,result.content)
            self.assertNotIn('url',result.json())
            data={'image_id':result.json()['id'],'title':'Synthetic service','description':'Synthetic description','category':'خدمة','price_cents':10,'publish_key':str(uuid.uuid4())}
            self.assertEqual(self.json_action('services',data).status_code,201)
            self.assertTrue(Service.objects.filter(owner=self.u,title='Synthetic service').exists())
            data['image_id']=str(self.asset('offer').pk);data['publish_key']=str(uuid.uuid4())
            self.assertEqual(self.json_action('services',data).status_code,400)
            Profile.objects.filter(user=self.u).update(publishing_allowed=False)
            self.assertEqual(self.json_action('services',data).status_code,403)

    def test_12_notifications_scoped_to_self(self):
        from .models import UserNotification
        self.signin()
        first=UserNotification.objects.create(user=self.u,kind='test',title='Own fixture',body='own')
        other=UserNotification.objects.create(user=self.v,kind='test',title='Other fixture',body='private')
        with patch.dict(os.environ,{'RELAXIA_WEB_FULL_ENABLED':'1'}):
            r=self.json_action('notifications',method='GET')
            self.assertContains(r,'Own fixture');self.assertNotContains(r,'Other fixture')
            self.assertEqual(self.json_action('notifications',{'ids':[first.pk,other.pk]}).json()['read'],1)
            other.refresh_from_db();self.assertIsNone(other.read_at)

    def test_13_call_creation_scoped_no_real_transport(self):
        from .models import InternalCall
        self.signin()
        with patch.dict(os.environ,{'RELAXIA_WEB_FULL_ENABLED':'1'}),patch('core.calling.available',return_value=True):
            r=self.json_action('calls',{'peer_id':self.v.pk,'mode':'audio'})
            self.assertEqual(r.status_code,201,r.content)
            self.assertTrue(InternalCall.objects.filter(caller=self.u,callee=self.v,status='ringing').exists())
            self.assertEqual(self.json_action('calls/'+r.json()['id'],{'action':'accept'}).status_code,403)

    def test_14_existing_live_room_ticket_and_no_paid_admission(self):
        import json,re
        self.signin()
        env={'RELAXIA_WEB_FULL_ENABLED':'1','LIVEKIT_API_KEY':'synthetic','LIVEKIT_API_SECRET':'synthetic-long-key-only-test','LIVEKIT_PUBLIC_URL':'wss://example.invalid/livekit'}
        with patch.dict(os.environ,env),patch('core.live.enabled',return_value=True),patch('core.live.provider',return_value={}),patch('core.live.synchronize'):
            form={'action':'live_start','mode':'audio','title':'Synthetic room','csrfmiddlewaretoken':self.c.cookies['csrftoken'].value}
            r=self.c.post('/web/session-room/',form,secure=True,HTTP_REFERER='https://'+HOST+'/web/?view=live')
            self.assertEqual(r.status_code,200,r.content[:500])
            config=json.loads(re.search(r'<script id="config" type="application/json">(.*?)</script>',r.content.decode(),re.S)[1])
            self.assertTrue(config['web']);self.assertFalse(config['gifts'])
            self.assertTrue(LiveBroadcast.objects.filter(owner=self.u,title='Synthetic room').exists())
            endpoint='/api/live/'+config['id']+'/control'
            p=json.dumps({'action':'gift','gift_code':'gift_rose'})
            self.assertEqual(self.c.post(endpoint,p,content_type='application/json',secure=True,HTTP_X_LIVE_CONTROL=config['control']).status_code,403)
            r=self.c.post(endpoint,p,content_type='application/json',secure=True,HTTP_X_LIVE_CONTROL=config['control'],HTTP_ORIGIN='https://'+HOST,HTTP_X_CSRFTOKEN=self.c.cookies['csrftoken'].value)
            self.assertEqual(r.status_code,403,r.content)
            self.assertEqual(r.json()['error'],'web_financial_actions_disabled')
            private=LiveBroadcast.objects.create(owner=self.v,title='Private',private=True,price_cents=10,status='active')
            form.update(action='live_join',id=str(private.pk))
            self.assertEqual(self.c.post('/web/session-room/',form,secure=True,HTTP_REFERER='https://'+HOST+'/web/?view=live').status_code,404)
            with patch.dict(os.environ,{'RELAXIA_WEB_PILOT_PUBLIC_ID':self.v.profile.public_id}):
                rotated=self.c.get(endpoint,secure=True,HTTP_X_LIVE_CONTROL=config['control'])
                self.assertIn(rotated.status_code,(401,403))
                self.assertNotIn(KEY,self.c.session)



    def test_15_other_existing_account_denied_browser_but_native_login_unchanged(self):
        import json
        self.assertEqual(self.post({'action':'login','email':'other@example.invalid','password':PASS}).status_code,400)
        self.assertNotIn(KEY,self.c.session)
        response=self.c.post('/api/login',json.dumps({'email':'other@example.invalid','password':PASS}),content_type='application/json',secure=True)
        self.assertEqual(response.status_code,200,response.content)
        raw=response.json()['token']
        native=self.c.get('/api/me',secure=True,HTTP_AUTHORIZATION='Bearer '+raw)
        self.assertEqual(native.status_code,200)
        self.assertEqual(native.json()['id'],self.v.pk)

    def test_16_pilot_config_rotation_revokes_existing_browser_session_media_and_bridge(self):
        original=self.asset('reel','video/mp4')
        reel=Reel.objects.create(owner=self.v,media=original,video_url='https://example.invalid/preview',price_cents=0,approved=True)
        self.assertEqual(self.signin().status_code,302)
        marker=self.c.session[KEY]['marker']
        endpoint=f'/web/asset/reel/{reel.pk}/original/'
        self.assertEqual(self.get(endpoint).status_code,200)
        with patch.dict(os.environ,{'RELAXIA_WEB_PILOT_PUBLIC_ID':self.v.profile.public_id,'RELAXIA_WEB_FULL_ENABLED':'1'}):
            self.assertEqual(self.get(endpoint).status_code,404)
            self.assertEqual(self.json_action('store',method='GET').status_code,401)
            self.assertNotContains(self.get('/web/?view=profile'),'Test Member')
            self.assertFalse(SessionToken.objects.filter(pk=marker).exists())
        self.assertNotContains(self.get('/web/?view=profile'),'Test Member')

    def test_17_missing_or_invalid_public_id_and_pilot_mode_close_all_web_routes(self):
        self.signin()
        for env in ({'RELAXIA_WEB_PILOT_PUBLIC_ID':''},{'RELAXIA_WEB_PILOT_PUBLIC_ID':'0'},
                    {'RELAXIA_WEB_PILOT_PUBLIC_ID':'１２３４５'},{'RELAXIA_WEB_PILOT_PUBLIC_ID':'12345,67890'},
                    {'RELAXIA_WEB_PILOT_ONLY':'0'}):
            with patch.dict(os.environ,{**env,'RELAXIA_WEB_FULL_ENABLED':'1'}):
                self.assertEqual(self.get().status_code,404)
                self.assertEqual(self.json_action('store',method='GET').status_code,404)
                self.assertEqual(self.get('/web/asset/reel/1/original/').status_code,404)
                self.assertEqual(self.c.post('/web/session-room/',{'action':'live_start','csrfmiddlewaretoken':self.c.cookies['csrftoken'].value},secure=True,HTTP_REFERER='https://'+HOST+'/web/').status_code,404)

    @patch.dict(os.environ, {'RELAXIA_WEB_FULL_ENABLED': '1'})
    def test_home_photo_access_and_reactions(self):
        from reactions.models import PhotoLike
        post = PaidPost.objects.create(owner=self.v, media=self.asset('paid_photo'),
            preview=self.asset('paid_preview'), caption='Community fixture', price_cents=0)
        reel = Reel.objects.create(owner=self.v, media=self.asset('reel','video/mp4'),
            caption='Suggested fixture', approved=True)
        self.signin()
        home = self.get('/web/')
        self.assertContains(home, 'Community fixture')
        self.assertContains(home, f'/web/asset/reel/{reel.pk}/original/')
        path = f'photos/{post.pk}/'
        self.assertEqual(self.json_action(path+'like', {'liked':True},csrf=False).status_code,403)
        for _ in range(2):
            self.assertEqual(self.json_action(path+'like', {'liked':True}).status_code,200)
        self.assertEqual(PhotoLike.objects.filter(post=post,user=self.u).count(),1)
        self.assertEqual(self.json_action(path+'comments', {'body':'Hello'}).status_code,200)
        self.assertContains(self.json_action(path+'comments',method='GET'),'Hello')
        post.price_cents=20
        post.save()
        self.assertNotContains(self.get('/web/'), f'/web/asset/photo/{post.pk}/original/')
        self.assertEqual(self.json_action(path+'like', {'liked':True}).status_code,404)
        self.assertEqual(self.json_action(path+'comments',method='GET').status_code,404)
        UserBlock.objects.create(user=self.v,blocked=self.u)
        self.assertNotContains(self.get('/web/'),'Community fixture')
