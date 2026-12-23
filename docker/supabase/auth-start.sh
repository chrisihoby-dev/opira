#!/bin/sh
# Starts the auth server, unless its settings would hand accounts to the wrong person.
#
# With an outside provider such as Google, the auth server links a sign-in to the account that already has the same
# e-mail. With auto-confirm, anyone can make that account first, with an address that is not theirs: the owner's first
# Google sign-in then lands in it, and the password of whoever made it still opens it. So the two never run together.
#
# The check is here rather than in supabase-init, which only runs once the auth server answers: a web container left
# from an earlier start would already be serving it.
#
# It also warns, without stopping, when e-mail addresses must be confirmed but no mail server answers: the accounts would
# be created, and their owners never get the link that opens them.
set -eu

# The values GoTrue reads as false; it does not start on an empty or unknown one.
is_off() {
  case "$1" in
    0 | f | F | false | FALSE | False) return 0 ;;
    *) return 1 ;;
  esac
}

if ! is_off "${GOTRUE_EXTERNAL_GOOGLE_ENABLED:-}" && ! is_off "${GOTRUE_MAILER_AUTOCONFIRM:-}"; then
  echo "[supabase-auth] NOT STARTED: Google sign-in needs confirmed e-mail addresses, and auto-confirm is on." >&2
  echo "[supabase-auth] Set STACK_EMAIL_AUTOCONFIRM=false, and COMPOSE_PROFILES=mail for the local mail catcher" >&2
  echo "[supabase-auth] (or STACK_SMTP_HOST for a mail server of your own). See .env.example, \"Google sign-in\"." >&2
  exit 1
fi

# A few tries, since the mail server may be starting too. It only tests the connection, not the login or the sending.
warn_without_mail_server() {
  host="${GOTRUE_SMTP_HOST:-}"
  port="${GOTRUE_SMTP_PORT:-}"
  for _ in 1 2 3 4 5; do
    if timeout 2 nc -z "$host" "$port" 2>/dev/null; then return 0; fi
    sleep 2
  done
  echo "[supabase-auth] WARNING: e-mail addresses must be confirmed, but no mail server answers at $host:$port." >&2
  echo "[supabase-auth] Until one does, new accounts and older unconfirmed ones cannot log in." >&2
  echo "[supabase-auth] Set COMPOSE_PROFILES=mail for the local mail catcher, or STACK_SMTP_HOST for a mail server" >&2
  echo "[supabase-auth] of your own. See webApp/README.md, \"Confirming emails\"." >&2
}

# In the background: the auth server starts at once, with or without mail.
if is_off "${GOTRUE_MAILER_AUTOCONFIRM:-}"; then
  warn_without_mail_server &
fi

exec auth
