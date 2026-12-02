package org.opira.loadtest.book.erroneousBookSearch.feed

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

object ErroneousBookFeeders {
    private val erroneousQueries = listOf(
        mapOf("searchTerm" to "", "page" to FIRST_PAGE, "pageSize" to DEFAULT_PAGE_SIZE, "source" to SOURCE_ALL),
        mapOf("searchTerm" to "", "page" to SECOND_PAGE, "pageSize" to DEFAULT_PAGE_SIZE, "source" to SOURCE_ALL),
        mapOf("searchTerm" to "Error", "page" to FIRST_PAGE, "pageSize" to MEDIUM_PAGE_SIZE, "source" to SOURCE_SCRAP),
        mapOf("searchTerm" to "Missing", "page" to FIRST_PAGE, "pageSize" to DEFAULT_PAGE_SIZE, "source" to SOURCE_API),
        mapOf("searchTerm" to "Invalid", "page" to FIRST_PAGE, "pageSize" to LARGE_PAGE_SIZE, "source" to SOURCE_ALL),
        mapOf("searchTerm" to "Kotlin", "page" to FIRST_PAGE, "pageSize" to DEFAULT_PAGE_SIZE, "source" to SOURCE_ALL),
        mapOf("searchTerm" to "", "page" to FIRST_PAGE, "pageSize" to LARGE_PAGE_SIZE, "source" to SOURCE_SCRAP),
        mapOf("searchTerm" to "", "page" to FIRST_PAGE, "pageSize" to MEDIUM_PAGE_SIZE, "source" to SOURCE_API)
    )

    val erroneousBookFeeder: FeederBuilder<Any> = listFeeder(erroneousQueries).random()
}
