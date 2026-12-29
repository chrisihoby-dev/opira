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
  echo "[supabase-auth] Set STACK_EMAIL_AUTOCONFIRM=false. The mails then stay in the stack (see them at" >&2
  echo "[supabase-auth] http://localhost:8025 by default), unless STACK_SMTP_HOST names a mail server. See .env.example, \"Google sign-in\"." >&2
  exit 1
fi

# STACK_SMTP_HOST alone chooses the mail server. Without it, the port, the user and the password of a server used before
# may still be set: the local mail catcher takes none of them.
if [ "${GOTRUE_SMTP_HOST:-}" = "mailpit" ]; then
  export GOTRUE_SMTP_PORT=1025 GOTRUE_SMTP_USER= GOTRUE_SMTP_PASS=
fi

# It never switches to the local mail catcher by itself: people would wait for a mail that never comes.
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
  echo "[supabase-auth] Check STACK_SMTP_HOST and STACK_SMTP_PORT, or leave STACK_SMTP_HOST empty to keep the mails in the" >&2
  echo "[supabase-auth] stack (http://localhost:8025 by default). See webApp/README.md, \"Confirming emails\"." >&2
}

# How many mails may leave in an hour, for everybody together. The local mail catcher sends nothing out, so its number is
# high: with a low one, a single visitor could use it up, and nobody else would get a link. A mail server of your own
# keeps the auth server's 30, so that strangers cannot be flooded through it, unless STACK_EMAILS_PER_HOUR is set.
if [ -z "${GOTRUE_RATE_LIMIT_EMAIL_SENT:-}" ]; then
  if [ "${GOTRUE_SMTP_HOST:-}" = "mailpit" ]; then
    GOTRUE_RATE_LIMIT_EMAIL_SENT=10000
  else
    GOTRUE_RATE_LIMIT_EMAIL_SENT=30
  fi
  export GOTRUE_RATE_LIMIT_EMAIL_SENT
fi

# Says at each start where the confirmation mails go, so that nobody waits for one in the wrong inbox. Never the user or
# the password.
say_where_mails_go() {
  if [ "${GOTRUE_SMTP_HOST:-}" = "mailpit" ]; then
    echo "[supabase-auth] Confirmation mails are NOT sent: STACK_SMTP_HOST is empty, so they stay in this stack."
    echo "[supabase-auth] Read them at http://localhost:8025 by default. To send them to real inboxes, set the STACK_SMTP_..."
    echo "[supabase-auth] settings: see webApp/README.md, \"Confirming emails\"."
  else
    echo "[supabase-auth] Confirmation mails are sent through ${GOTRUE_SMTP_HOST:-}:${GOTRUE_SMTP_PORT:-}."
  fi
}

# The check runs in the background: the auth server starts at once, with or without mail.
if is_off "${GOTRUE_MAILER_AUTOCONFIRM:-}"; then
  say_where_mails_go
  warn_without_mail_server &
fi

exec auth
