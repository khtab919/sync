#!/bin/bash
set -eu
python manage.py collectstatic --noinput
python fetch_live_sdk.py --verify-static
test -w /app/media
if [[ "${RELAXIA_MAINTENANCE_MODE:-0}" == "1" ]]; then
  python manage.py announce_maintenance
fi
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
gunicorn config.wsgi:application --bind "0.0.0.0:${PORT:-8000}" --workers 2 --threads 4 --timeout 90 --access-logfile - &
pids+=("$!")
trap 'kill "${pids[@]}" 2>/dev/null || true' EXIT
trap 'exit 0' TERM INT
wait -n "${pids[@]}"
exit 1
