"""Synthetic review only. No real destination, transfer, user, customer image or external request."""
import io
import json
import os
import tempfile
from datetime import timedelta
from decimal import Decimal
from unittest.mock import patch

from django.contrib.auth import get_user_model
from django.core.files.uploadedfile import SimpleUploadedFile
from django.test import TestCase, Client, RequestFactory, override_settings
from django.utils import timezone
from PIL import Image

from . import deposit_portal as portal
from .models import Profile, Wallet, TopUp, AdminApproval, AdminFeature
from .views import issue_token, ApiError

HOST='relaxia-mobile-production.up.railway.app'
ORIGIN='https://'+HOST
# Nonproduction synthetic values generated only for tests; never perform a real transfer.
TEST_ADDRESS='0x'+'1'*40
raw_iban='TR00'+'0'*21+'1'
check=98-int(''.join(str(ord(c)-55) if c.isalpha() else c for c in raw_iban[4:]+raw_iban[:4]))%97
TEST_IBAN='TR'+str(check).zfill(2)+raw_iban[4:]
ENV={'RELAXIA_DEPOSIT_PORTAL_ENABLED':'1','RELAXIA_DEPOSIT_PORTAL_VERIFIED':'1','RELAXIA_DEPOSIT_PORTAL_URL':ORIGIN+'/deposit/','RELAXIA_DEPOSIT_BEP20_ENABLED':'1','RELAXIA_DEPOSIT_BEP20_ADDRESS':TEST_ADDRESS,'RELAXIA_DEPOSIT_BANK_ENABLED':'1','RELAXIA_DEPOSIT_BANK_IBAN':TEST_IBAN,'RELAXIA_DEPOSIT_BANK_RECIPIENT':'Synthetic recipient only'}

@override_settings(ALLOWED_HOSTS=[HOST,'testserver'],CSRF_TRUSTED_ORIGINS=[ORIGIN],PASSWORD_HASHERS=['django.contrib.auth.hashers.MD5PasswordHasher'])
class DepositPortalTests(TestCase):
    def setUp(self):
        self.env=patch.dict(os.environ,ENV);self.env.start();self.addCleanup(self.env.stop)
        self.tmp=tempfile.TemporaryDirectory();self.addCleanup(self.tmp.cleanup); self.settings=self.settings(MEDIA_ROOT=self.tmp.name);self.settings.enable();self.addCleanup(self.settings.disable)
        User=get_user_model(); self.user=User.objects.create_user('portal_fixture',email='portal-fixture@example.invalid',password='Synthetic!Password1');self.other=User.objects.create_user('portal_fixture2',email='other-fixture@example.invalid',password='Synthetic!Password2')
        Profile.objects.create(user=self.user,public_id='71001');Profile.objects.create(user=self.other,public_id='71002');Wallet.objects.create(user=self.user);Wallet.objects.create(user=self.other)
        self.client=Client(enforce_csrf_checks=True)
    def get(self,client=None):return (client or self.client).get('/deposit/',secure=True,HTTP_HOST=HOST)
    def post(self,data,client=None,csrf=True):
        c=client or self.client
        if csrf: data=dict(data,csrfmiddlewaretoken=c.cookies['csrftoken'].value)
        return c.post('/deposit/',data,secure=True,HTTP_HOST=HOST,HTTP_ORIGIN=ORIGIN)
    def sign_in(self):
        self.get();r=self.post({'action':'login','email':self.user.email,'password':'Synthetic!Password1'});self.assertEqual(r.status_code,302)
    def api(self,path,user,body=None):
        c=Client();headers={'secure':True,'HTTP_HOST':HOST,'HTTP_AUTHORIZATION':'Bearer '+issue_token(user)}
        return c.get(path,**headers) if body is None else c.post(path,json.dumps(body),content_type='application/json',**headers)
    def image(self,color='red'):
        out=io.BytesIO();Image.new('RGB',(20,20),color).save(out,'PNG');return SimpleUploadedFile('synthetic.png',out.getvalue(),content_type='image/png')
    def quote(self,cents=1500,method='usdt',user=None):return portal.make_quote(user or self.user,method,cents)
    def proof(self,quote,reference='1',color='red'):
        return portal.submit(self.user,quote.pk,(reference*64 if quote.method=='ext_usdt' else 'synthetic-'+reference),self.image(color))
    def test_01_default_disabled_and_verified_https_allowlist(self):
        with patch.dict(os.environ,{'RELAXIA_DEPOSIT_PORTAL_ENABLED':'0'}):
            self.assertEqual(self.get().status_code,404);self.assertFalse(self.api('/api/deposit-portal',self.user).json()['enabled'])
        with patch.dict(os.environ,{'RELAXIA_DEPOSIT_PORTAL_URL':ORIGIN+'/deposit/?token=bad'}):self.assertEqual(self.get().status_code,404)
        self.assertEqual(self.api('/api/deposit-portal',self.user).json(),{'enabled':True,'url':ORIGIN+'/deposit/'})
        self.assertEqual(Client().get('/api/deposit-portal',secure=True,HTTP_HOST=HOST).status_code,401)
    def test_02_authenticated_csrf_session_no_receiver_until_quote(self):
        r=self.get();self.assertNotContains(r,TEST_ADDRESS);self.assertNotContains(r,TEST_IBAN)
        self.assertEqual(self.post({'action':'login','email':self.user.email,'password':'Synthetic!Password1'},csrf=False).status_code,403)
        self.sign_in();self.assertNotContains(self.get(),TEST_ADDRESS)
        r=self.post({'action':'quote','method':'usdt','coins':'1500'});self.assertEqual(r.status_code,302)
        self.assertContains(self.get(),TEST_ADDRESS);self.assertNotContains(self.get(),TEST_IBAN)
        session=self.client.session;data=session[portal.SESSION_KEY];data['expires']=1;session[portal.SESSION_KEY]=data;session.save()
        self.assertNotContains(self.get(),TEST_ADDRESS)
    def test_03_actual_usdt_1499_1500_and_rate_change(self):
        with self.assertRaises(ApiError) as exc:self.quote(1499)
        self.assertEqual(exc.exception.message,'minimum_15_usdt')
        self.assertEqual(self.quote(1500).payment_amount,Decimal('15.00'))
        with patch('core.commerce.manual_usdt_rate',return_value=Decimal('.5')):
            with self.assertRaises(ApiError):self.quote(2998)
            self.assertEqual(self.quote(3000).payment_amount,Decimal('15.00'))
        with patch('core.bank_transfer.transfer_rate',return_value=Decimal('30')):
            self.assertEqual(self.quote(100,'banktr').payment_amount,Decimal('30.00'))
    def test_04_expiry_and_cross_user_quote_and_native_api_bypass(self):
        q=self.quote();q.expires_at=timezone.now()-timedelta(seconds=1);q.save(update_fields=['expires_at'])
        with self.assertRaises(ApiError) as exc:self.proof(q)
        self.assertEqual(exc.exception.message,'quote_expired')
        other=self.quote(user=self.other)
        with self.assertRaises(ApiError) as exc:self.proof(other)
        self.assertEqual(exc.exception.message,'invalid_quote')
        valid=self.quote();r=self.api('/api/topups',self.user,{'quote_id':str(valid.pk),'amount_cents':1})
        self.assertEqual(r.status_code,409);self.assertEqual(r.json()['error'],'portal_submission_required')
    def test_05_pending_duplicate_ref_receipt_and_reuse(self):
        q=self.quote();row=self.proof(q)
        self.assertEqual(row.status,'pending');self.assertEqual(Wallet.objects.get(user=self.user).balance_cents,0)
        with self.assertRaises(ApiError):self.proof(q,'2','blue')
        with self.assertRaises(ApiError) as exc:self.proof(self.quote(),'1','blue')
        self.assertEqual(exc.exception.message,'transaction_already_submitted')
        with self.assertRaises(ApiError) as exc:self.proof(self.quote(),'2','red')
        self.assertEqual(exc.exception.message,'receipt_already_submitted');self.assertEqual(TopUp.objects.count(),1)
    def test_06_real_admin_queue_two_person_approval_once(self):
        row=self.proof(self.quote());User=get_user_model();a=User.objects.create_superuser('finance_fixture','fin@example.invalid','Synthetic!Pass4');b=User.objects.create_superuser('review_fixture','rev@example.invalid','Synthetic!Pass5')
        forbidden=self.api('/api/admin/requests',self.user);self.assertEqual(forbidden.status_code,403)
        queue=self.api('/api/admin/requests',a);self.assertEqual(queue.status_code,200);self.assertContains(queue,str(row.pk));self.assertContains(queue,'external_portal')
        body={'kind':'topup','id':str(row.pk),'decision':'approve','review_note':'Synthetic verification only','payment_verified':True}
        proposal=self.api('/api/admin/requests',a,body);self.assertEqual(proposal.status_code,409);approval=proposal.json()['approval_id'];self.assertEqual(Wallet.objects.get(user=self.user).balance_cents,0)
        same=self.api('/api/admin/control/approvals',a,{'id':approval,'action':'approve','reason':'Synthetic reviewer'});self.assertEqual(same.status_code,403)
        independent=self.api('/api/admin/control/approvals',b,{'id':approval,'action':'approve','reason':'Synthetic reviewer'});self.assertEqual(independent.status_code,200)
        body['approval_id']=approval;approved=self.api('/api/admin/requests',a,body);self.assertEqual(approved.status_code,200)
        row.refresh_from_db();self.assertEqual(row.status,'approved');self.assertEqual(Wallet.objects.get(user=self.user).balance_cents,1500)
        self.assertEqual(self.api('/api/admin/requests',a,body).status_code,200);self.assertEqual(Wallet.objects.get(user=self.user).balance_cents,1500)
    def test_07_rejection_visible_no_credit_and_payments_pause(self):
        self.sign_in();q=self.quote();row=self.proof(q)
        admin=get_user_model().objects.create_superuser('reject_fixture','reject@example.invalid','Synthetic!Pass6')
        r=self.api('/api/admin/requests',admin,{'kind':'topup','id':str(row.pk),'decision':'reject','review_note':'Synthetic proof mismatch','payment_verified':False});self.assertEqual(r.status_code,200)
        self.assertContains(self.get(),'Synthetic proof mismatch');self.assertEqual(Wallet.objects.get(user=self.user).balance_cents,0)
        AdminFeature.objects.create(key='payments',enabled=False);self.assertEqual(self.get().status_code,404)
