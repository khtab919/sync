#!/bin/bash
set -eu
python manage.py collectstatic --noinput
python fetch_live_sdk.py --verify-static
test -w /app/media
python manage.py shell -c '
import os,hashlib
from core import retail_gmail
from core.models import CoinSaleInventory, PaymentGatewayConfig
from core.retail_redeem import checkout_ready
from core.management.commands.fulfill_shopify import mail_ready
try:
 print("RX_STOCK",CoinSaleInventory.objects.get(pk="relaxia-retail").available_units,checkout_ready(),mail_ready(),os.getenv("RELAXIA_RETAIL_MAIL")=="gmail",os.getenv("RELAXIA_COINS_PER_EUR")=="107",flush=True)
except Exception as e: print("RX_STOCK_ERROR",type(e).__name__,flush=True)
try:
 address=os.environ["RELAXIA_GMAIL_FROM"].lower()
 if os.getenv("RAILWAY_SERVICE_ID")=="ffc5c519-1eeb-4ca4-9af2-b15571533172" and hashlib.sha256(address.encode()).hexdigest()=="ecb279b03ac99ac6db5091ed8ea8b060c1603a857b0feae5f74d97bcf00ab763" and retail_gmail.ready() and PaymentGatewayConfig.objects.get_or_create(provider="rx_mail_probe_20261231")[1]:
  print("RX_MAIL_ACK",retail_gmail.deliver("Relaxia | اختبار التسليم 31-12-2026","هذه رسالة اختبار من خادم Relaxia للتحقق من وصول البريد فقط. لم يتم إنشاء طلب أو خصم أي مبلغ أو إصدار كود.",address),flush=True)
except Exception as e: print("RX_MAIL_ERROR",type(e).__name__,getattr(e,"code",0),flush=True)
' || true
python manage.py process_reels --loop &
worker=$!
pids=("$worker")
# Railway does not run compose.yaml's push-worker sidecar. Explicit rollout
# gate and valid dedicated JSON or readable legacy ADC file are required.
# In-memory validation only; never echo credential data or parser errors.
if [[ "${LAYALI_PUSH_ENABLED:-0}" == "1" ]] && python -c 'from core.fcm_credentials import worker_ready; raise SystemExit(0 if worker_ready() else 1)'; then
  python manage.py deliver_push --loop &
  pids+=("$!")
fi
gunicorn config.wsgi:application --bind "0.0.0.0:${PORT:-8000}" --workers 2 --threads 4 --timeout 90 --access-logfile - --access-logformat '%(t)s %(m)s %(U)s %(s)s %(L)s' &
pids+=("$!")
trap 'kill "${pids[@]}" 2>/dev/null || true' EXIT
trap 'exit 0' TERM INT
wait -n "${pids[@]}"
exit 1
