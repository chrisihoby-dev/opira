package org.opira.common.extensions

import io.ktor.client.HttpClientConfig
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders

/** Names Opira as the client instead of posing as a browser, so a site owner can see who is fetching its pages. */
const val CRAWLER_USER_AGENT = "Opira/1.0 (open-source book catalog showcase)"

/**
 * Configures the headers of an HTTP client that fetches pages for a collection: an honest User-Agent naming Opira,
 * the expected content type and the language.
 *
 * @param acceptContentType the value for the Accept header (e.g., "application/json" or "text/html")
 */
fun HttpClientConfig<*>.installCrawlerHeaders(acceptContentType: String) {
    defaultRequest {
        header(HttpHeaders.UserAgent, CRAWLER_USER_AGENT)
        header(HttpHeaders.Accept, acceptContentType)
        header(HttpHeaders.AcceptLanguage, "en-US,en;q=0.9")
    }
}
