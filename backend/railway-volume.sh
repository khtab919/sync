#!/bin/sh
set -eu
chown layali:layali /app/media
exec setpriv --reuid=layali --regid=layali --init-groups bash /app/start-railway.sh
