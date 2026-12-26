"""Read-only release diagnostics. Never prints secrets or private account data."""
import json,os
from pathlib import Path
from django.core.management.base import BaseCommand
from django.db import connection
from django.db.migrations.executor import MigrationExecutor
from django.conf import settings
class Command(BaseCommand):
    def handle(self,*args,**options):
        from core.models import PushDelivery,UploadSession
        from core.fcm_credentials import JSON_ENV,credentials_configured,worker_ready
        from core.fcm_pilot import PILOT_SEND,configured_pilot,bound_pilot,pilot_target,pilot_pending_row
        plan=MigrationExecutor(connection).migration_plan(MigrationExecutor(connection).loader.graph.leaf_nodes())
        result={'build':'11.6','database':connection.vendor,'pending_migrations':len(plan),'push_project_configured':bool(os.environ.get('FCM_PROJECT_ID')),'push_credentials_file_present':Path(os.environ.get('GOOGLE_APPLICATION_CREDENTIALS','/nonexistent')).is_file(),'email_configured':bool(settings.EMAIL_HOST and settings.DEFAULT_FROM_EMAIL),'media_probe_enabled':os.environ.get('MEDIA_PROBE_ENABLED')=='1','live_configured':os.environ.get('LAYALI_LIVE_ENABLED')=='1' and bool(os.environ.get('LIVEKIT_API_KEY'))}
        result.update(push_json_credential_present=JSON_ENV in os.environ,
                      push_credentials_configured=credentials_configured(),
                      push_worker_ready=worker_ready())
        pilot=configured_pilot()
        result.update(push_pilot_configured=pilot is not None,
                      push_pilot_send_explicit=os.environ.get(PILOT_SEND)=='1')
        if not plan:
            target=pilot_target(pilot)
            result.update(push_pilot_binding_ready=bound_pilot(pilot),
                          push_pilot_target_ready=target is not None,
                          push_pilot_pending_ready=pilot_pending_row(pilot,target) is not None)
            result.update(push_pending=PushDelivery.objects.filter(sent_at__isnull=True,failed=False).count(),push_failed=PushDelivery.objects.filter(failed=True).count(),incomplete_uploads=UploadSession.objects.filter(media__isnull=True).count())
        self.stdout.write(json.dumps(result,indent=2))
