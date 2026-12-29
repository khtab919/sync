from django.contrib.auth import get_user_model
from django.core.management.base import BaseCommand
from django.db import transaction
from core.maintenance import enabled, MESSAGE, REASON
from core.models import UserNotification

class Command(BaseCommand):
    help = "Publish one genuine maintenance announcement per active account."

    def handle(self, *args, **options):
        if not enabled():
            return
        reference = "relaxia-maintenance-20261228"
        User = get_user_model()
        # Lock each existing account to make repeated startup safe.
        created = 0
        for user_id in User.objects.filter(is_active=True).values_list("pk", flat=True).iterator():
            with transaction.atomic():
                if not User.objects.select_for_update().filter(pk=user_id, is_active=True).exists():
                    continue
                if not UserNotification.objects.filter(user_id=user_id, kind="maintenance", reference=reference).exists():
                    UserNotification.objects.create(user_id=user_id, kind="maintenance",
                        reference=reference, title=MESSAGE, body=REASON)
                    created += 1
        self.stdout.write(f"Maintenance announcements created: {created}")
