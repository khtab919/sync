from urllib.parse import urlsplit, unquote
from io import StringIO
from unittest.mock import patch
from django.core import mail
from django.core.management import call_command
from django.contrib.auth import get_user_model
from django.test import TestCase, override_settings
from django.db import transaction
from .brand_mail import COPY, render_message, enqueue, mailbox_key
from .models import MailboxProof, MailOutbox, Profile, Wallet
from .views import issue_token
from django.utils import timezone

@override_settings(ALLOWED_HOSTS=['testserver'], SECURE_SSL_REDIRECT=False,
    EMAIL_HOST='smtp.example.org',EMAIL_BACKEND='django.core.mail.backends.locmem.EmailBackend',
    DEFAULT_FROM_EMAIL='support@example.org',RELAXIA_TRANSACTIONAL_EMAIL_ENABLED=True,
    RELAXIA_EMAIL_PUBLIC_ORIGIN='https://example.org',
    PASSWORD_HASHERS=['django.contrib.auth.hashers.MD5PasswordHasher'])
class BrandMailTests(TestCase):
    def setUp(self):
        self.user=get_user_model().objects.create_user('member','member@example.org','StrongPass!875')
        Profile.objects.create(user=self.user); Wallet.objects.create(user=self.user)
        self.token=issue_token(self.user)
    def request(self):
        return self.client.post('/api/account/email-verification/request',{'current_password':'StrongPass!875'},content_type='application/json',HTTP_AUTHORIZATION='Bearer '+self.token)
    def verify(self):
        self.assertEqual(self.request().status_code,200)
        line=next(line for line in mail.outbox[-1].body.splitlines() if line.startswith('https://'))
        token=unquote(urlsplit(line).fragment)
        r=self.client.post('/api/account/email-verification/confirm',{'token':token},content_type='application/json')
        return r,token
    def test_all_templates_bilingual_escape_and_offer(self):
        for kind in COPY:
            data={'reference':'<script>alert(1)</script>','status':'approved','code':'123456','minutes':10,
                  'link':'https://example.org/account/verify-email/#example',
                  'unsubscribe':'https://example.org/unsubscribe'}
            subject,plain,html=render_message(kind,data)
            self.assertIn(COPY[kind][0],plain);self.assertIn(COPY[kind][1],html)
            self.assertNotIn('<script>alert(1)</script>',html)
        with self.assertRaises(ValueError):render_message('verify',{'link':'https://attacker.example/verify'})
        with self.assertRaises(ValueError):render_message('offer')
    def test_verification_not_authentication_and_replay(self):
        r,token=self.verify()
        self.assertEqual(r.status_code,200)
        self.assertNotIn('token',r.json())
        self.assertEqual(MailboxProof.objects.get(user=self.user).verified_key,mailbox_key(self.user.email))
        self.assertEqual(MailOutbox.objects.filter(kind='welcome').count(),1)
        self.assertEqual(self.client.get('/account/verify-email/').status_code,200)
        self.assertEqual(self.client.post('/api/account/email-verification/confirm',{'token':token},content_type='application/json').status_code,400)
        self.user.profile.refresh_from_db()
        self.assertFalse(self.user.profile.identity_verified)
    def test_unverified_ineligible_and_idempotent(self):
        self.assertFalse(enqueue('topup',self.user,'test'))
        r,_=self.verify();self.assertEqual(r.status_code,200)
        self.assertTrue(enqueue('topup',self.user,'test',{'reference':'fake','password':'secret'}))
        self.assertFalse(enqueue('topup',self.user,'test'))
        self.assertFalse(enqueue('offer',self.user,'test'))
        row=MailOutbox.objects.get(kind='topup');self.assertNotIn('password',row.data)
        call_command('deliver_relaxia_mail',stdout=StringIO())
        self.assertEqual(MailOutbox.objects.filter(state='sent').count(),2)
        count=len(mail.outbox);call_command('deliver_relaxia_mail',stdout=StringIO())
        self.assertEqual(len(mail.outbox),count)
    def test_rollback_and_changed_mailbox_skip(self):
        self.verify()
        try:
            with transaction.atomic():
                enqueue('withdrawal',self.user,'rolled-back')
                raise ValueError
        except ValueError:pass
        self.assertFalse(MailOutbox.objects.filter(kind='withdrawal').exists())
        self.user.email='new@example.org';self.user.save(update_fields=['email'])
        call_command('deliver_relaxia_mail',stdout=StringIO())
        self.assertEqual(MailOutbox.objects.get(kind='welcome').state,'skipped')
    def test_delivery_failure_is_uncertain_no_auto_retry(self):
        self.verify()
        with patch('core.management.commands.deliver_relaxia_mail.build_message',side_effect=RuntimeError):
            call_command('deliver_relaxia_mail',stdout=StringIO())
        self.assertEqual(MailOutbox.objects.get(kind='welcome').state,'uncertain')
        count=len(mail.outbox);call_command('deliver_relaxia_mail',stdout=StringIO())
        self.assertEqual(len(mail.outbox),count)
    def test_link_email_change_invalidates_pending(self):
        self.assertEqual(self.request().status_code,200)
        link=next(line for line in mail.outbox[-1].body.splitlines() if line.startswith('https://'))
        self.user.email='new@example.org';self.user.save(update_fields=['email'])
        self.assertEqual(self.client.post('/api/account/email-verification/confirm',{'token':unquote(urlsplit(link).fragment)},content_type='application/json').status_code,400)
    def test_login_only_after_confirmation(self):
        payload={'email':self.user.email,'password':'StrongPass!875'}
        self.assertEqual(self.client.post('/api/login',payload,content_type='application/json').status_code,200)
        self.assertFalse(MailOutbox.objects.filter(kind='login').exists())
        self.verify()
        self.assertEqual(self.client.post('/api/login',payload,content_type='application/json').status_code,200)
        self.assertEqual(MailOutbox.objects.filter(kind='login').count(),1)
    def test_request_password_and_cooldown_and_disabled(self):
        bad=self.client.post('/api/account/email-verification/request',{'current_password':'Wrong'},content_type='application/json',HTTP_AUTHORIZATION='Bearer '+self.token)
        self.assertEqual(bad.status_code,403)
        with override_settings(RELAXIA_TRANSACTIONAL_EMAIL_ENABLED=False):
            self.assertEqual(self.request().status_code,503)
        self.assertEqual(self.request().status_code,200)
        self.assertEqual(self.request().status_code,429)
        self.assertEqual(len(mail.outbox),1)

    def test_expiry_and_fragment_only(self):
        self.assertEqual(self.request().status_code,200)
        link=next(line for line in mail.outbox[-1].body.splitlines() if line.startswith('https://'))
        self.assertFalse(urlsplit(link).query)
        self.assertTrue(urlsplit(link).fragment)
        from datetime import timedelta
        MailboxProof.objects.update(expires_at=timezone.now()-timedelta(seconds=1))
        r=self.client.post('/api/account/email-verification/confirm',{'token':unquote(urlsplit(link).fragment)},content_type='application/json')
        self.assertEqual(r.status_code,400)

    def test_cancel_booking_enqueues_once_without_payment(self):
        from .models import Service, Booking
        self.verify()
        seller=get_user_model().objects.create_user('seller',password='StrongPass!998')
        Profile.objects.create(user=seller)
        service=Service.objects.create(owner=seller,title='Sample',description='Sample',price_cents=50,approved=True)
        row=Booking.objects.create(buyer=self.user,service=service,price_cents=50)
        url='/api/bookings/'+str(row.pk)
        r=self.client.post(url,{'action':'cancel'},content_type='application/json',HTTP_AUTHORIZATION='Bearer '+self.token)
        self.assertEqual(r.status_code,200,r.content)
        self.assertEqual(MailOutbox.objects.filter(kind='booking_cancel').count(),1)
        self.assertEqual(self.client.post(url,{'action':'cancel'},content_type='application/json',HTTP_AUTHORIZATION='Bearer '+self.token).status_code,409)
        self.assertEqual(MailOutbox.objects.filter(kind='booking_cancel').count(),1)
        event=MailOutbox.objects.get(kind='booking_cancel')
        self.assertEqual(event.data['status'],'cancelled')
        self.assertNotIn('service',event.data)
