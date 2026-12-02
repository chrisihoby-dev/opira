package org.opira.book.domain.model.book.scraped

sealed class RouteInfos(open val url: String) {
    data class BookInfosRoute(val ean: String, override val url: String) : RouteInfos(url)
    data class UrlInfosRoute(override val url: String) : RouteInfos(url)
}
