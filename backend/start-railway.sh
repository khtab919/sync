#!/bin/bash
set -eu
python manage.py collectstatic --noinput
python fetch_live_sdk.py --verify-static
test -w /app/media
python manage.py shell -c '
from core.management.commands import fulfill_shopify as f
from core.retail_shop_link import access_token,signing_key
import json
def probe():
 stage="preflight"
 try:
  print("RXAUDIT state",f.checkout_ready(),f.mail_ready(),bool(signing_key()),f.os.getenv("RELAXIA_COINS_PER_EUR")=="107",flush=True)
  oid="gid://shopify/Order/11356793831718"
  print("RXAUDIT claim",f.RetailCoinClaim.objects.filter(provider_order=oid).exists(),flush=True)
  stage="request"
  token=access_token()
  req=f.Request("https://gaqhd6-m0.myshopify.com/admin/api/2026-10/graphql.json",data=json.dumps({"query":f.QUERY,"variables":{"id":oid}}).encode(),headers={"Content-Type":"application/json","X-Shopify-Access-Token":token})
  with f.urlopen(req,timeout=10) as response: data=json.load(response)
  for e in data.get("errors",[]):
   print("RXAUDIT graphql",str(e.get("extensions",{}).get("code"))[:35],str(e.get("path"))[:65],flush=True)
  o=data["data"]["order"]
  stage="verify"
  f.verify(o)
  stage="account"
  if o.get("email"):
   users=f.get_user_model().objects.filter(email__iexact=o["email"])
   print("RXAUDIT matches",users.count(),users.filter(is_active=True,is_staff=False,is_superuser=False).count(),flush=True)
  else:print("RXAUDIT noemail",flush=True)
 except Exception as e: print("RXAUDIT failure",stage,type(e).__name__,getattr(e,"code",0),flush=True)
probe()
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
