"""Bilingual transactional mail. No provider calls or business mutations in enqueue."""
import hashlib
from urllib.parse import urlsplit
from django.conf import settings
from django.core.mail import EmailMultiAlternatives
from django.template.loader import render_to_string
from django.db import transaction
from django.utils.crypto import salted_hmac
from .models import MailboxProof, MailOutbox

# (Arabic title, English title, Arabic body, English body)
COPY = {
'welcome': ('أهلاً بك في ريلاكسيا','Welcome to Relaxia','تم تأكيد بريدك. استمتع بتجربة تواصل آمنة واكتشف عالم ريلاكسيا.','Your email is confirmed. Explore Relaxia and enjoy a safe social experience.'),
'verify': ('تأكيد بريدك الإلكتروني','Confirm your email','أكد ملكية بريدك خلال 15 دقيقة. إذا لم تطلب ذلك، تجاهل الرسالة.','Confirm ownership of your email within 15 minutes. Ignore this message if you did not request it.'),
'recovery': ('رمز استعادة حسابك','Recover your account','استخدم الرمز في صفحة الاستعادة قبل انتهاء صلاحيته. لا تشاركه مع أحد.','Enter the code on the recovery page before it expires. Never share it.'),
'login': ('تنبيه تسجيل دخول','Sign-in alert','تم تسجيل الدخول إلى حسابك. إن لم تكن أنت، غيّر كلمة المرور من داخل التطبيق.','A sign-in succeeded. If that was not you, change your password inside the app.'),
'topup': ('تم تسجيل شحن الرصيد','Wallet top-up recorded','تم تسجيل إيداع رصيد مؤكد؛ راجع تفاصيل الحركة في سجل حسابك داخل التطبيق.','A confirmed top-up was recorded. View the transaction details in your account history.'),
'purchase': ('إيصال شراء','Purchase receipt','تم تسجيل عملية شراء مؤكدة. راجع التفاصيل في سجل العمليات داخل التطبيق؛ هذه ليست فاتورة ضريبية.','A confirmed purchase was recorded. See your in-app history for details. This is not a tax invoice.'),
'booking_confirm': ('تم قبول حجزك','Booking accepted','تم قبول الحجز. راجع الموعد والشروط والتفاصيل المحدثة داخل التطبيق.','Your booking was accepted. Review the current details and terms in the app.'),
'booking_cancel': ('تم إلغاء الحجز','Booking cancelled','تغيرت حالة حجزك إلى الإلغاء أو الاسترداد. راجع حالة الرصيد الفعلية داخل التطبيق.','Your booking was cancelled or refunded. Check the actual balance status in the app.'),
'withdrawal': ('تحديث طلب السحب','Withdrawal update','تغيرت حالة طلب السحب. راجع تفاصيل العملية في حسابك. هذه الرسالة ليست إثبات تحويل بنكي أو بلوكشين.','Your withdrawal status changed. Check your account for details. This email is not proof of a bank or blockchain transfer.'),
'vip': ('تم تفعيل عضوية VIP','VIP membership activated','تم تفعيل عضويتك. يمكنك الاطلاع على المزايا ومدة العضوية من الملف الشخصي.','Your membership is active. View its benefits and duration in your profile.'),
'offer': ('عرض خاص من ريلاكسيا','An offer from Relaxia','عرض اختياري للمشتركين في الرسائل التسويقية. اطّلع على الشروط وتاريخ الانتهاء في التطبيق.','An optional offer for marketing subscribers. Check the terms and expiry in the app.'),
'security_email': ('تنبيه تغيير البريد','Email change alert','تم تحديث البريد المرتبط بالحساب. إذا لم تطلب ذلك، تواصل مع دعم ريلاكسيا.','The account email was changed. If you did not request this, contact Relaxia support.'),
'security_password': ('تم تغيير كلمة المرور','Password changed','تم تحديث كلمة مرور حسابك. إذا لم تقم بذلك، استعد حسابك عبر القنوات الرسمية.','Your password was updated. If you did not do this, recover your account through official channels.'),
}
LABELS = {
'pending': ('قيد المراجعة','Under review'),
'approved': ('تمت الموافقة','Approved'),
'rejected': ('مرفوض','Rejected'),
'verification_required': ('بانتظار التحقق','Verification required'),
'paid': ('مكتمل وفق السجل','Completed in ledger'),
'provider_review': ('مراجعة البوابة','Provider review'),
'accepted': ('مقبول','Accepted'), 'cancelled': ('ملغى','Cancelled'), 'refunded': ('مسترد في السجل','Refunded in ledger'),
}
AUTO_KINDS = {'welcome','login','topup','purchase','vip','booking_confirm','booking_cancel','withdrawal','security_password'}


def mailbox_key(email):
    return salted_hmac('relaxia-mailbox-proof', email.strip().lower(),algorithm='sha256').hexdigest()


def safe_link(url):
    if not url:
        return ''
    p=urlsplit(url)
    origin=urlsplit(settings.RELAXIA_EMAIL_PUBLIC_ORIGIN)
    if (p.scheme!='https' or not origin.hostname or origin.username or origin.password or p.username or p.password or p.netloc!=origin.netloc
            or origin.scheme!='https' or origin.path not in ('','/') or origin.query or origin.fragment):
        raise ValueError('unsafe mail link')
    return url


def render_message(kind, data=None):
    """Returns subject, plain text and HTML. Django autoescapes HTML fields."""
    data=data or {}
    a,e,ab,eb=COPY[kind]
    status=LABELS.get(data.get('status'),('',''))
    link=safe_link(data.get('link',''))
    unsubscribe=safe_link(data.get('unsubscribe',''))
    if kind=='offer' and not unsubscribe:
        raise ValueError('Promotional render requires an unsubscribe link')
    ctx={'ar_title':a,'en_title':e,'ar_body':ab,'en_body':eb,'reference':str(data.get('reference',''))[:100],
         'status_ar':status[0],'status_en':status[1],'code':str(data.get('code',''))[:300],
         'minutes':data.get('minutes'),'link':link,'unsubscribe':unsubscribe,
         'link_ar':'تأكيد البريد' if kind=='verify' else 'فتح ريلاكسيا',
         'link_en':'Confirm email' if kind=='verify' else 'Open Relaxia'}
    return f'Relaxia | {a} • {e}',render_to_string('core/mail/brand.txt',ctx),render_to_string('core/mail/brand.html',ctx)


def build_message(kind,email,data=None,headers=None):
    subject,plain,html=render_message(kind,data)
    mail=EmailMultiAlternatives(subject,plain,settings.DEFAULT_FROM_EMAIL,[email],headers=headers or {})
    mail.attach_alternative(html,'text/html')
    return mail


def enqueue(kind,user,event,data=None):
    """Call in the same transaction as the verified domain event. No SMTP here."""
    if not settings.RELAXIA_TRANSACTIONAL_EMAIL_ENABLED or kind not in AUTO_KINDS or not user.is_active or not user.email:
        return False
    key=mailbox_key(user.email)
    if not MailboxProof.objects.filter(user_id=user.pk,verified_key=key).exists():
        return False
    # Allow only minimal metadata. Do not persist arbitrary payloads, balances,
    # private conversation details, external payment IDs, or credentials.
    raw=data or {}
    safe={'reference':str(raw.get('reference',''))[:100],'status':raw.get('status','') if raw.get('status') in LABELS else ''}
    digest=hashlib.sha256(f'{kind}:{user.pk}:{event}'.encode()).hexdigest()
    _,created=MailOutbox.objects.get_or_create(key=digest, defaults={'user':user,'mailbox_key':key,'kind':kind,'data':safe})
    return created


def invalidate_mailbox(user):
    MailboxProof.objects.filter(user_id=user.pk).update(verified_key='',pending_key='',nonce_digest='',expires_at=None)
