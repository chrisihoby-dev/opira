#!/bin/sh
# Runs when the web container starts (the nginx image runs every executable script of /docker-entrypoint.d/).
#
# Writes /config.json, which the app loads before it starts (webApp/src/app/config/runtime-config.ts), from the
# container's environment. Only the variables that are set are written; the app has same-origin defaults for the rest:
#
#   SUPABASE_ANON_KEY      the public key of role `anon` (required for login)
#   SUPABASE_URL           the auth and storage server, when it is not on the web origin
#   API_BASE_URL           the book API, when it is not at <origin>/api
#   SCRAPER_API_BASE_URL   the collection service, when it is not at <origin>/scraper
#   SCRAPER_WS_BASE_URL    its WebSocket address, when it is not at ws(s)://<host>/scraper
#   MAIL_CATCHER_URL       where the stack shows the mails it keeps instead of sending them: the sign-up and login pages
#                          send the user there. Not written when OWN_MAIL_SERVER is "true", since the mails then reach their inbox
#
# Two feature flags hide what cannot work without the visitor's own credentials. They are ON in the app unless set here:
#
#   GOOGLE_SIGNIN_ENABLED  the Google button on the login and sign-up pages
#   GOOGLE_BOOKS_ENABLED   the Google Books source on the collection page
#
# A flag variable that is NOT SET writes nothing (the app default, on, applies). One that is SET, even to an empty
# value, is written: true when it says exactly "true", false otherwise. So `GOOGLE_BOOKS_ENABLED: ${KEY:+true}` in
# a compose file turns the source off while `KEY` is empty.
#
# The values are public (the browser reads them): never put a secret here.
set -eu

CONFIG=/usr/share/nginx/html/config.json

# Escapes a value for a JSON string: backslashes first, then double quotes.
json_escape() {
  printf '%s' "$1" | sed -e 's/\\/\\\\/g' -e 's/"/\\"/g'
}

entries=""
written=""

add() {
  key="$1"
  value="$2"
  [ -n "$value" ] || return 0
  entries="${entries:+$entries,}\"$key\":\"$(json_escape "$value")\""
  written="${written:+$written }$key"
}

# $2 is "set" when the variable is defined (even empty) and empty otherwise; $3 is its value.
add_flag() {
  key="$1"
  is_set="$2"
  value="$3"
  [ -n "$is_set" ] || return 0
  flag=false
  if [ "$value" = "true" ]; then
    flag=true
  fi
  entries="${entries:+$entries,}\"$key\":$flag"
  written="${written:+$written }$key=$flag"
}

add supabaseAnonKey "${SUPABASE_ANON_KEY:-}"
add supabaseUrl "${SUPABASE_URL:-}"
add apiBaseUrl "${API_BASE_URL:-}"
add scrapperApiBaseUrl "${SCRAPER_API_BASE_URL:-}"
add scrapperWsBaseUrl "${SCRAPER_WS_BASE_URL:-}"
if [ "${OWN_MAIL_SERVER:-}" != "true" ]; then
  add mailCatcherUrl "${MAIL_CATCHER_URL:-}"
fi
add_flag googleSignInEnabled "${GOOGLE_SIGNIN_ENABLED+set}" "${GOOGLE_SIGNIN_ENABLED:-}"
add_flag googleBooksEnabled "${GOOGLE_BOOKS_ENABLED+set}" "${GOOGLE_BOOKS_ENABLED:-}"

printf '{%s}\n' "$entries" > "$CONFIG"
echo "runtime-config: wrote $CONFIG with: ${written:-nothing (same-origin defaults, no anon key: login is off)}"
