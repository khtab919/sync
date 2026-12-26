#!/bin/bash
set -eu
python manage.py collectstatic --noinput
python fetch_live_sdk.py --verify-static
test -w /app/media
# Railway does not run compose.yaml's push-worker sidecar. Keep the original
# explicit pilot gate; valid dedicated JSON or readable legacy ADC is required.
# Never log credential data or parser errors.
push=()
if [[ "${LAYALI_PUSH_ENABLED:-0}" == "1" ]] && python -c 'from core.fcm_credentials import worker_ready; raise SystemExit(0 if worker_ready() else 1)'; then
  push=(--push)
fi
exec python railway_supervisor.py "${push[@]}"
