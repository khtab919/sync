#!/bin/bash
set -eu
python manage.py collectstatic --noinput
python fetch_live_sdk.py --verify-static
test -w /app/media
python manage.py process_reels --loop &
worker=$!
pids=("$worker")
trap 'kill "${pids[@]}" 2>/dev/null || true' EXIT
trap 'exit 0' TERM INT
# Railway has no compose sidecar for live-room reconciliation.
if [[ "${LAYALI_LIVE_ENABLED:-0}" == "1" ]]; then
  python manage.py reconcile_live --loop &
  pids+=("$!")
fi
gunicorn config.wsgi:application --bind "0.0.0.0:${PORT:-8000}" --workers 2 --threads 4 --timeout 90 --access-logfile - &
pids+=("$!")
wait -n "${pids[@]}"
exit 1
