package org.opira.scrapapi.scraper.infrastructure.config

/** An address where nothing answers, for the servers a test does not need. */
private const val NOBODY = "http://127.0.0.1:9"

/** The configuration of a collection service on the database at [postgresUrl], whose book APIs are under [bookApisUrl]. */
internal fun scraperTestConfig(postgresUrl: String, bookApisUrl: String = NOBODY) = AppConfig(
    appBaseUrl = "",
    supabaseUrl = NOBODY,
    supabaseKey = "key",
    scraperMail = "scraper@example.com",
    scraperPassword = "password",
    postgresUrl = postgresUrl,
    postgresUser = "postgres",
    postgresPassword = "postgres",
    webApiHost = "127.0.0.1",
    webApiPort = "9",
    googleBookApiUrl = "$bookApisUrl/google",
    googleBookApiKey = "",
    gutendexApiUrl = "$bookApisUrl/gutendex",
    crossrefApiUrl = "$bookApisUrl/crossref",
    booksToScrapeUrl = "",
)
