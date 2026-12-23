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
| `GOOGLE_SIGNIN_ENABLED`, `GOOGLE_BOOKS_ENABLED` | feature flags: hide the Google button (login and sign-up) and the Google Books source. **On unless set**; a variable that is set, even empty, is written as `true` only if it says exactly `true`. The compose file sets them from the credentials you give it (below) |

The values are public (the browser reads them): never put a secret there. To change the configuration, change the
container's environment and restart it; there is no rebuild.

## Supabase Authentication

Login and sign-up use `@supabase/supabase-js` against the stack's self-hosted auth server (GoTrue), reached through the
web app's nginx at `<origin>/auth/v1`. E-mail and password work out of the box (no e-mail is sent: sign-ups are confirmed
at once, unless `STACK_EMAIL_AUTOCONFIRM=false`; the sign-up page then says to open the link in the mail, and the login page
can send it again). OAuth providers (Google, GitHub...) are off by default; enabling one needs a provider client id and a
redirect URL `<origin>/home` allowed on the auth server.

To run the web app against a hosted Supabase project instead, serve a `config.json` with that project's `supabaseUrl`
and `supabaseAnonKey`.

### Optional: Google sign-in and Google Books (they need your own credentials)

A fresh `docker compose up` has neither, so the login and sign-up pages show no Google button and the collection page
offers no Google Books source (a button that can only fail is worse than none). To enable them, put the values in `.env`:

| To enable | Set | Notes |
| :--- | :--- | :--- |
| Google sign-in | `STACK_GOOGLE_SIGNIN=true`, `STACK_GOOGLE_CLIENT_ID`, `STACK_GOOGLE_CLIENT_SECRET` | In your Google Cloud OAuth client, authorize the redirect `<STACK_PUBLIC_URL>/auth/v1/callback` (default `http://localhost:4200/auth/v1/callback`; `http://localhost` is allowed). The switch must be explicit: the auth server fails to start on an empty boolean. Set `STACK_EMAIL_AUTOCONFIRM=false` and `COMPOSE_PROFILES=mail` too: with Google on, the auth server only starts if new accounts confirm their email. This also installs the trigger that copies a Google user into the book API's database (`ENABLE_AUTH_SYNC_WEBHOOK`, on by default with Google sign-in). If you change `WEB_PORT`, `STACK_PUBLIC_URL` follows it |
| Google Books | `GOOGLE_BOOKS_API_KEY` | A free key from the Google Cloud console (Books API). Without one Google answers every request with HTTP 429, "Quota exceeded" |

The mobile app has the same Google button. Its build property `GOOGLE_SIGN_IN` (in `local.properties` or the environment)
is off by default, like the stack: set `GOOGLE_SIGN_IN=true` once the auth server it talks to has Google. The
mobile callback `opira://login-callback` is already on the auth server's redirect allow-list.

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
