package org.opira.scrapapi.scraper.adapters.outbound.shared.db

import org.jetbrains.exposed.v1.core.Function
import org.jetbrains.exposed.v1.core.LongColumnType
import org.jetbrains.exposed.v1.core.QueryBuilder
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction

suspend fun <T> Database.dbQuery(block: suspend () -> T): T =
    suspendTransaction(this) { block() }

/**
 * The time of PostgreSQL's own clock, in milliseconds since the epoch, for whatever several instances compare: each has a
 * clock of its own, and one that runs ahead would read the live lease of another as expired.
 */
internal object DatabaseNow : Function<Long>(LongColumnType()) {
    override fun toQueryBuilder(queryBuilder: QueryBuilder) {
        queryBuilder.append("(EXTRACT(EPOCH FROM clock_timestamp()) * 1000)::BIGINT")
    }
}
