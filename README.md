# Opira

Opira is a book catalogue platform, and a worked example of a functional variant of ports and adapters
in Kotlin. It collects books from public sources (Books to Scrape, Project Gutenberg through Gutendex,
Crossref, and Google Books with your own key), checks them, keeps the incomplete ones in a triage list
instead of dropping them, and serves them through search to a web app and an Android app.

**[The Opira site](https://chrisihoby-dev.github.io/opira/)** explains the architecture, what it bought and what it did not.
Le site existe aussi [en français](https://chrisihoby-dev.github.io/opira/fr/).

<p align="center">
  <picture>
    <source srcset="site/img/apps/web-home-dark.webp" media="(prefers-color-scheme: dark)">
    <img src="site/img/apps/web-home-light.webp" width="74%" alt="The home page of Opira's web app: a search field, a row of subjects and six book covers, from Pride and Prejudice to Dracula.">
  </picture>
  <picture>
    <source srcset="site/img/apps/android-home-dark.webp" media="(prefers-color-scheme: dark)">
    <img src="site/img/apps/android-home-light.webp" width="20%" alt="The home page of the Android app: the same search field and subjects, and the first two books.">
  </picture>
</p>
<p align="center"><em>The web app and the Android app, with the 36 books the stack starts with.</em></p>

## Run it

You need Docker.

    docker compose up

The first start builds the images (about 10 minutes on the author's machine). Then open http://localhost:4200
and sign in as the demo administrator: `admin@opira.org`, password `Admin123456!`. The catalogue
starts with 36 public-domain books.

**Before anyone else can reach it.** The stack answers on this machine only, and its secrets are
public demo values. Before you open it to other devices (`STACK_BIND=0.0.0.0`), replace the demo
secrets and the administrator's password, as section 1 of [`.env.example`](.env.example) explains.
**Do it before the first start:** the passwords are applied only when the stack creates its data, so a
password changed later is ignored, or locks the scraper out. If the stack has already run, start again
from nothing: `docker compose down -v` (this deletes its data), then `docker compose up`.

- Traces, metrics and logs in Grafana:
  `docker compose -f docker-compose.yml -f docker-compose.observability.yml up`, then http://localhost:3000.
- The Android app: [`docs/running-the-mobile-app.md`](docs/running-the-mobile-app.md).

### Optional integrations

Opira works without any of these. Each one needs your own credentials: put them in a `.env` file (git-ignored, never
commit it), then run `docker compose up` again.

| To get | Set | What it is | Without it |
|---|---|---|---|
| Sign in with Google | `STACK_GOOGLE_SIGNIN=true`, `STACK_GOOGLE_CLIENT_ID`, `STACK_GOOGLE_CLIENT_SECRET`, `STACK_EMAIL_AUTOCONFIRM=false` | The ID and secret of an OAuth client you create in the Google Cloud console. The ID tells Google which app is asking; the secret proves the request comes from your auth server | No Google button; email and password still work |
| Confirmation mails in real inboxes | `STACK_SMTP_HOST`, `STACK_SMTP_PORT`, `STACK_SMTP_USER`, `STACK_SMTP_PASSWORD`, `STACK_SMTP_SENDER` | An account at a mail service that lets an app send, such as Gmail with an app password | The stack keeps the mails and shows them at `http://localhost:8025` |
| Google Books as a source | `GOOGLE_BOOKS_API_KEY` | A free Books API key from the Google Cloud console | The source is hidden, and the book fixer skips it |
| The AI step of the book fixer | `OPENROUTER_API_KEY` | A key from OpenRouter, the service that runs the AI model | The fixer uses only the book catalogues |
| Push notifications on Android | `FIREBASE_SERVICE_ACCOUNT_JSON` | Your Firebase project's service account key, as JSON on one line | No push notifications |

For Google sign-in, also authorize the redirect address `http://localhost:4200/auth/v1/callback` in that OAuth client
([details](webApp/README.md)). New accounts must then confirm their email: `STACK_EMAIL_AUTOCONFIRM=false` turns that on
([how it works, and which mail server is used](webApp/README.md#confirming-emails)). The Android app has its own switch,
`GOOGLE_SIGN_IN=true` ([guide](docs/running-the-mobile-app.md)). Every other setting is explained in
[`.env.example`](.env.example).

## Architecture in brief

The business rules live in two domain modules that depend on no framework. Databases, web servers,
book sources and the auth server plug in through single-method ports; use cases with rules receive
those ports as Kotlin context parameters, and Arrow's `Raise` carries their typed errors. The
adapters behind those ports are usually ordinary classes, built by a dependency injection container:
Ktor's in the two services, Koin in the Android app. Konsist tests fail the build when a domain module
imports a framework. The site covers
[the idea](https://chrisihoby-dev.github.io/opira/idea.html), [the concepts](https://chrisihoby-dev.github.io/opira/concepts.html),
[the evidence](https://chrisihoby-dev.github.io/opira/evidence.html),
[whether it is worth its cost](https://chrisihoby-dev.github.io/opira/worth-it.html) and [exercises](https://chrisihoby-dev.github.io/opira/try-it.html).

| Module | What it holds |
|---|---|
| `book-core-domain`, `user-core-domain` | The rules (Kotlin Multiplatform, no framework) |
| `book-api-app` | The catalogue and user API (Ktor, MongoDB) |
| `scraper-app` | Collections from the book sources (Ktor, PostgreSQL) |
| `webApp` | The web app (Angular) |
| `composeApp`, `androidApp` | The Android app (Compose Multiplatform) |
| `shared`, `common-jvm` | Code shared by the clients, and by the backends |
| `architecture-check` | The Konsist rules |
| `load-tests` | Gatling scenarios (only book search was run for the showcase) |

## For developers

JDK 25 for the Kotlin modules (the Android code still targets Java 21), Node.js 26 for `webApp`. Gradle itself runs on
the JetBrains Runtime 25: it uses one it finds or downloads it. The quality gate:

    ./gradlew detekt check
    npm --prefix webApp run lint && npm --prefix webApp run test:ci && npm --prefix webApp run build

To run the backends on the host instead of in Docker, see section 4 of [`.env.example`](.env.example).

### Versions and releases

Opira has one version, kept in [`gradle.properties`](gradle.properties): every module, the Android app (`versionName`,
and a `versionCode` computed from it), the web app's `package.json` and both API descriptions use it. Its history is in
[`CHANGELOG.md`](CHANGELOG.md); each release has a tag (`v2.1.0`) and a GitHub Release.

Pull requests go to `develop`; `main` holds released states. There are no version labels: the type at the start of
each commit message decides the next version, so messages follow [Conventional Commits](https://www.conventionalcommits.org/):

| Commit message | Next version |
| :-- | :-- |
| `feat!: …`, `fix!: …` (the `!`), or a `BREAKING CHANGE: …` footer | major (`2.1.0` → `3.0.0`) |
| `feat: …`, `feat(scope): …` | minor (`2.1.0` → `2.2.0`) |
| `fix:`, `perf:`, `refactor:`, `build:`, `ci:`, `docs:` | patch (`2.1.0` → `2.1.1`) |
| `test:`, `style:`, `chore:` | no release |

How a release happens:

1. Merging a pull request into `develop` changes no version.
2. After each push to `develop`, [release-please](https://github.com/googleapis/release-please) updates one open
   Release PR: it reads every commit since the last release, proposes the next version (the biggest change wins: one
   `feat` among ten `fix` gives a minor version) and writes the changelog entry. This step is automatic. The Release
   PR is opened by a bot, so GitHub runs CI on it only once a maintainer approves the run on the PR.
3. **The version changes only when a maintainer merges the Release PR.** That merge updates `gradle.properties`,
   `webApp/package.json` and `CHANGELOG.md`, and creates the tag and the GitHub Release. Until then the files keep the
   last released version.
4. `main` is then brought to that state. The site deploys from `main` when files under `site/` change.

Pull requests are merged with a merge commit, so release-please reads every commit inside them (the merge commit
itself is ignored). A squash merge turns the pull request title into the commit message, which then needs the same
`type: …` form.

To release a different version than the commits imply, push a commit with `Release-As: 3.0.0` in its body (for
example `git commit --allow-empty -m "chore: release 3.0.0" -m "Release-As: 3.0.0"`), or set `"release-as": "3.0.0"` in [`release-please-config.json`](release-please-config.json)
and remove it after the release. Editing the version inside the Release PR does not last: release-please rewrites the
PR at the next push.

## Licence

[MIT](LICENSE), for the code. Not covered by it:

- The book data. The 36 bundled books are public-domain texts listed by Project Gutenberg and
  taken through Gutendex; their summaries were generated by Project Gutenberg, and the app marks
  them as such. Covers are loaded from gutenberg.org, not bundled. Books you collect keep their
  source's terms: Books to Scrape is a practice site for scrapers, Crossref says almost none of its
  metadata is under copyright and allows any use (Opira does not request abstracts, which may be),
  and Google Books runs with your own key under Google's API terms.
- The fonts, under the SIL Open Font License 1.1: Plus Jakarta Sans in the mobile app
  ([licence](composeApp/OFL-plus-jakarta-sans.txt)), and IBM Plex Mono
  ([licence](site/fonts/OFL-ibm-plex-mono.txt)) and VT323 ([licence](site/fonts/OFL-vt323.txt)) on the site.
