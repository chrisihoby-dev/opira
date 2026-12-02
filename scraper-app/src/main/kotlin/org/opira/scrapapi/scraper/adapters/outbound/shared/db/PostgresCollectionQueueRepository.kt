package org.opira.scrapapi.scraper.adapters.outbound.shared.db

import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.vendors.ForUpdateOption
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.batchUpsert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import org.opira.book.application.ports.outbound.collection.session.CollectionQueueRepository
import org.opira.book.domain.model.book.scraped.CollectionQueueItem
import org.opira.book.domain.model.book.scraped.QueuedItemStatus

private const val VARCHAR_ID_LENGTH = 150
private const val VARCHAR_SESSION_ID_LENGTH = 50
private const val VARCHAR_EAN_LENGTH = 50
private const val VARCHAR_STATUS_LENGTH = 50
private const val VARCHAR_ITEM_TYPE_LENGTH = 50

object CollectionQueueItemsTable : Table("collection_queue_items") {
    val id = varchar("id", VARCHAR_ID_LENGTH)
    val sessionId = varchar("session_id", VARCHAR_SESSION_ID_LENGTH)
    val itemType = varchar("item_type", VARCHAR_ITEM_TYPE_LENGTH)
    val url = text("url").nullable()
    val ean = varchar("ean", VARCHAR_EAN_LENGTH).nullable()
    val page = integer("page").nullable()
    val status = varchar("status", VARCHAR_STATUS_LENGTH)
    val errorMessage = text("error_message").nullable()

    override val primaryKey = PrimaryKey(id)
}

class PostgresCollectionQueueRepository(private val database: Database) : CollectionQueueRepository {

    override suspend fun insertQueuedItems(items: List<CollectionQueueItem>) {
        database.dbQuery {
            CollectionQueueItemsTable.batchUpsert(
                data = items,
                keys = arrayOf(CollectionQueueItemsTable.id)
            ) { item ->
                this[CollectionQueueItemsTable.id] = item.id
                this[CollectionQueueItemsTable.sessionId] = item.sessionId
                this[CollectionQueueItemsTable.status] = item.status.name
                this[CollectionQueueItemsTable.errorMessage] = item.errorMessage

                when (item) {
                    is CollectionQueueItem.ScrapeUrl -> {
                        this[CollectionQueueItemsTable.itemType] = "SCRAPE_URL"
                        this[CollectionQueueItemsTable.url] = item.url
                        this[CollectionQueueItemsTable.ean] = item.ean
                        this[CollectionQueueItemsTable.page] = null
                    }
                    is CollectionQueueItem.ApiPage -> {
                        this[CollectionQueueItemsTable.itemType] = "API_PAGE"
                        this[CollectionQueueItemsTable.url] = null
                        this[CollectionQueueItemsTable.ean] = null
                        this[CollectionQueueItemsTable.page] = item.page
                    }
                }
            }
        }
    }

    override suspend fun getQueuedItems(sessionId: String): List<CollectionQueueItem> = database.dbQuery {
        CollectionQueueItemsTable.selectAll().where { CollectionQueueItemsTable.sessionId eq sessionId }
            .map { rowToQueueItem(it) }
    }

    override suspend fun getNextPendingItems(sessionId: String, limit: Int): List<CollectionQueueItem> = database.dbQuery {
        CollectionQueueItemsTable.selectAll()
            .where { (CollectionQueueItemsTable.sessionId eq sessionId) and (CollectionQueueItemsTable.status eq QueuedItemStatus.PENDING.name) }
            .limit(limit)
            .map { rowToQueueItem(it) }
    }

    override suspend fun claimPendingItems(sessionId: String, limit: Int): List<CollectionQueueItem> = database.dbQuery {
        val pending = CollectionQueueItemsTable.selectAll()
            .where { (CollectionQueueItemsTable.sessionId eq sessionId) and (CollectionQueueItemsTable.status eq QueuedItemStatus.PENDING.name) }
            .limit(limit)
            .forUpdate(ForUpdateOption.PostgreSQL.ForUpdate(mode = ForUpdateOption.PostgreSQL.MODE.SKIP_LOCKED))
            .map { rowToQueueItem(it) }

        if (pending.isNotEmpty()) {
            val pendingIds = pending.map { it.id }
            CollectionQueueItemsTable.update({ CollectionQueueItemsTable.id inList pendingIds }) {
                it[CollectionQueueItemsTable.status] = QueuedItemStatus.PROCESSING.name
            }
        }
        pending.map { item ->
            when (item) {
                is CollectionQueueItem.ScrapeUrl -> item.copy(status = QueuedItemStatus.PROCESSING)
                is CollectionQueueItem.ApiPage -> item.copy(status = QueuedItemStatus.PROCESSING)
            }
        }
    }

    override suspend fun revertProcessingItems(sessionId: String): Int = database.dbQuery {
        CollectionQueueItemsTable.update({
            (CollectionQueueItemsTable.sessionId eq sessionId) and
                (CollectionQueueItemsTable.status eq QueuedItemStatus.PROCESSING.name)
        }) {
            it[CollectionQueueItemsTable.status] = QueuedItemStatus.PENDING.name
        }
    }

    override suspend fun updateItemStatus(itemId: String, status: QueuedItemStatus, errorMessage: String?) {
        database.dbQuery {
            CollectionQueueItemsTable.update({ CollectionQueueItemsTable.id eq itemId }) {
                it[CollectionQueueItemsTable.status] = status.name
                it[CollectionQueueItemsTable.errorMessage] = errorMessage
            }
        }
    }

    private fun rowToQueueItem(row: ResultRow): CollectionQueueItem {
        val type = row[CollectionQueueItemsTable.itemType]
        val status = QueuedItemStatus.valueOf(row[CollectionQueueItemsTable.status])

        return when (type) {
            "SCRAPE_URL" -> CollectionQueueItem.ScrapeUrl(
                id = row[CollectionQueueItemsTable.id],
                sessionId = row[CollectionQueueItemsTable.sessionId],
                url = row[CollectionQueueItemsTable.url] ?: "",
                ean = row[CollectionQueueItemsTable.ean],
                status = status,
                errorMessage = row[CollectionQueueItemsTable.errorMessage]
            )
            "API_PAGE" -> CollectionQueueItem.ApiPage(
                id = row[CollectionQueueItemsTable.id],
                sessionId = row[CollectionQueueItemsTable.sessionId],
                page = row[CollectionQueueItemsTable.page] ?: 0,
                status = status,
                errorMessage = row[CollectionQueueItemsTable.errorMessage]
            )
            else -> error("Unknown item_type $type")
        }
    }
}
