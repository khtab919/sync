"""Synthetic fixtures only; no external calls or real payments."""
import json
import uuid
from datetime import date
from unittest.mock import patch
from django.contrib.auth import get_user_model
from django.test import TestCase, TransactionTestCase, Client, override_settings
from django.db import connection, close_old_connections, transaction
from unittest import skipUnless
from threading import Thread, Event
import time
from .admin_test_support import issue_token
from .models import Profile, Wallet, Service, Reel, Booking, ReelPreference, UserBlock
from .reel_booking_review import review_digest


@override_settings(SECURE_SSL_REDIRECT=False)
class ReelBookingReviewTests(TestCase):
    @classmethod
    def setUpTestData(cls):
        User=get_user_model()
        cls.owner=User.objects.create_user('synthetic-service-owner')
        cls.viewer=User.objects.create_user('synthetic-service-viewer')
        cls.other=User.objects.create_user('synthetic-other-owner')
        for user in [cls.owner,cls.viewer,cls.other]:
            Profile.objects.create(user=user,date_of_birth=date(1990,1,1),display_name='Synthetic '+user.username)
            Wallet.objects.create(user=user,balance_cents=5000)
        cls.service=Service.objects.create(owner=cls.owner,title='Synthetic language tutoring',description='Synthetic lesson',category='خدمة',price_cents=100,approved=True)
        cls.service.reel_booking_review_digest=review_digest(cls.service)
        cls.service.save(update_fields=['reel_booking_review_digest'])
        cls.reel=Reel.objects.create(owner=cls.owner,video_url='https://fixture.invalid/video.mp4',caption='Synthetic caption',approved=True,booking_service=cls.service)
    def setUp(self):
        flag=patch.dict('os.environ',{'RELAXIA_REEL_BOOKINGS_ENABLED':'1'})
        flag.start();self.addCleanup(flag.stop)
        self.tokens={u.pk:issue_token(u) for u in [self.owner,self.viewer,self.other]}
    def get(self,user=None,exact=True):
        u=user or self.viewer
        r=self.client.get('/api/reels'+(f'?reel_id={self.reel.pk}' if exact else ''),HTTP_AUTHORIZATION='Bearer '+self.tokens[u.pk])
        self.assertEqual(r.status_code,200,r.content)
        return r.json()['items']
    def book(self,**kwargs):
        data={'service_id':self.service.pk,'source_reel_id':self.reel.pk,
              'confirmed':True,'price_cents':100,'request_key':str(uuid.uuid4())}
        data.update(kwargs)
        return self.client.post('/api/bookings',data=json.dumps(data),content_type='application/json',HTTP_AUTHORIZATION='Bearer '+self.tokens[self.viewer.pk])
    def test_default_off(self):
        with patch.dict('os.environ',{'RELAXIA_REEL_BOOKINGS_ENABLED':''}):
            self.assertIsNone(self.get()[0]['booking_service'])
            self.assertEqual(self.book().status_code,404)
            self.assertFalse(Booking.objects.exists())
    def test_exact_detail_only_and_self(self):
        public=self.get(exact=False)[0]['booking_service']
        self.assertEqual(public,{'id':self.service.pk,'title':self.service.title,'category':'خدمة'})
        detail=self.get()[0]['booking_service']
        self.assertEqual(detail['id'],self.service.pk)
        self.assertEqual(detail['source_reel_id'],self.reel.pk)
        self.assertEqual(detail['price_cents'],100)
        self.assertIsNone(self.get(self.owner)[0]['booking_service'])
        self.assertEqual(self.book(confirmed=False).status_code,400)
        self.assertFalse(Booking.objects.exists())
    def test_changed_review_and_visibility(self):
        for field,value in [('description','changed'),('owner_only',True),('approved',False),('active',False),('category','منتج')]:
            original=getattr(self.service,field)
            Service.objects.filter(pk=self.service.pk).update(**{field:value})
            self.assertIsNone(self.get()[0]['booking_service'],field)
            self.assertEqual(self.book().status_code,404,field)
            Service.objects.filter(pk=self.service.pk).update(**{field:original})
        self.assertFalse(Booking.objects.exists())
    def test_hidden_blocked_unlinked_and_paid(self):
        pref=ReelPreference.objects.create(user=self.viewer,reel=self.reel,hidden=True)
        self.assertEqual(self.get(),[])
        self.assertEqual(self.book().status_code,404)
        pref.delete()
        block=UserBlock.objects.create(user=self.viewer,blocked=self.owner)
        self.assertEqual(self.get(),[])
        self.assertEqual(self.book().status_code,404)
        block.delete()
        Reel.objects.filter(pk=self.reel.pk).update(price_cents=10)
        self.assertIsNone(self.get()[0]['booking_service'])
        self.assertEqual(self.book().status_code,404)
        Reel.objects.filter(pk=self.reel.pk).update(price_cents=0,booking_service=None)
        self.assertIsNone(self.get()[0]['booking_service'])
        self.assertEqual(self.book().status_code,404)
        self.assertFalse(Booking.objects.exists())
    def test_mismatched_service_and_single_confirmed_synthetic_hold(self):
        mismatch=Service.objects.create(owner=self.other,title='Other synthetic service',description='Synthetic',price_cents=100,approved=True)
        mismatch.reel_booking_review_digest=review_digest(mismatch);mismatch.save(update_fields=['reel_booking_review_digest'])
        self.assertEqual(self.book(service_id=mismatch.pk).status_code,404)
        self.assertEqual(self.book(source_reel_id=True).status_code,404)
        self.assertEqual(self.book(price_cents=99).status_code,409)
        self.assertFalse(Booking.objects.exists())
        key=str(uuid.uuid4())
        first=self.book(request_key=key);self.assertEqual(first.status_code,201,first.content)
        again=self.book(request_key=key);self.assertEqual(again.status_code,200,again.content)
        self.assertEqual(first.json()['id'],again.json()['id'])
        self.assertEqual(Booking.objects.count(),1)
        self.assertEqual(Booking.objects.get().status,'paid_reserved')


@skipUnless(connection.vendor == 'postgresql', 'Actual PostgreSQL row-lock test')
@override_settings(SECURE_SSL_REDIRECT=False)
class ReelBookingRevocationRaceTests(TransactionTestCase):
    def test_revocation_commits_while_booking_waits_for_service_lock(self):
        User=get_user_model()
        owner=User.objects.create_user('race-synthetic-owner')
        viewer=User.objects.create_user('race-synthetic-viewer')
        for user in (owner,viewer):
            Profile.objects.create(user=user,date_of_birth=date(1990,1,1),display_name='Synthetic')
            Wallet.objects.create(user=user,balance_cents=5000)
        service=Service.objects.create(owner=owner,title='Synthetic lesson',description='Synthetic',price_cents=100,approved=True)
        service.reel_booking_review_digest=review_digest(service)
        service.save(update_fields=['reel_booking_review_digest'])
        reel=Reel.objects.create(owner=owner,video_url='https://fixture.invalid/video.mp4',approved=True,booking_service=service)
        token=issue_token(viewer)
        ready=Event(); outcome={}
        payload={'service_id':service.pk,'source_reel_id':reel.pk,'confirmed':True,'price_cents':100,'request_key':str(uuid.uuid4())}
        def worker():
            close_old_connections()
            try:
                with connection.cursor() as cur:
                    cur.execute('SELECT pg_backend_pid()')
                    outcome['pid']=cur.fetchone()[0]
                ready.set()
                result=Client().post('/api/bookings',data=json.dumps(payload),content_type='application/json',HTTP_AUTHORIZATION='Bearer '+token)
                outcome['status']=result.status_code
            except BaseException as exc:
                outcome['error']=exc
            finally:
                close_old_connections()
        with patch.dict('os.environ',{'RELAXIA_REEL_BOOKINGS_ENABLED':'1'}):
            with transaction.atomic():
                locked=Service.objects.select_for_update().get(pk=service.pk)
                thread=Thread(target=worker,daemon=True);thread.start()
                self.assertTrue(ready.wait(5))
                waiting=False
                deadline=time.monotonic()+8
                while time.monotonic()<deadline and not waiting:
                    with connection.cursor() as cur:
                        cur.execute('SELECT pg_stat_clear_snapshot()')
                        cur.execute("SELECT wait_event_type FROM pg_stat_activity WHERE pid=%s",[outcome['pid']])
                        row=cur.fetchone()
                    waiting=bool(row and row[0]=='Lock')
                    if not waiting: time.sleep(0.05)
                locked.reel_booking_review_digest=''
                locked.save(update_fields=['reel_booking_review_digest'])
            thread.join(10)
        self.assertTrue(waiting,'Booking never waited on the actual PostgreSQL row lock')
        self.assertFalse(thread.is_alive())
        self.assertNotIn('error',outcome)
        self.assertEqual(outcome.get('status'),404)
        self.assertFalse(Booking.objects.exists())

@override_settings(SECURE_SSL_REDIRECT=False)
class ReelBookingPublicationTests(TestCase):
    @classmethod
    def setUpTestData(cls):
        User=get_user_model()
        cls.owner=User.objects.create_user('publish-synthetic-owner')
        cls.viewer=User.objects.create_user('publish-synthetic-viewer')
        cls.other=User.objects.create_user('publish-other-owner')
        for user in (cls.owner,cls.viewer,cls.other):
            Profile.objects.create(user=user,date_of_birth=date(1990,1,1),display_name='Synthetic',publishing_allowed=True)
            Wallet.objects.create(user=user)
        def service(owner,reviewed=True,approved=True):
            row=Service.objects.create(owner=owner,title='Synthetic language lesson',description='Synthetic',price_cents=100,approved=approved)
            if reviewed:
                row.reel_booking_review_digest=review_digest(row)
                row.save(update_fields=['reel_booking_review_digest'])
            return row
        cls.eligible=service(cls.owner)
        cls.unreviewed=service(cls.owner,reviewed=False)
        cls.unapproved=service(cls.owner,approved=False)
        cls.other_service=service(cls.other)
    def setUp(self):
        flag=patch.dict('os.environ',{'RELAXIA_REEL_BOOKINGS_ENABLED':'1'})
        flag.start();self.addCleanup(flag.stop)
        self.tokens={u.pk:issue_token(u) for u in (self.owner,self.viewer,self.other)}
    def get(self,path,user=None):
        return self.client.get(path,HTTP_AUTHORIZATION='Bearer '+self.tokens[(user or self.owner).pk])
    def publish(self,media=None,**kwargs):
        from .models import UploadedMedia
        if media is None:
            media=UploadedMedia.objects.create(owner=self.owner,purpose='reel',mime='video/mp4',size=123)
        data={'media_id':str(media.pk),'price_cents':0,'caption':'عنوان تجريبي','owner_only':False,'comments_allowed':True}
        data.update(kwargs)
        return self.client.post('/api/reels',data=json.dumps(data),content_type='application/json',HTTP_AUTHORIZATION='Bearer '+self.tokens[self.owner.pk])
    def test_choices_only_reviewed_owned_and_default_off(self):
        result=self.get('/api/reels?booking_choices=1').json()
        self.assertEqual(result['booking_choices_version'],1)
        self.assertTrue(result['enabled'])
        self.assertEqual([x['id'] for x in result['items']],[self.eligible.pk])
        with patch.dict('os.environ',{'RELAXIA_REEL_BOOKINGS_ENABLED':''}):
            result=self.get('/api/reels?booking_choices=1').json()
            self.assertFalse(result['enabled']);self.assertEqual(result['items'],[])
            self.assertEqual(self.publish(booking_service_id=self.eligible.pk).status_code,400)
            self.assertEqual(self.publish().status_code,201)
    def test_ordinary_and_explicit_service_publish_visible_to_viewer(self):
        ordinary=self.publish();self.assertEqual(ordinary.status_code,201,ordinary.content)
        linked=self.publish(booking_service_id=self.eligible.pk);self.assertEqual(linked.status_code,201,linked.content)
        self.assertIsNone(Reel.objects.get(pk=ordinary.json()['id']).booking_service_id)
        self.assertEqual(Reel.objects.get(pk=linked.json()['id']).booking_service_id,self.eligible.pk)
        for response,expected in [(ordinary,None),(linked,self.eligible.pk)]:
            row=self.get('/api/reels?reel_id='+str(response.json()['id']),self.viewer).json()['items'][0]
            self.assertEqual(row['caption'],'عنوان تجريبي')
            self.assertEqual(row['booking_service']['id'] if row['booking_service'] else None,expected)
        self.assertFalse(Booking.objects.exists())
    def test_reject_unapproved_unreviewed_other_owner_private_paid_and_forged(self):
        attempts=[(dict(booking_service_id=self.unreviewed.pk),404),(dict(booking_service_id=self.unapproved.pk),404),
                  (dict(booking_service_id=self.other_service.pk),404),(dict(booking_service_id=self.eligible.pk,owner_only=True),400),
                  (dict(booking_service_id=self.eligible.pk,price_cents=100),400),(dict(booking_service_id=True),400),
                  (dict(booking_service_id=None),400),(dict(booking_service_id="1"),400)]
        for data,status in attempts:self.assertEqual(self.publish(**data).status_code,status,data)
        self.assertFalse(Reel.objects.exists())
        Service.objects.filter(pk=self.eligible.pk).update(description='review changed')
        self.assertEqual(self.publish(booking_service_id=self.eligible.pk).status_code,404)
        self.assertFalse(Reel.objects.exists())
    def test_idempotency_never_relinks_old_reel(self):
        from .models import UploadedMedia
        media=UploadedMedia.objects.create(owner=self.owner,purpose='reel',mime='video/mp4',size=123)
        result=self.publish(media=media);self.assertEqual(result.status_code,201)
        self.assertEqual(self.publish(media=media,booking_service_id=self.eligible.pk).status_code,409)
        self.assertIsNone(Reel.objects.get(pk=result.json()['id']).booking_service_id)
        other=UploadedMedia.objects.create(owner=self.owner,purpose='reel',mime='video/mp4',size=123)
        first=self.publish(media=other,booking_service_id=self.eligible.pk)
        again=self.publish(media=other,booking_service_id=self.eligible.pk)
        self.assertEqual(first.status_code,201);self.assertEqual(again.status_code,200)
        self.assertEqual(first.json()['id'],again.json()['id'])
        self.assertEqual(self.publish(media=other).status_code,409)
        self.assertFalse(Booking.objects.exists())

@override_settings(SECURE_SSL_REDIRECT=False)
class ReelReportVisibilityTests(TestCase):
    @classmethod
    def setUpTestData(cls):
        from .models import Report
        User=get_user_model()
        cls.owner=User.objects.create_user('report-synthetic-owner')
        cls.viewer=User.objects.create_user('report-synthetic-viewer')
        for user in (cls.owner,cls.viewer):
            Profile.objects.create(user=user,date_of_birth=date(1990,1,1),display_name='Synthetic')
            Wallet.objects.create(user=user)
        cls.reel=Reel.objects.create(owner=cls.owner,video_url='https://fixture.invalid/video.mp4',approved=True)
    def setUp(self):
        self.tokens={u.pk:issue_token(u) for u in (self.owner,self.viewer)}
    def report(self,user=None,reel_id=None):
        return self.client.post('/api/reports',data=json.dumps({'target_type':'reel','target_id':reel_id or self.reel.pk,'reason':'Synthetic report fixture'}),
            content_type='application/json',HTTP_AUTHORIZATION='Bearer '+self.tokens[(user or self.viewer).pk])
    def test_only_visible_non_own_reel_reported(self):
        from .models import Report
        self.assertEqual(self.report(self.owner).status_code,404)
        self.assertEqual(self.report(reel_id=self.reel.pk+10000).status_code,404)
        for key,value in [('owner_only',True),('active',False),('approved',False)]:
            original=getattr(self.reel,key)
            Reel.objects.filter(pk=self.reel.pk).update(**{key:value})
            self.assertEqual(self.report().status_code,404,key)
            Reel.objects.filter(pk=self.reel.pk).update(**{key:original})
        self.assertFalse(Report.objects.exists())
        self.assertEqual(self.report().status_code,201)
        self.assertEqual(Report.objects.get().target_id,self.reel.pk)
        self.assertEqual(Report.objects.get().reporter_id,self.viewer.pk)
    def test_blocked_hidden_and_inactive_owner_denied(self):
        from .models import Report
        pref=ReelPreference.objects.create(user=self.viewer,reel=self.reel,hidden=True)
        self.assertEqual(self.report().status_code,404);pref.delete()
        block=UserBlock.objects.create(user=self.owner,blocked=self.viewer)
        self.assertEqual(self.report().status_code,404);block.delete()
        self.owner.is_active=False;self.owner.save(update_fields=['is_active'])
        self.assertEqual(self.report().status_code,404)
        self.assertFalse(Report.objects.exists())

@override_settings(SECURE_SSL_REDIRECT=False)
class ReelPreferenceVisibilityTests(TestCase):
    @classmethod
    def setUpTestData(cls):
        User=get_user_model()
        cls.owner=User.objects.create_user('preference-synthetic-owner')
        cls.viewer=User.objects.create_user('preference-synthetic-viewer')
        for user in (cls.owner,cls.viewer):
            Profile.objects.create(user=user,date_of_birth=date(1990,1,1),display_name='Synthetic')
        cls.reel=Reel.objects.create(owner=cls.owner,video_url='https://fixture.invalid/video.mp4',approved=True)
    def setUp(self):
        self.token=issue_token(self.viewer)
    def action(self,action,enabled=None,seconds=None):
        data={'action':action}
        if enabled is not None:data['enabled']=enabled
        if seconds is not None:data['seconds']=seconds
        return self.client.post(f'/api/reels/{self.reel.pk}/action',data=json.dumps(data),
            content_type='application/json',HTTP_AUTHORIZATION='Bearer '+self.token)
    def test_save_hide_unhide_return_authoritative_booleans(self):
        result=self.action('saved',True)
        self.assertEqual(result.status_code,200);self.assertEqual(result.json(),{'saved':True,'hidden':False})
        result=self.action('hidden',True)
        self.assertEqual(result.json(),{'saved':True,'hidden':True})
        result=self.action('hidden',False)
        self.assertEqual(result.json(),{'saved':True,'hidden':False})
        result=self.action('saved',False)
        self.assertEqual(result.json(),{'saved':False,'hidden':False})
        self.assertEqual(self.action('watch',seconds=3).status_code,200)
        self.assertEqual(self.action('watch',seconds=1).status_code,200)
        self.assertEqual(ReelPreference.objects.get().watch_seconds,3)
        self.assertEqual(ReelPreference.objects.count(),1)
    def test_private_inactive_unapproved_and_blocked_preference_denied(self):
        for key,value in [('owner_only',True),('active',False),('approved',False)]:
            before=getattr(self.reel,key)
            Reel.objects.filter(pk=self.reel.pk).update(**{key:value})
            self.assertEqual(self.action('saved',True).status_code,404,key)
            self.assertEqual(self.action('hidden',True).status_code,404,key)
            self.assertEqual(self.action('watch',seconds=3).status_code,404,key)
            Reel.objects.filter(pk=self.reel.pk).update(**{key:before})
        block=UserBlock.objects.create(user=self.owner,blocked=self.viewer)
        self.assertEqual(self.action('saved',True).status_code,404);block.delete()
        self.assertFalse(ReelPreference.objects.exists())
