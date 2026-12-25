"""Build a standalone, offline HTML sample gallery; never send emails."""
from html import escape
from pathlib import Path
from django.core.management.base import BaseCommand
from django.test.utils import override_settings
from core.brand_mail import render_message,COPY

class Command(BaseCommand):
    def add_arguments(self,parser):
        parser.add_argument('destination')
    def handle(self,*args,**opts):
        cards=[]
        with override_settings(RELAXIA_EMAIL_PUBLIC_ORIGIN='https://preview.relaxia.invalid'):
            for i,(kind,copy) in enumerate(COPY.items(),1):
                data={}
                if kind=='verify':data={'link':'https://preview.relaxia.invalid/verify','minutes':15}
                elif kind=='recovery':data={'code':'123456','minutes':10}
                elif kind=='offer':data={'unsubscribe':'https://preview.relaxia.invalid/unsubscribe'}
                elif kind in ('topup','purchase','booking_confirm','booking_cancel','withdrawal','vip'):
                    data={'reference':f'DEMO-{i:04d}','status':{'booking_confirm':'accepted','booking_cancel':'cancelled','withdrawal':'pending'}.get(kind,'')}
                _,plain,markup=render_message(kind,data)
                # Gallery links are deliberately inert; no requests or writes.
                markup=markup.replace('https://preview.relaxia.invalid/verify','#preview').replace('https://preview.relaxia.invalid/unsubscribe','#preview')
                cards.append(f'<article><h2>{i:02d} · {escape(copy[0])} | {escape(copy[1])}</h2><iframe title="{escape(copy[1],quote=True)}" sandbox="" loading="lazy" srcdoc="{escape(markup,quote=True)}"></iframe><details><summary>Plain text / نسخة نصية</summary><pre>{escape(plain)}</pre></details></article>')
        output='''<!doctype html><html lang="ar" dir="rtl"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Relaxia | Email Studio</title><style>*{box-sizing:border-box}body{margin:0;background:#0b1528;color:#edf3ff;font:16px Arial,sans-serif}header{padding:30px;text-align:center;background:#142850}header strong{font-size:32px;color:#adc1ff}p{line-height:1.8}main{max-width:1200px;margin:auto;padding:18px;display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,470px),1fr));gap:18px}article{background:#13223d;border:1px solid #304e81;border-radius:20px;padding:12px}h2{font-size:16px;line-height:1.5;padding:0 8px}iframe{width:100%;height:760px;border:0;border-radius:14px;background:#eaf0fb}pre{white-space:pre-wrap;word-break:break-word;font-size:13px;line-height:1.6}details{padding:12px}</style><body><header><strong dir="ltr">Relaxia ✦ EMAIL STUDIO</strong><h1>معرض رسائل ريلاكسيا</h1><p>13 نموذجًا عربيًا وإنجليزيًا • بيانات وهمية فقط • الروابط غير فعالة<br>Review-only templates. No mail sent.</p></header><main>'''+''.join(cards)+'</main></body></html>'
        Path(opts['destination']).write_text(output,encoding='utf-8')
