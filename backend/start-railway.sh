#!/bin/bash
set -eu
python manage.py collectstatic --noinput
python fetch_live_sdk.py --verify-static
test -w /app/media
python manage.py process_reels --loop &
worker=$!
gunicorn config.wsgi:application --bind "0.0.0.0:${PORT:-8000}" --workers 2 --threads 4 --timeout 90 --access-logfile - &
api=$!
trap 'kill "$worker" "$api" 2>/dev/null || true' EXIT
trap 'exit 0' TERM INT
wait -n "$worker" "$api"
exit 1
