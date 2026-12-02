package org.opira.book.domain.model.book.scraped

sealed class ScrapingException(override val message: String, override val cause: Throwable? = null) : Exception(message, cause) {
    /** The source refused or deferred the request (for example HTTP 403); the work is retried later. */
    class AccessRefusedException(message: String, cause: Throwable? = null) : ScrapingException(message, cause)
    class RateLimitException(message: String, cause: Throwable? = null) : ScrapingException(message, cause)
    class SourceUnavailableException(message: String, cause: Throwable? = null) : ScrapingException(message, cause)
    class UnknownScrapingException(message: String, cause: Throwable? = null) : ScrapingException(message, cause)
}

fun Throwable.toPauseMessage(defaultPrefix: String): String = when (this) {
    is ScrapingException.AccessRefusedException -> "Access refused. $message"
    is ScrapingException.RateLimitException -> "Rate Limit Exceeded. $message"
    is ScrapingException.SourceUnavailableException -> "Source Unavailable. $message"
    is ScrapingException.UnknownScrapingException -> "Unknown Scraping Error. $message"
    else -> "$defaultPrefix: ${message ?: this::class.simpleName}"
}
