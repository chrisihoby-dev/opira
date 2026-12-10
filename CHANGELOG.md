# Changelog

## [2.1.2](https://github.com/chrisihoby-dev/opira/compare/v2.1.1...v2.1.2) (2026-12-10)


### Bug Fixes

* the build prints no warning of ours; the routing test waits for a session by time ([67cd3a6](https://github.com/chrisihoby-dev/opira/commit/67cd3a686780a542bc199fd502fbeb2cefde31d4))

## [2.1.1](https://github.com/chrisihoby-dev/opira/compare/v2.1.0...v2.1.1) (2026-12-10)


### Documentation

* the site deploys from main only when site/ changes ([2f66e8e](https://github.com/chrisihoby-dev/opira/commit/2f66e8ec845cd171479587188f07cf42295c7d20))
* the site deploys from main only when site/ changes ([d8d1780](https://github.com/chrisihoby-dev/opira/commit/d8d1780ef3b70fd9161a3077217ed08bbe6df228))

## [2.1.0](https://github.com/chrisihoby-dev/opira/compare/v2.0.0...v2.1.0) (2026-12-10)


### Features

* **book-api,shared,composeApp,webApp:** a copied cover falls back to its source's link; admins see which sources are copied ([7110b0f](https://github.com/chrisihoby-dev/opira/commit/7110b0ff6f7705053d7b13a2b75f6b16f810b3d2))
* **book-api,webApp:** an admin uploads a cover to the stack's own storage ([c71de05](https://github.com/chrisihoby-dev/opira/commit/c71de053b8bc4c5da5f5082283df5e504c03208b))
* **book-api:** collected covers are copied from the sources the operator switches on ([52f1c9a](https://github.com/chrisihoby-dev/opira/commit/52f1c9a956892a931be95fdfec7a3bd68f412812))
* **book-core,book-api:** a book can be saved with a cover from the stack's storage ([4d417f8](https://github.com/chrisihoby-dev/opira/commit/4d417f8a71abbc97810dcf9b3ff7c2e4018b39d3))
* **book-core,book-api:** a copied cover keeps its original link and is not downloaded again ([f15be15](https://github.com/chrisihoby-dev/opira/commit/f15be15138786cb099194741141d7ec970f7b31e))
* **book-core,book-api:** an uploaded cover is checked and stored in Supabase Storage ([e693751](https://github.com/chrisihoby-dev/opira/commit/e693751a04a10cfb932746e68bfb0e5f66be4da5))
* **book-core,book-api:** collected covers can be copied, per source, into the stack's storage ([27d6f5e](https://github.com/chrisihoby-dev/opira/commit/27d6f5e99599c51d28dbe67db44c226de1a1ddb4))
* **book-core,book-api:** covers of books already in the catalogue can be copied, one source at a time ([05546bb](https://github.com/chrisihoby-dev/opira/commit/05546bb7110f65bcaea5c01b936a109c333aa875))
* **book-core,scraper,webApp:** collect books from Crossref, the open metadata of DOIs ([6e40c2d](https://github.com/chrisihoby-dev/opira/commit/6e40c2d7620179cb7a558cbebc5375834e2880c7))
* **composeApp,webApp:** a cover stored on the stack's storage shows on the web and mobile ([8a1a8d2](https://github.com/chrisihoby-dev/opira/commit/8a1a8d211347353d95162daec38afcf19569e531))


### Bug Fixes

* **book-api,common-jvm:** the book API calls itself Opira, not Asphalte ([a6add88](https://github.com/chrisihoby-dev/opira/commit/a6add88162054930d90fa02af34440fd681e3790))
* **book-api:** the cover backfill's undo says it is an undo; .env.example explains .env.docker ([3474304](https://github.com/chrisihoby-dev/opira/commit/3474304111a8404019c0f164b0d1b55fe7bf2017))
* **book-core,scraper,webApp:** an admin's pause never overwrites a finished session ([14a2d5a](https://github.com/chrisihoby-dev/opira/commit/14a2d5a7415622be414dac9227cac0c3d5d91898))
* **book-core,scraper:** every automatic pause is one atomic step with its reason ([85ac248](https://github.com/chrisihoby-dev/opira/commit/85ac24855eef1bf3622864257715d49273516efd))
* **book-core:** the collection engines never lose or revive a session status ([0adf0cb](https://github.com/chrisihoby-dev/opira/commit/0adf0cb35eaec329aba6b514992c19f033566d6c))
* **scraper,book-api:** Google Books covers are stored as https links ([ce0ffce](https://github.com/chrisihoby-dev/opira/commit/ce0ffce180d5e5abe33a78276ce3e0ca00adab1f))
* **scraper,webApp:** keep every collection source within pace limits ([8043566](https://github.com/chrisihoby-dev/opira/commit/8043566ac494e90ec04e11213172073d1d3bf64d))
* **shared,webApp:** a failed mobile login logs its cause; the bundled API description is current ([70c0608](https://github.com/chrisihoby-dev/opira/commit/70c0608e9d6b72eb673b9a0c67841c88e5721cc4))


### Build

* **book-api:** Koog 1.4.0 on stable artifacts; model call failures keep their real status ([68ada71](https://github.com/chrisihoby-dev/opira/commit/68ada7165f6f8eae6009ea62c96a701c48120d01))
* Detekt 2.0.0-alpha.7, with its type-resolved tasks in ./gradlew detekt ([3d69dec](https://github.com/chrisihoby-dev/opira/commit/3d69decee9fe839ed03f7f61941ac1b02a1bedfa))
* Detekt runs the 41 type-resolved rules that phase 1 kept off ([ec1354d](https://github.com/chrisihoby-dev/opira/commit/ec1354d36f446228e74770f5eb3f1e25240e4ad1))
* move to Kotlin 2.5.0, Compose Multiplatform 1.13.0 and current libraries ([5b968d6](https://github.com/chrisihoby-dev/opira/commit/5b968d62fe9b83b3bff068818e03fde72cfada35))
* the Gradle daemon runs on the JetBrains Runtime 21 ([663c095](https://github.com/chrisihoby-dev/opira/commit/663c0955d873f0e09cbd97cbc4b2d72006e8802a))
* the Gradle daemon runs on the JetBrains Runtime 25 ([6abf869](https://github.com/chrisihoby-dev/opira/commit/6abf869f431bd40a621516931a0c905f5ea82157))
* the JVM code targets and runs on Java 25; Android code stays on 21 ([b50ce2c](https://github.com/chrisihoby-dev/opira/commit/b50ce2c2de2dc58a45f3bc2d41dbe1317b23fb98))


### Continuous Integration

* current GitHub Actions, the web build on Node.js 26 and Gradle 9.9.3 ([13bcdb6](https://github.com/chrisihoby-dev/opira/commit/13bcdb6b79c2635d8a827956a5dda901ef0ecbbb))
* run CI on develop; release-please keeps a Release PR, tags releases and writes CHANGELOG.md ([281c129](https://github.com/chrisihoby-dev/opira/commit/281c129da5f4efabc7f58c7ea6df146880e8c3d4))


### Documentation

* **site:** link the demonstration commit, Crossref, from the evidence and the exercises ([25db28a](https://github.com/chrisihoby-dev/opira/commit/25db28aac4c65e5a77e81a2027e2ed7268b38970))

## 2.0.0 (2026-12-02)

First public version: the export of the private 1.x line into this repository. Its history stays private; this entry
says what changed from the last private version.

### ⚠ BREAKING CHANGES

* The Bookshop scraper, its anti-bot code and its domain rules are removed: only open sources remain.
* Project Gutenberg is collected through the Gutendex API, which replaces the Gutenberg HTML scraper and Open Library.

### Features

* books.toscrape.com, a site made for scraping practice, is the scrape source.
* One command runs everything: `docker compose up` builds the backend images inside Docker, starts a self-hosted
  Supabase subset (auth and storage) and seeds a catalogue of public-domain books.
* The web app reads its configuration at run time; Google sign-in and Google Books show only when configured.
* The public showcase site (`site/`).

### Versions

* Before this version, each module had its own version (the last private ones were 1.1.1 to 1.29.0). From now on
  Opira has one version, for every module, the Android app and the web app.
