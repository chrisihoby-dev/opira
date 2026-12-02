package org.opira.book.application.ports.outbound.collection.api

import org.opira.book.domain.model.book.scraped.DataSource

/**
 * Query descriptor specifying parameters for an API page fetch invocation.
 *
 * [dataSource] names the source the page is asked from. Several sources can share one query shape (a plain search text,
 * for example), so the adapter side routes a query by its source, never by its shape.
 */
sealed interface ApiFetchQuery {
    val dataSource: DataSource
    val pageIndex: Int

    data class LabelValueIndexedQuery(
        override val dataSource: DataSource,
        val searchLabel: String,
        val searchValue: String,
        override val pageIndex: Int
    ) : ApiFetchQuery

    data class SimpleIndexedQuery(
        override val dataSource: DataSource,
        val query: String,
        override val pageIndex: Int
    ) : ApiFetchQuery
}
