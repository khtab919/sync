#!/bin/bash
set -eu
python manage.py collectstatic --noinput
python fetch_live_sdk.py --verify-static
test -w /app/media
python manage.py process_reels --loop &
worker=$!
pids=("$worker")
# Railway does not run compose.yaml's push-worker sidecar. Explicit rollout
# gate and a readable credential file are required; never log credentials.
if [[ "${LAYALI_PUSH_ENABLED:-0}" == "1" && -n "${FCM_PROJECT_ID:-}" && -n "${GOOGLE_APPLICATION_CREDENTIALS:-}" && -f "${GOOGLE_APPLICATION_CREDENTIALS:-}" && -r "${GOOGLE_APPLICATION_CREDENTIALS:-}" ]]; then
  python manage.py deliver_push --loop &
  pids+=("$!")
fi
gunicorn config.wsgi:application --bind "0.0.0.0:${PORT:-8000}" --workers 2 --threads 4 --timeout 90 --access-logfile - &
pids+=("$!")
trap 'kill "${pids[@]}" 2>/dev/null || true' EXIT
trap 'exit 0' TERM INT
wait -n "${pids[@]}"
exit 1
