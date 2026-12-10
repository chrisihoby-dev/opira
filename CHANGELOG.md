# Changelog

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
