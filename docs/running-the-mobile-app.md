# Running the Android app against the Docker stack

The stack (`docker compose up`) serves the web app, and the Android app can use the same backend. This page was checked
on an Android 17 emulator (API 37.2, Google APIs image) against a freshly started stack: the demo administrator signed
in and the app listed the 36 seeded books.

## What the app talks to

| What | Address from the emulator | Why |
| :--- | :--- | :--- |
| Login (the auth server) | `http://10.0.2.2:4200` | The web door proxies `/auth/v1/...` to the auth server. |
| The book API (search, profile, notifications) | `http://10.0.2.2:8083` | The app calls it directly, not through the web door. |

`10.0.2.2` is how an Android emulator reaches the loopback of the computer it runs on, which is where the stack
publishes these ports (`127.0.0.1:4200` and `127.0.0.1:8083`, see `STACK_BIND` in `.env.example`).

## 1. Point the build at the stack

Gradle reads these keys from `local.properties` (git-ignored, at the repository root) or, when a key is missing there,
from the environment. A value in `local.properties` wins, so replace any hosted-project values you have there:

```properties
SUPABASE_URL=http://10.0.2.2:4200
SUPABASE_KEY=<the stack's anon key>
API_HOST=10.0.2.2
API_PORT=8083
```

- **The anon key** is public by design. The running stack serves it: `curl http://localhost:4200/config.json`
  (field `supabaseAnonKey`). If you replaced the demo secrets (`.env`), it is the `STACK_ANON_KEY` you generated.
- **Google sign-in is off** unless you add `GOOGLE_SIGN_IN=true`: the stack has no Google provider until you set one up
  (`STACK_GOOGLE_SIGNIN` in `.env.example`), and the button would only fail. Add the line once you have; the login and
  sign-up screens then both offer Google.
- **Confirmation mails** need no setting here: the app asks the stack where they are (`mailCatcherUrl` in the same
  `config.json`). When Mailpit keeps them, the sign-up and login screens say to open it on the computer that runs the stack.
- **Plain HTTP works in the debug build only**, because the stack is plain HTTP (`network_security_config.xml` in
  `androidApp/src/debug`). A release build refuses it: it needs an `https://` address in `SUPABASE_URL`, and
  `API_HTTPS=true` for a book API behind HTTPS (`API_PORT` is then usually 443).

Then build and install: `./gradlew :androidApp:assembleDebug`, then `adb install -r -t androidApp/build/outputs/apk/debug/androidApp-debug.apk`
(or run the `androidApp` configuration from Android Studio).

## 2. Android 17 and later: grant the local-network permission

On an Android 17 (API 37) emulator the app **cannot reach `10.0.2.2` until it is granted the local-network permission**.
Until then the connection simply hangs, and once the request gives up the login screen shows *"Cannot reach the
server. Check your connection and try again."* (builds before 2026-12-03 showed *"Login credentials are invalid"*
instead, for any failure). The tell-tale sign: nothing at all arrives in the stack's logs
(`docker compose logs supabase-auth`).

Grant it once per install:

```bash
adb shell pm grant org.opira.book android.permission.ACCESS_LOCAL_NETWORK
```

(or in the emulator: Settings, Apps, Opira, Permissions). Checked on API 37.2 with the app at `targetSdk` 35; the
same step may be needed on a real Android 17 phone and is not needed on older Android versions, which was not tested.

## 3. Sign in

The demo administrator, created at the first start of the stack: `admin@opira.org` / `Admin123456!`
(`ADMIN_BOOTSTRAP_*` in `.env.example`).

What you should see: the home screen, then **Search** showing 36 books. Covers are grey placeholders while
gutenberg.org, where the seed's cover addresses point, is unavailable.

## A physical phone

Not tested. The stack only listens on the computer's own loopback, so two changes are needed together:

1. Set `STACK_BIND=0.0.0.0` **and replace the demo secrets first** (they are public; see `.env.example`, section 1).
2. Use the computer's address on your network instead of `10.0.2.2` in `SUPABASE_URL` and `API_HOST`, and allow the
   ports 4200 and 8083 through the computer's firewall.

## If login fails

| Symptom | Likely cause |
| :--- | :--- |
| "Cannot reach the server", nothing in the auth server's log | The app cannot reach the stack: the local-network permission (above), or wrong `SUPABASE_URL` in the build, or the stack is not running. |
| "Login credentials are invalid", and a failed `/token` request (not 200) in the auth server's log | The password is wrong, or the build holds another project's anon key. |
| The emulator cannot resolve names while a VPN runs on the computer | Start the emulator with `-dns-server <a public DNS server>`. This concerns names only: `10.0.2.2` is an address, so it is not what blocks it. |
