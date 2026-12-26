import time
from django.core.management.base import BaseCommand
from core.push import send_one
from core.fcm_credentials import worker_ready
class Command(BaseCommand):
    help='Deliver committed push events; requires FCM_PROJECT_ID and Google application credentials.'
    def add_arguments(self,parser):parser.add_argument('--loop',action='store_true')
    def handle(self,*args,**options):
        # All managed worker entrypoints are off unless the explicit
        # short-lived, recipient-only delivery pilot is configured.
        # A supervised loop stays idle when the time window closes instead
        # of crashing/restarting the web service. One-shot calls return.
        if not options['loop'] and not worker_ready():return
        while True:
            sent=send_one() if worker_ready() else False
            if not options['loop']:break
            if not sent:time.sleep(3)
