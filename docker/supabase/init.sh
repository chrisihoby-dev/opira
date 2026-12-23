#!/bin/sh
# One-shot job of the self-hosted Supabase subset. Safe to run on every start (everything it does is idempotent):
#
#   1. waits for the auth server and for storage;
#   2. creates the public bucket `images` (avatars and book covers), and limits it to raster images;
#   3. applies the row-level security policies of that bucket (docker/supabase/storage-policies.sql);
#   4. creates the scraper's service user, which logs in to the book API (it needs the `admin` role: the book API only
#      accepts collected books from admins);
#   5. only with Google sign-in: takes back the confirmation of accounts that never proved their address
#      (docker/supabase/unconfirm-unproven.sql);
#   6. only with Google sign-in or confirmation mails, unless ENABLE_AUTH_SYNC_WEBHOOK says otherwise: installs the
#      `auth-sync` trigger (docker/supabase/auth-sync-trigger.sql).
#
# It runs in the supabase/postgres image, which already ships `psql` and `curl`.
set -eu

: "${GATEWAY:?GATEWAY is required}"
: "${SERVICE_ROLE_KEY:?SERVICE_ROLE_KEY is required}"
: "${POSTGRES_PASSWORD:?POSTGRES_PASSWORD is required}"
: "${SCRAPER_MAIL:?SCRAPER_MAIL is required}"
: "${SCRAPER_PASSWORD:?SCRAPER_PASSWORD is required}"
DB_HOST="${DB_HOST:-supabase-db}"
# `DROP ... IF EXISTS` on a first run would print a NOTICE per statement: keep the log readable.
export PGOPTIONS="-c client_min_messages=warning"
MAX_WAIT_STEPS=90

log() { echo "[supabase-init] $*"; }

wait_for() {
  name="$1"
  url="$2"
  steps=0
  until curl -fsS -o /dev/null "$url" 2>/dev/null; do
    steps=$((steps + 1))
    if [ "$steps" -ge "$MAX_WAIT_STEPS" ]; then
      log "$name did not answer at $url, giving up"
      exit 1
    fi
    sleep 2
  done
  log "$name is up"
}

wait_for "auth" "$GATEWAY/auth/v1/health"
wait_for "storage" "$GATEWAY/storage/v1/status"

# 1. The bucket. A second run finds it already there.
code=$(curl -s -o /dev/null -w '%{http_code}' -X POST "$GATEWAY/storage/v1/bucket" \
  -H "apikey: $SERVICE_ROLE_KEY" -H "Authorization: Bearer $SERVICE_ROLE_KEY" \
  -H 'Content-Type: application/json' -d '{"id":"images","name":"images","public":true}')
if [ "$code" = "200" ]; then
  log "bucket 'images' created"
elif [ "$(curl -s -o /dev/null -w '%{http_code}' "$GATEWAY/storage/v1/bucket/images" \
  -H "apikey: $SERVICE_ROLE_KEY" -H "Authorization: Bearer $SERVICE_ROLE_KEY")" = "200" ]; then
  log "bucket 'images' already exists"
else
  log "could not create the bucket 'images' (HTTP $code)"
  exit 1
fi

# Raster images only, the four formats of the covers (CoverImageFormat), 5 MB at most (MAX_COVER_BYTES). Any signed-in
# user can call the storage directly, so the check in the web app is not enough: an SVG or XHTML file served from the web
# origin can run a script there. Set on every start, so a bucket made before this rule gets it too.
code=$(curl -s -o /dev/null -w '%{http_code}' -X PUT "$GATEWAY/storage/v1/bucket/images" \
  -H "apikey: $SERVICE_ROLE_KEY" -H "Authorization: Bearer $SERVICE_ROLE_KEY" -H 'Content-Type: application/json' \
  -d '{"public":true,"file_size_limit":5242880,"allowed_mime_types":["image/jpeg","image/png","image/webp","image/gif"]}')
if [ "$code" != "200" ]; then
  log "could not limit the bucket 'images' to raster images (HTTP $code)"
  exit 1
fi
log "bucket 'images' limited to raster images"

# 2. Its policies.
PSQL="psql postgresql://postgres:${POSTGRES_PASSWORD}@${DB_HOST}:5432/postgres -v ON_ERROR_STOP=1 -q"
$PSQL -f /init/storage-policies.sql
log "storage policies applied"

# 3. The scraper's service user. 422 means it exists already.
body=$(printf '{"email":"%s","password":"%s","email_confirm":true,"user_metadata":{"username":"scraper"},"app_metadata":{"roles":["admin","user"]}}' \
  "$SCRAPER_MAIL" "$SCRAPER_PASSWORD")
code=$(curl -s -o /dev/null -w '%{http_code}' -X POST "$GATEWAY/auth/v1/admin/users" \
  -H "apikey: $SERVICE_ROLE_KEY" -H "Authorization: Bearer $SERVICE_ROLE_KEY" \
  -H 'Content-Type: application/json' -d "$body")
case "$code" in
  200) log "scraper user '$SCRAPER_MAIL' created" ;;
  422) log "scraper user '$SCRAPER_MAIL' already exists" ;;
  *) log "could not create the scraper user (HTTP $code)"; exit 1 ;;
esac

# 4. Accounts confirmed without proof, from before Google sign-in was turned on.
case "${GOOGLE_SIGNIN:-false}" in
  1 | t | T | true | TRUE | True)
    $PSQL -f /init/unconfirm-unproven.sql
    log "accounts that never proved their address must confirm it"
    ;;
esac

# 5. The optional user sync: on when the auth server learns what the book API cannot see, a Google user or a confirmed
# address.
sync="${ENABLE_AUTH_SYNC_WEBHOOK:-}"
if [ -z "$sync" ]; then
  case "${GOOGLE_SIGNIN:-false}" in 1 | t | T | true | TRUE | True) sync=true ;; esac
  case "${EMAIL_AUTOCONFIRM:-true}" in 0 | f | F | false | FALSE | False) sync=true ;; esac
fi
if [ "$sync" = "true" ]; then
  $PSQL -v "webhook_url=${AUTH_SYNC_WEBHOOK_URL:?AUTH_SYNC_WEBHOOK_URL is required}" \
    -v "webhook_secret=${AUTH_SYNC_WEBHOOK_SECRET:?AUTH_SYNC_WEBHOOK_SECRET is required}" \
    -f /init/auth-sync-trigger.sql
  log "auth-sync trigger installed"
else
  log "auth-sync trigger skipped (no Google sign-in and no confirmation mails, or ENABLE_AUTH_SYNC_WEBHOOK is not true)"
fi

log "done"
