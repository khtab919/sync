#!/usr/bin/env bash
# Synthetic-only PostgreSQL backup/decrypt/restore/forward-migrate check on CI.
set -euo pipefail
test "${GITHUB_ACTIONS:-}" = true
test "${DB_HOST:-}" = localhost
test "${POSTGRES_DB:-}" = layali
test "${POSTGRES_USER:-}" = layali
test "${POSTGRES_PASSWORD:-}" = test-password
test -n "${PG_TEST_CONTAINER:-}"
src=relaxia_ci_backup_source
dst=relaxia_ci_backup_restore
umask 077
tmp="$(mktemp -d "$RUNNER_TEMP/relaxia-restore.XXXXXX")"
cleanup() {
  # Only disposable fixture database names within the verified CI service.
  docker exec "$PG_TEST_CONTAINER" dropdb --if-exists -U layali "$src" >/dev/null 2>&1 || true
  docker exec "$PG_TEST_CONTAINER" dropdb --if-exists -U layali "$dst" >/dev/null 2>&1 || true
  rm -rf -- "$tmp"
}
trap cleanup EXIT
docker exec "$PG_TEST_CONTAINER" createdb -U layali "$src"
docker exec "$PG_TEST_CONTAINER" createdb -U layali "$dst"
export POSTGRES_DB="$src"
# The actual deployed application has the full built-in Django auth/admin/session
# graph. Migrate it first; targeting core alone on a blank DB only pulls auth's
# swappable first migration and leaves auth_permission.name too short.
python backend/manage.py migrate auth --noinput >/dev/null
python backend/manage.py migrate admin --noinput >/dev/null
python backend/manage.py migrate sessions --noinput >/dev/null
python backend/manage.py migrate core 0050_merge_publication --noinput >/dev/null
python backend/manage.py shell <<'PY'
from django.db import connection
from django.db.migrations.executor import MigrationExecutor
assert connection.settings_dict["NAME"]=="relaxia_ci_backup_source"
a=MigrationExecutor(connection).loader.project_state([("core","0050_merge_publication")]).apps
U=a.get_model("auth","User")
u=U.objects.create(username="synthetic_restore_a",password="!fixture",is_active=True)
v=U.objects.create(username="synthetic_restore_b",password="!fixture",is_active=True)
a.get_model("core","Profile").objects.create(user_id=u.pk,public_id="61351",display_name="Backup fixture")
a.get_model("core","Profile").objects.create(user_id=v.pk,public_id="61352")
a.get_model("core","Wallet").objects.create(user_id=u.pk,balance_cents=745,reserved_cents=20,earned_coins=100)
a.get_model("core","Message").objects.create(sender_id=u.pk,recipient_id=v.pk,body="synthetic restored message")
a.get_model("core","Service").objects.create(owner_id=u.pk,title="synthetic restored service",description="fixture only",price_cents=100,approved=True)
a.get_model("core","Reel").objects.create(owner_id=u.pk,video_url="https://fixture.invalid/video.mp4",caption="synthetic restored reel",approved=True)

PY
docker exec "$PG_TEST_CONTAINER" pg_dump -U layali --format=custom "$src" > "$tmp/synthetic.dump"
test -s "$tmp/synthetic.dump"
openssl rand -hex 32 > "$tmp/key"
gpg --batch --pinentry-mode loopback --passphrase-file "$tmp/key" --symmetric --cipher-algo AES256 --output "$tmp/synthetic.dump.gpg" "$tmp/synthetic.dump"
gpg --batch --pinentry-mode loopback --passphrase-file "$tmp/key" --decrypt "$tmp/synthetic.dump.gpg" > "$tmp/restored.dump"
cmp "$tmp/synthetic.dump" "$tmp/restored.dump"
docker exec -i "$PG_TEST_CONTAINER" pg_restore --list < "$tmp/restored.dump" >/dev/null
docker exec -i "$PG_TEST_CONTAINER" pg_restore --exit-on-error --no-owner --no-privileges -U layali -d "$dst" < "$tmp/restored.dump"
export POSTGRES_DB="$dst"
python backend/manage.py migrate core 0052_merge_message_photo_engagement --noinput >/dev/null
python backend/manage.py shell <<'PY'
from django.db import connection
from core.models import Profile,Wallet,Message,MessageRequest,PhotoLike
assert connection.settings_dict["NAME"]=="relaxia_ci_backup_restore"
p=Profile.objects.get(public_id="61351")
w=Wallet.objects.get(user_id=p.user_id)
assert (w.balance_cents,w.reserved_cents,w.earned_coins)==(745,20,100)
assert Message.objects.get(sender_id=p.user_id).body=="synthetic restored message"
assert not MessageRequest.objects.exists() and not PhotoLike.objects.exists()
print("PASS encrypted synthetic PostgreSQL custom dump, complete restore, forward migration, preserved account/wallet/message.")
PY
# Exercise the actual new nullable link/digest migration on restored fixtures.
python backend/manage.py migrate core 0053_reel_service_booking_review --noinput >/dev/null
python backend/manage.py shell <<'PY'
from django.db import connection
from core.models import Profile,Wallet,Message,Service,Reel
assert connection.settings_dict["NAME"]=="relaxia_ci_backup_restore"
p=Profile.objects.get(public_id="61351")
w=Wallet.objects.get(user_id=p.user_id)
assert (w.balance_cents,w.reserved_cents,w.earned_coins)==(745,20,100)
assert Message.objects.get(sender_id=p.user_id).body=="synthetic restored message"
assert Service.objects.get(owner_id=p.user_id,title="synthetic restored service").reel_booking_review_digest==""
assert Reel.objects.get(owner_id=p.user_id,caption="synthetic restored reel").booking_service_id is None
print("PASS 0053 synthetic restore preserved account, balance, message, old service and ordinary reel.")
PY

# Exercise the only additional schema on the restored production-baseline fixture.
python backend/manage.py migrate core 0056_ad_privacy_consent --noinput >/dev/null
python backend/manage.py shell <<'PY'
from django.db import connection
from core.models import Profile,Wallet,Message,Service,Reel,AdPrivacyConsent
assert connection.settings_dict["NAME"]=="relaxia_ci_backup_restore"
p=Profile.objects.get(public_id="61351")
w=Wallet.objects.get(user_id=p.user_id)
assert (w.balance_cents,w.reserved_cents,w.earned_coins)==(745,20,100)
assert Message.objects.get(sender_id=p.user_id).body=="synthetic restored message"
assert Service.objects.filter(owner_id=p.user_id,title="synthetic restored service").exists()
assert Reel.objects.filter(owner_id=p.user_id,caption="synthetic restored reel").exists()
assert not AdPrivacyConsent.objects.exists()
print("PASS 0056 synthetic restore preserved existing account, wallet, message, service and reel; no users implicitly opted in.")
PY
