"""Explicit worker; claim each message once. Uncertain SMTP delivery needs reconciliation."""
from django.conf import settings
from django.core.management.base import BaseCommand, CommandError
from django.db import transaction
from core.brand_mail import build_message, mailbox_key, AUTO_KINDS
from core.models import MailOutbox, MailboxProof


class Command(BaseCommand):
    help='Deliver verified-mailbox transactional outbox (no marketing or unverified recipients).'

    def add_arguments(self, parser):
        parser.add_argument('--limit', type=int, default=25)

    def handle(self,*args,**opts):
        if not (settings.RELAXIA_TRANSACTIONAL_EMAIL_ENABLED and settings.EMAIL_HOST and settings.DEFAULT_FROM_EMAIL):
            raise CommandError('Transactional mail is not configured/enabled.')
        for _ in range(max(1,min(100,opts['limit']))):
            with transaction.atomic():
                row=MailOutbox.objects.select_for_update().filter(state='pending').order_by('created_at').first()
                if row is None:return
                user=row.user
                if (row.kind not in AUTO_KINDS or not user.is_active or not user.email
                        or mailbox_key(user.email)!=row.mailbox_key
                        or not MailboxProof.objects.filter(user=user,verified_key=row.mailbox_key).exists()):
                    row.state='skipped';row.save(update_fields=['state','updated_at']);continue
                # Commit the claim before SMTP; don't auto-retry on uncertain delivery.
                row.state='sending';row.save(update_fields=['state','updated_at'])
                address=user.email
            try:
                # Recheck just before send, including email changes since queueing.
                user.refresh_from_db()
                if not user.is_active or mailbox_key(user.email)!=row.mailbox_key or not MailboxProof.objects.filter(user=user,verified_key=row.mailbox_key).exists():
                    state='skipped'
                else:
                    message=build_message(row.kind,address,row.data,headers={'Message-ID':f'<{row.key}@relaxia.space>'})
                    state='sent' if message.send(fail_silently=False)==1 else 'uncertain'
            except Exception:
                state='uncertain'
            MailOutbox.objects.filter(pk=row.pk,state='sending').update(state=state)
