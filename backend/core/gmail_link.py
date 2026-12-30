import base64
import hashlib
import hmac
import json
import os
import secrets
import logging
from urllib.error import HTTPError
from urllib.parse import urlencode
from urllib.request import Request, urlopen

from cryptography.fernet import Fernet
from django.db import models
from django.http import HttpResponse, HttpResponseRedirect
from django.middleware.csrf import get_token
from django.utils.html import format_html
from django.views.decorators.cache import never_cache
from django.views.decorators.csrf import csrf_protect
from django.views.decorators.debug import sensitive_post_parameters
from django.views.decorators.http import require_GET, require_http_methods

HOST = "relaxia-mobile-production.up.railway.app"
CALLBACK = "https://" + HOST + "/oauth/google/callback"
SEND = "https://www.googleapis.com/auth/gmail.send"


class RetailGmailLink(models.Model):
    sender = models.EmailField(primary_key=True)
    encrypted = models.TextField(editable=False)


def cipher():
    return Fernet(os.environ["RELAXIA_GMAIL_VAULT_KEY"].encode())


def credentials():
    env = os.environ
    if env.get("RELAXIA_GMAIL_CLIENT_SECRET") and env.get("RELAXIA_GMAIL_REFRESH_TOKEN"):
        return env["RELAXIA_GMAIL_CLIENT_SECRET"], env["RELAXIA_GMAIL_REFRESH_TOKEN"]
    if not env.get("RELAXIA_GMAIL_VAULT_KEY"):
        return None
    sender = env.get("RELAXIA_GMAIL_FROM","").lower()
    row = RetailGmailLink.objects.filter(pk=sender).first()
    if not row:
        return None
    data = json.loads(cipher().decrypt(row.encrypted.encode()))
    if data["sender"] == sender and data["client"] == env.get("RELAXIA_GMAIL_CLIENT_ID"):
        return data["secret"], data["refresh"]


def page(content, status=200, title='ربط Gmail'):
    response = HttpResponse(format_html(
        '<!doctype html><html lang="ar" dir="rtl"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">'
        '<title>Relaxia | {}</title><body style="font:18px/1.65 system-ui;background:#f3f7ff;color:#102049;padding:5%">'
        '<main style="background:white;border-radius:24px;max-width:520px;margin:auto;padding:24px"><h2>Relaxia · {}</h2>{}</main></body></html>', title, title, content), status=status)
    response["Content-Security-Policy"] = "default-src 'none'; style-src 'unsafe-inline'; frame-ancestors 'none'; base-uri 'none'; form-action 'self' https://accounts.google.com"
    response["Referrer-Policy"] = "no-referrer"
    return response


def allowed(request):
    return (request.is_secure() and request.get_host() == HOST and
            all(os.environ.get("RELAXIA_GMAIL_"+k) for k in ("FROM","CLIENT_ID","VAULT_KEY")))


@never_cache
@require_http_methods(["GET","POST"])
@sensitive_post_parameters()
@csrf_protect
def start(request):
    if not allowed(request):
        return page("الربط غير متاح.",503)
    if request.method == "GET":
        response = page(format_html(
            '<p>لصاحب متجر Relaxia فقط. استخدم سرّ عميل الويب الجديد من Google Cloud. لا تدخل كلمة مرور بريدك.</p>'
            '<p>في Google Cloud افتح العميل الذي يحمل هذا المعرّف بالضبط. استخدم زر النسخ بجوار Client secret. إذا لم يعد ظاهرًا، اختر Add Secret للعميل نفسه.</p><div dir="ltr" style="overflow-wrap:anywhere">{}</div>'
            '<form method="post" autocomplete="off"><input name="client_id" type="hidden" value="{}"><input name="csrfmiddlewaretoken" type="hidden" value="{}">'
            '<label>Client secret<input name="secret" dir="ltr" type="password" required maxlength="256" autocomplete="off" style="padding:12px;width:100%;box-sizing:border-box;margin:12px 0"></label>'
            '<p>بعد موافقتك، سيخزّن الخادم بيانات التفويض مشفّرة لإرسال أكواد الشحن. لا نطلب قراءة رسائلك.</p>'
            '<button style="background:#154ed6;color:white;padding:14px;border:0;border-radius:16px;width:100%;font-size:17px">المتابعة إلى Google</button></form>',os.environ["RELAXIA_GMAIL_CLIENT_ID"],os.environ["RELAXIA_GMAIL_CLIENT_ID"],get_token(request)))
        # A no-referrer form POST sends Origin: null in Chrome, which Django rejects.
        response["Referrer-Policy"] = "same-origin"
        return response
    if request.POST.get("client_id") != os.environ["RELAXIA_GMAIL_CLIENT_ID"]:
        return page(format_html('<p>تغيّر معرّف العميل.</p><a href="{}">افتح صفحة الربط الجديدة</a>', '/oauth/google/start'),400)
    secret = request.POST.get("secret","").strip()
    if not secret.startswith("GOCSPX-") or not 20 <= len(secret) <= 256 or not secret.isascii() or any(ch.isspace() for ch in secret):
        return page("تحقق من سرّ عميل الويب الجديد.",400)
    state, verifier = secrets.token_urlsafe(32), secrets.token_urlsafe(50)
    request.session.cycle_key()
    request.session["rx_gmail"] = cipher().encrypt(json.dumps([state,verifier,secret]).encode()).decode()
    challenge = base64.urlsafe_b64encode(hashlib.sha256(verifier.encode()).digest()).decode().rstrip("=")
    params = dict(client_id=os.environ["RELAXIA_GMAIL_CLIENT_ID"],redirect_uri=CALLBACK,
                  response_type="code",scope="openid email "+SEND,access_type="offline",
                  prompt="select_account consent",state=state,code_challenge=challenge,code_challenge_method="S256")
    return HttpResponseRedirect("https://accounts.google.com/o/oauth2/v2/auth?"+urlencode(params))


def fetch(req):
    with urlopen(req,timeout=10) as response:
        return json.load(response)


@never_cache
@require_GET
def callback(request):
    flow=request.session.pop("rx_gmail",None)
    if not allowed(request) or not flow or not request.GET.get("code"):
        return page("لا توجد عملية ربط صالحة. ابدأ من صفحة الربط.",400)
    stage = "session"
    try:
        state,verifier,secret=json.loads(cipher().decrypt(flow.encode(),ttl=600))
        if not hmac.compare_digest(state,request.GET.get("state","")):
            return page("طلب غير صالح.",400)
        client=os.environ["RELAXIA_GMAIL_CLIENT_ID"]
        form=urlencode(dict(client_id=client,client_secret=secret,code=request.GET["code"],
                            redirect_uri=CALLBACK,code_verifier=verifier,grant_type="authorization_code"))
        stage = "token"
        result=fetch(Request("https://oauth2.googleapis.com/token",data=form.encode()))
        if SEND not in result.get("scope","").split() or not result.get("refresh_token"):
            return page("لم تمنح صلاحية الإرسال المستمر. أعد الربط.",400)
        stage = "identity"
        info=fetch(Request("https://openidconnect.googleapis.com/v1/userinfo",
                           headers={"Authorization":"Bearer "+result["access_token"]}))
        sender=os.environ["RELAXIA_GMAIL_FROM"].lower()
        if info.get("email_verified") is not True or info.get("email","").lower()!=sender:
            return page("لم يتم الربط. اختر بريد المرسل المعتمد للمتجر.",403)
        data=dict(client=client,secret=secret,sender=sender,refresh=result["refresh_token"])
        encrypted=cipher().encrypt(json.dumps(data).encode()).decode()
        stage = "storage"
        RetailGmailLink.objects.update_or_create(sender=sender,defaults={"encrypted":encrypted})
    except HTTPError as exc:
        try:
            reason = json.loads(exc.read(4096)).get("error")
        except Exception:
            reason = None
        if reason not in ("invalid_client", "invalid_grant", "redirect_uri_mismatch", "unauthorized_client"):
            reason = "provider_error"
        logging.getLogger(__name__).warning("gmail_link stage=%s status=%s reason=%s", stage, exc.code, reason)
        if stage == "token" and reason == "invalid_client":
            return page(format_html(
                '<p>رفضت Google بيانات العميل (invalid_client). تحقق من استخدام مفتاح نشط للمعرّف التالي.</p>'
                '<div dir="ltr" style="overflow-wrap:anywhere">{}</div>'
                '<p>انسخ المفتاح مباشرة من Google Cloud. لا تستخدم صورة الشاشة.</p>'
                '<a href="{}">إعادة الربط</a>',client,'/oauth/google/start'),400)
        if reason == "invalid_grant":
            return page("رفضت Google رمز التفويض (invalid_grant). ابدأ من صفحة الربط مجددًا دون تحديث صفحة العودة.",400)
        if reason == "redirect_uri_mismatch":
            return page("عنوان العودة غير مطابق (redirect_uri_mismatch).",400)
        return page("تعذر إتمام الربط مع Google في مرحلة " + stage + " (" + reason + ").",400)
    except Exception as exc:
        logging.getLogger(__name__).warning("gmail_link stage=%s type=%s", stage, type(exc).__name__)
        return page("تعذر إكمال الربط. أبلغ المسؤول عن المرحلة التالية فقط: " + stage, 400)

    return page("تم ربط البريد بنجاح. لم يتم إرسال أي رسالة بعد.")
