package org.opira.loadtest.book.bookSearch.feed

import io.gatling.javaapi.core.CoreDsl.listFeeder
import io.gatling.javaapi.core.FeederBuilder

private const val FIRST_PAGE = 0
private const val SECOND_PAGE = 1
private const val DEFAULT_PAGE_SIZE = 10
private const val LARGE_PAGE_SIZE = 20
private const val MEDIUM_PAGE_SIZE = 15
private const val SOURCE_ALL = "ALL"
private const val SOURCE_SCRAP = "SCRAP"
private const val SOURCE_API = "API"

object BookSearchFeeders {
    private val searchQueries = listOf(
        mapOf("searchTerm" to "Kotlin", "page" to FIRST_PAGE, "pageSize" to DEFAULT_PAGE_SIZE, "source" to SOURCE_ALL),
        mapOf("searchTerm" to "Android", "page" to FIRST_PAGE, "pageSize" to DEFAULT_PAGE_SIZE, "source" to SOURCE_ALL),
        mapOf("searchTerm" to "Refactoring", "page" to FIRST_PAGE, "pageSize" to LARGE_PAGE_SIZE, "source" to SOURCE_SCRAP),
        mapOf("searchTerm" to "Architecture", "page" to SECOND_PAGE, "pageSize" to DEFAULT_PAGE_SIZE, "source" to SOURCE_API),
        mapOf("searchTerm" to "Design", "page" to FIRST_PAGE, "pageSize" to DEFAULT_PAGE_SIZE, "source" to SOURCE_ALL),
        mapOf("searchTerm" to "Programming", "page" to FIRST_PAGE, "pageSize" to MEDIUM_PAGE_SIZE, "source" to SOURCE_ALL),
        mapOf("searchTerm" to "Clean", "page" to FIRST_PAGE, "pageSize" to DEFAULT_PAGE_SIZE, "source" to SOURCE_API),
        mapOf("searchTerm" to "", "page" to FIRST_PAGE, "pageSize" to DEFAULT_PAGE_SIZE, "source" to SOURCE_ALL),
        mapOf("searchTerm" to "", "page" to SECOND_PAGE, "pageSize" to DEFAULT_PAGE_SIZE, "source" to SOURCE_SCRAP),
        mapOf("searchTerm" to "Software", "page" to FIRST_PAGE, "pageSize" to DEFAULT_PAGE_SIZE, "source" to SOURCE_ALL)
    )

    val bookSearchFeeder: FeederBuilder<Any> = listFeeder(searchQueries).random()
}
