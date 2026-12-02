package org.opira.scrapapi.scraper.adapters.outbound.shared.db

import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction

suspend fun <T> Database.dbQuery(block: suspend () -> T): T =
    suspendTransaction(this) { block() }
