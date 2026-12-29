# BookUi

This project was generated using [Angular CLI](https://github.com/angular/angular-cli) version 20.2.2.

## Configuration

The web app has **no build-time configuration**: it loads `/config.json` before it starts (`src/app/config/runtime-config.ts`)
and overlays it on same-origin defaults (`src/environments/environment.ts`):

| Setting | Default (the app is served by the stack's nginx) |
| :--- | :--- |
| book API | `<origin>/api` |
| collection service (REST and WebSocket) | `<origin>/scraper` |
| auth and storage (`@supabase/supabase-js` appends `/auth/v1` and `/storage/v1`) | `<origin>` |
| anon key | none: **required for login** |

In the Docker stack the web container writes `config.json` when it starts, from its environment
(`docker-entrypoint.d/40-runtime-config.sh`):

| Variable | Meaning |
| :--- | :--- |
| `SUPABASE_ANON_KEY` | the public key of role `anon` (the compose file sets the demo one) |
| `SUPABASE_URL`, `API_BASE_URL`, `SCRAPER_API_BASE_URL`, `SCRAPER_WS_BASE_URL` | only when a backend is **not** on the web origin |
| `MAIL_CATCHER_URL`, `OWN_MAIL_SERVER` | where the stack shows the mails it keeps; the sign-up and login pages send the user there. Not written when `OWN_MAIL_SERVER` is `true`: the mails then reach the user's inbox. The compose file sets both |
| `GOOGLE_SIGNIN_ENABLED`, `GOOGLE_BOOKS_ENABLED` | feature flags: hide the Google button (login and sign-up) and the Google Books source. **On unless set**; a variable that is set, even empty, is written as `true` only if it says exactly `true`. The compose file sets them from the credentials you give it (below) |

The values are public (the browser reads them): never put a secret there. To change the configuration, change the
container's environment and restart it; there is no rebuild.

## Supabase Authentication

Login and sign-up use `@supabase/supabase-js` against the stack's self-hosted auth server (GoTrue), reached through the
web app's nginx at `<origin>/auth/v1`. E-mail and password work out of the box: a sign-up is confirmed at once and no
e-mail is sent (to change that, see [Confirming emails](#confirming-emails)). OAuth providers (Google, GitHub...) are off
by default; enabling one needs a provider client id and a redirect URL `<origin>/home` allowed on the auth server.

To run the web app against a hosted Supabase project instead, serve a `config.json` with that project's `supabaseUrl`
and `supabaseAnonKey`.

### Optional: Google sign-in and Google Books (they need your own credentials)

A fresh `docker compose up` has neither, so the login and sign-up pages show no Google button and the collection page
offers no Google Books source (a button that can only fail is worse than none). To enable them, put the values in `.env`:

| To enable | Set | Notes |
| :--- | :--- | :--- |
| Google sign-in | `STACK_GOOGLE_SIGNIN=true`, `STACK_GOOGLE_CLIENT_ID`, `STACK_GOOGLE_CLIENT_SECRET` | In your Google Cloud OAuth client, authorize the redirect `<STACK_PUBLIC_URL>/auth/v1/callback` (default `http://localhost:4200/auth/v1/callback`; `http://localhost` is allowed). The switch must be explicit: the auth server fails to start on an empty boolean. Set `STACK_EMAIL_AUTOCONFIRM=false` too: see [Confirming emails](#confirming-emails). This also installs the trigger that copies a Google user into the book API's database (`ENABLE_AUTH_SYNC_WEBHOOK`, on by default with Google sign-in or confirmation mails). If you change `WEB_PORT`, `STACK_PUBLIC_URL` follows it |
| Google Books | `GOOGLE_BOOKS_API_KEY` | A free key from the Google Cloud console (Books API). Without one Google answers every request with HTTP 429, "Quota exceeded" |

The mobile app has the same Google button. Its build property `GOOGLE_SIGN_IN` (in `local.properties` or the environment)
is off by default, like the stack: set `GOOGLE_SIGN_IN=true` once the auth server it talks to has Google. The
mobile callback `opira://login-callback` is already on the auth server's redirect allow-list. That link carries a one-time
code, not the session (PKCE), so it is useless to another app that reads it.

### Confirming emails

A Google sign-in opens the account that already has the same email. If nobody had to confirm that email, anyone could make
the account first with an address that is not theirs, and share it with its owner later. So with Google sign-in on, new
accounts must confirm their email. `STACK_EMAIL_AUTOCONFIRM=false`, in the same env file as the others, mails a link to each
new account, which opens only once the link is followed. The login page can send it again.

`STACK_SMTP_HOST` alone decides where those mails go:

| `STACK_SMTP_HOST` | The mails | The sign-up and login pages |
| :--- | :--- | :--- |
| empty | stay in the stack: Mailpit, a local mail catcher, shows them at `http://localhost:8025` (`MAILPIT_PORT`), on this machine only | say where to find the mail |
| a mail server | go through it to the user's inbox | say that a link was sent |

Mailpit needs no account, and a test with somebody else's address never reaches them. It proves nothing about who owns an
address, since whoever opens it reads every link: if others use your stack, set a mail server.

A mail server needs an account that lets an app send. A Gmail account does, with an
[app password](https://support.google.com/accounts/answer/185833):

```
STACK_SMTP_HOST=smtp.gmail.com
STACK_SMTP_PORT=587
STACK_SMTP_USER=you@gmail.com
STACK_SMTP_PASSWORD=your-app-password
STACK_SMTP_SENDER=you@gmail.com
```

The auth server then sends at most 30 mails an hour, for everybody together: one visitor can use them up, and the next ones
wait. `STACK_EMAILS_PER_HOUR` changes the number; a high one lets strangers receive more mails they did not ask for. Mailpit
sends nothing out, so it has a high number (10,000).

The auth server's log says at each start where the mails go (`docker compose logs supabase-auth`).

What happens in each case:

| Google sign-in | `STACK_EMAIL_AUTOCONFIRM=false` | Mail server | Result |
| :--- | :--- | :--- | :--- |
| off | missing | either | The default: a sign-up is confirmed at once, and no mail is sent |
| on | missing | either | The auth server refuses to start, and the services that wait for it do not start either. No data is touched |
| on or off | set | Mailpit, or a server that works | New accounts open once their email is confirmed |
| on or off | set | a server that does not work | The stack starts, but the mails cannot be sent: new accounts stay closed. It never switches to Mailpit by itself, since people would wait for a mail that never comes |

In both failing cases the auth server's log says what is wrong. The warning about a mail server that does not answer can take
20 seconds to appear; a refused user or password shows only when a mail is sent, as an error 535:

```bash
docker compose logs supabase-auth
```

Correct the setting and run `docker compose up -d` again. An account made in the meantime is not lost: log in with it, then
choose "Send the link again".

Turning Google sign-in on also affects the accounts made before. Those that never confirmed their email are signed out and
must confirm it at their next login; the admin, the scraper and accounts already linked to Google are left alone.

In the admins' user search, "Verified" says "Yes" once the owner of an account followed the mailed link, or signed in with
Google. An account opened without a mail stays at "No": nobody proved its address. When an admin changes someone's email, the
account keeps the mark it had.

### Too many attempts

The web container (`nginx.conf`) limits the requests that try a password or a code, create an account, send a mail, or tell
whether an email is registered: about 20 at once from one address, then 20 a minute. Above that it answers 429, and the page
says to wait a minute. Staying signed in, logging out and everything else are not limited.

The book API has the same limit for its own part, sign-ups and account checks, because the mobile app calls
it directly on port 8083. The web container tells it each visitor's address, and it believes that container only
(`APP_TRUSTED_PROXY`).

`ACCOUNT_RATE_LIMIT_PER_MINUTE` in the env file changes the number 20, in both places.

- With Docker Desktop, every visitor can reach the stack from the same address, so they may share one allowance.
- Each running instance of the book API counts on its own.

### What the logs leave out

The web container's access log has no query strings: the progress WebSocket and the links of a confirmation mail or a Google
sign-in carry tokens there. For `/auth/v1/` and `/scraper/` it writes no error lines either, because they repeat the
address: a service that is down shows as a 502 in the access log.

## Version

The `version` in `package.json` (and `package-lock.json`) is Opira's version, the same for every module. Do not edit it
by hand: the Release PR that release-please opens on `develop` changes it with the rest of the project (see "Versions
and releases" in the [main README](../README.md)).

## Development server

With the Docker stack running (`docker compose up`, which serves the app on `http://localhost:4200`), start the dev server
next to it:

```bash
npm run start:stack
```

It listens on `http://localhost:4201/` and proxies `/config.json`, `/api`, `/scraper`, `/auth/v1` and `/storage/v1` to the
stack (`proxy.conf.json`), so login, collections and live progress work while you edit the app, which reloads on every
change. Plain `ng serve` has no backend behind it: it uses the same-origin defaults and has no anon key.

## Code scaffolding

Angular CLI includes powerful code scaffolding tools. To generate a new component, run:

```bash
ng generate component component-name
```

For a complete list of available schematics (such as `components`, `directives`, or `pipes`), run:

```bash
ng generate --help
```

## Building

To build the project run:

```bash
ng build
```

This will compile your project and store the build artifacts in the `dist/` directory. By default, the production build optimizes your application for performance and speed.

## Running unit tests

To execute unit tests with the [Karma](https://karma-runner.github.io) test runner, use the following command:

```bash
ng test
```

## Running end-to-end tests

For end-to-end (e2e) testing, run:

```bash
ng e2e
```

Angular CLI does not come with an end-to-end testing framework by default. You can choose one that suits your needs.

## Additional Resources

For more information on using the Angular CLI, including detailed command references, visit the [Angular CLI Overview and Command Reference](https://angular.dev/tools/cli) page.
