import re
from datetime import timedelta
from unittest.mock import patch
from django.contrib.auth import get_user_model
from django.core import mail
from django.test import TestCase, override_settings
from django.utils import timezone
from .email_recovery import key_for
from .models import EmailRecoveryCode, SessionToken
from .views import issue_token

@override_settings(EMAIL_HOST='smtp.example.org', EMAIL_BACKEND='django.core.mail.backends.locmem.EmailBackend',
                   DEFAULT_FROM_EMAIL='support@example.org', ALLOWED_HOSTS=['testserver'],
                   SECURE_SSL_REDIRECT=False)
class EmailRecoveryTests(TestCase):
    def setUp(self):
        self.user = get_user_model().objects.create_user('member','member@example.org','Old!Password-875')
        self.token = issue_token(self.user)
    def request(self,email=None):
        return self.client.post('/api/account/recovery/request', {'email':email or self.user.email}, content_type='application/json')
    def confirm(self,code,password='Fresh!Strong-8736',email=None):
        return self.client.post('/api/account/recovery/confirm',{'email':email or self.user.email,'code':code,'password':password}, content_type='application/json')
    def code(self):
        self.assertEqual(len(mail.outbox),1)
        return re.search(r'(?m)^\d{6}$',mail.outbox[0].body).group()
    def test_browser_entrypoint(self):
        response=self.client.get('/account/recover/')
        self.assertContains(response,'استعادة كلمة المرور')
        self.assertEqual(response.headers['X-Robots-Tag'],'noindex, nofollow')
        self.assertIn('no-store',response.headers['Cache-Control'])
    def test_otp_only_once_revokes_sessions(self):
        self.assertEqual(self.request().status_code,200)
        code=self.code()
        self.assertNotIn(code,EmailRecoveryCode.objects.get(pk=key_for(self.user.email)).digest)
        self.assertIn(code,mail.outbox[0].alternatives[0].content)
        self.assertEqual(mail.outbox[0].alternatives[0].mimetype,'text/html')
        self.assertEqual(self.confirm(code).status_code,200)
        self.user.refresh_from_db()
        self.assertTrue(self.user.check_password('Fresh!Strong-8736'))
        self.assertFalse(SessionToken.objects.filter(user=self.user).exists())
        self.assertEqual(self.confirm(code).status_code,400)
    def test_recipient_generic_and_cooldown(self):
        known=self.request()
        missing=self.request('missing@example.org')
        self.assertEqual(known.json(),missing.json())
        self.request()
        self.assertEqual(len(mail.outbox),1)
    def test_limit_wrong_attempts(self):
        self.request()
        code=self.code()
        wrong='000000' if code!='000000' else '000001'
        for _ in range(5):
            self.assertEqual(self.confirm(wrong).status_code,400)
        self.assertEqual(self.confirm(code).status_code,400)
        self.assertTrue(EmailRecoveryCode.objects.get(pk=key_for(self.user.email)).consumed)
    def test_email_change_invalidates(self):
        self.request()
        code=self.code()
        self.user.email='new@example.org'; self.user.save(update_fields=['email'])
        self.assertEqual(self.confirm(code).status_code,400)
    def test_expired(self):
        self.request();code=self.code()
        EmailRecoveryCode.objects.update(expires_at=timezone.now()-timedelta(seconds=1))
        self.assertEqual(self.confirm(code).status_code,400)
    def test_smtp_failure_consumes(self):
        with patch('core.email_recovery.mail_code',side_effect=RuntimeError):
            self.assertEqual(self.request().status_code,200)
        self.assertTrue(EmailRecoveryCode.objects.get(pk=key_for(self.user.email)).consumed)
    def test_staff_not_sent(self):
        self.user.is_staff=True;self.user.save(update_fields=['is_staff'])
        self.assertEqual(self.request().status_code,200)
        self.assertFalse(getattr(mail,'outbox',[]))
    def test_missing_configuration(self):
        with override_settings(EMAIL_HOST=''):
            self.assertEqual(self.request().status_code,503)
