package org.opira.scrapapi.scraper.adapters.outbound.shared.db

import arrow.core.raise.catch
import java.util.UUID
import kotlin.math.ceil
import kotlin.time.Instant
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import org.jetbrains.exposed.v1.core.JoinType
import org.jetbrains.exposed.v1.core.Op
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.greaterEq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.isNull
import org.jetbrains.exposed.v1.core.less
import org.jetbrains.exposed.v1.core.lessEq
import org.jetbrains.exposed.v1.core.minus
import org.jetbrains.exposed.v1.core.notExists
import org.jetbrains.exposed.v1.core.or
import org.jetbrains.exposed.v1.core.plus
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import org.opira.book.application.ports.inbound.collection.CollectionTarget
import org.opira.book.application.ports.inbound.collection.DEFAULT_CONCURRENCY
import org.opira.book.application.ports.inbound.collection.DEFAULT_DELAY_MS
import org.opira.book.domain.model.book.scraped.CollectionSession
import org.opira.book.domain.model.book.scraped.CollectionSessionPagedResult
import org.opira.book.domain.model.book.scraped.CollectionSessionQuery
import org.opira.book.domain.model.book.scraped.CollectionType
import org.opira.book.domain.model.book.scraped.DataSource
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus

private const val TYPE_LENGTH = 50

private const val VARCHAR_ID_LENGTH = TYPE_LENGTH
private const val VARCHAR_SEARCH_TEXT_LENGTH = 255
private const val VARCHAR_STATUS_LENGTH = TYPE_LENGTH

private const val SEARCH_LABEL_LENGTH = 100
private const val DEFAULT_PENDING_GRACE_PERIOD_MS = 60_000L

object CollectionSessionsTable : Table("collection_sessions") {
    val id = varchar("id", VARCHAR_ID_LENGTH)
    val type = enumerationByName("type", TYPE_LENGTH, CollectionType::class)
    val dataSource = enumerationByName("data_source", TYPE_LENGTH, DataSource::class)
    val searchText = varchar("search_text", VARCHAR_SEARCH_TEXT_LENGTH).nullable()
    val searchLabel = varchar("search_label", SEARCH_LABEL_LENGTH).nullable()
    val searchValue = varchar("search_value", VARCHAR_SEARCH_TEXT_LENGTH).nullable()
    val status = enumerationByName("status", VARCHAR_STATUS_LENGTH, CollectionSessionStatus::class)
    val startedAt = long("started_at")
    val endedAt = long("ended_at").nullable()
    val totalHarvested = integer("total_harvested")
    val totalScraped = integer("total_scraped")
    val totalSuccess = integer("total_success").default(0)
    val totalFailure = integer("total_failure").default(0)
    val externalErrors = integer("external_errors").default(0)
    val isHarvestingComplete = bool("is_harvesting_complete").default(false)
    val concurrency = integer("concurrency").default(DEFAULT_CONCURRENCY)
    val delayMs = long("delay_ms").default(DEFAULT_DELAY_MS)
    val pauseReason = text("pause_reason").nullable()
    val harvestError = text("harvest_error").nullable()
    val build = text("build").nullable()
    val initiatedBy = varchar("initiated_by", VARCHAR_SEARCH_TEXT_LENGTH)

    override val primaryKey = PrimaryKey(id)
}

/**
 * The condition, on the updated session, that its lease is missing or has expired. A worker takes the lease before it
 * changes the status, and the transactions run in REPEATABLE READ: an update that still sees an older status is refused by
 * PostgreSQL and tried again, and then sees the lease.
 */
private fun noWorkerHoldsIt(): Op<Boolean> = notExists(
    ActiveSessionLeasesTable.selectAll().where {
        (ActiveSessionLeasesTable.sessionId eq CollectionSessionsTable.id) and
            (ActiveSessionLeasesTable.expiresAt greaterEq DatabaseNow)
    }
)

class PostgresCollectionSessionRepository(private val database: Database) : CollectionSessionRepository {

    override suspend fun createSession(target: CollectionTarget): CollectionSession {
        val id = UUID.randomUUID().toString()

        val startedAt = database.dbQuery {
            // Recovery compares it with the clock of the database, whichever instance created the session.
            val startedAtMs = Table.Dual.select(DatabaseNow).single()[DatabaseNow]
            CollectionSessionsTable.insert {
                it[CollectionSessionsTable.id] = id
                it[CollectionSessionsTable.status] = CollectionSessionStatus.PENDING
                it[CollectionSessionsTable.startedAt] = startedAtMs
                it[CollectionSessionsTable.endedAt] = null
                it[CollectionSessionsTable.totalHarvested] = 0
                it[CollectionSessionsTable.totalScraped] = 0
                it[CollectionSessionsTable.totalSuccess] = 0
                it[CollectionSessionsTable.totalFailure] = 0
                it[CollectionSessionsTable.externalErrors] = 0
                it[CollectionSessionsTable.isHarvestingComplete] = false
                it[CollectionSessionsTable.pauseReason] = null
                it[CollectionSessionsTable.harvestError] = null
                it[CollectionSessionsTable.initiatedBy] = target.initiatedBy

                when (target) {
                    is CollectionTarget.WebScrape.SearchSession -> {
                        it[CollectionSessionsTable.type] = CollectionType.SCRAPE
                        it[CollectionSessionsTable.dataSource] = target.dataSource
                        it[CollectionSessionsTable.searchText] = target.searchQuery
                        it[CollectionSessionsTable.searchLabel] = null
                        it[CollectionSessionsTable.searchValue] = null
                        it[CollectionSessionsTable.concurrency] = target.concurrency
                        it[CollectionSessionsTable.delayMs] = target.delayMs
                    }
                    is CollectionTarget.ApiCollection.LabelValueIndexedQuery -> {
                        it[CollectionSessionsTable.type] = CollectionType.API
                        it[CollectionSessionsTable.dataSource] = DataSource.GOOGLE_BOOKS
                        it[CollectionSessionsTable.searchText] = null
                        it[CollectionSessionsTable.searchLabel] = target.searchLabel
                        it[CollectionSessionsTable.searchValue] = target.searchValue
                        it[CollectionSessionsTable.concurrency] = target.concurrency
                        it[CollectionSessionsTable.delayMs] = target.delayMs
                    }
                    is CollectionTarget.ApiCollection.SimpleIndexedQuery -> {
                        it[CollectionSessionsTable.type] = CollectionType.API
                        it[CollectionSessionsTable.dataSource] = target.dataSource
                        it[CollectionSessionsTable.searchText] = target.query
                        it[CollectionSessionsTable.searchLabel] = null
                        it[CollectionSessionsTable.searchValue] = null
                        it[CollectionSessionsTable.concurrency] = target.concurrency
                        it[CollectionSessionsTable.delayMs] = target.delayMs
                    }
                }
            }
            Instant.fromEpochMilliseconds(startedAtMs)
        }

        return when (target) {
            is CollectionTarget.WebScrape.SearchSession -> CollectionSession.WebScrape.SearchSession(
                id = id,
                initiatedBy = target.initiatedBy,
                searchQuery = target.searchQuery,
                dataSource = target.dataSource,
                concurrency = target.concurrency,
                delayMs = target.delayMs,
                status = CollectionSessionStatus.PENDING,
                startedAt = startedAt,
                endedAt = null,
                totalHarvested = 0,
                totalScraped = 0,
                totalSuccess = 0,
                totalFailure = 0,
                externalErrors = 0,
                pauseReason = null,
                harvestError = null
            )
            is CollectionTarget.ApiCollection.LabelValueIndexedQuery -> CollectionSession.ApiCollection.LabelValueIndexedQuery(
                dataSource = DataSource.GOOGLE_BOOKS,
                id = id,
                initiatedBy = target.initiatedBy,
                searchLabel = target.searchLabel,
                searchValue = target.searchValue,
                concurrency = target.concurrency,
                delayMs = target.delayMs,
                status = CollectionSessionStatus.PENDING,
                startedAt = startedAt,
                endedAt = null,
                totalHarvested = 0,
                totalScraped = 0,
                totalSuccess = 0,
                totalFailure = 0,
                externalErrors = 0,
                pauseReason = null,
                harvestError = null
            )
            is CollectionTarget.ApiCollection.SimpleIndexedQuery -> CollectionSession.ApiCollection.SimpleIndexedQuery(
                dataSource = target.dataSource,
                id = id,
                initiatedBy = target.initiatedBy,
                query = target.query,
                concurrency = target.concurrency,
                delayMs = target.delayMs,
                status = CollectionSessionStatus.PENDING,
                startedAt = startedAt,
                endedAt = null,
                totalHarvested = 0,
                totalScraped = 0,
                totalSuccess = 0,
                totalFailure = 0,
                externalErrors = 0,
                pauseReason = null,
                harvestError = null
            )
        }
    }

    override suspend fun getSession(sessionId: String): CollectionSession? = database.dbQuery {
        CollectionSessionsTable.selectAll().where { CollectionSessionsTable.id eq sessionId }
            .map { rowToSession(it) }
            .singleOrNull()
    }

    override suspend fun markHarvestingComplete(sessionId: String, harvestError: String?) {
        database.dbQuery {
            CollectionSessionsTable.update({ CollectionSessionsTable.id eq sessionId }) {
                it[CollectionSessionsTable.isHarvestingComplete] = true
                if (harvestError != null) {
                    it[CollectionSessionsTable.harvestError] = harvestError
                }
            }
        }
    }

    override suspend fun updateSessionStatus(sessionId: String, status: CollectionSessionStatus) {
        database.dbQuery {
            CollectionSessionsTable.update({ CollectionSessionsTable.id eq sessionId }) {
                it[CollectionSessionsTable.status] = status
                if (status != CollectionSessionStatus.PAUSED && status != CollectionSessionStatus.PARTIALLY_COMPLETED) {
                    it[CollectionSessionsTable.pauseReason] = null
                }
            }
        }
    }

    /** One conditional UPDATE: the status check and the pause (with its reason) happen together. */
    override suspend fun compareAndPause(
        sessionId: String,
        expectedAnyOf: Set<CollectionSessionStatus>,
        pauseReason: String?
    ): Boolean = database.dbQuery {
        val updatedRows = CollectionSessionsTable.update({
            (CollectionSessionsTable.id eq sessionId) and (CollectionSessionsTable.status inList expectedAnyOf)
        }) {
            it[CollectionSessionsTable.status] = CollectionSessionStatus.PAUSED
            it[CollectionSessionsTable.pauseReason] = pauseReason
        }
        updatedRows > 0
    }

    override suspend fun compareAndSetStatus(
        sessionId: String,
        expected: CollectionSessionStatus,
        newStatus: CollectionSessionStatus
    ): Boolean = database.dbQuery {
        val updatedRows = CollectionSessionsTable.update({
            (CollectionSessionsTable.id eq sessionId) and (CollectionSessionsTable.status eq expected)
        }) {
            it[CollectionSessionsTable.status] = newStatus
            if (newStatus != CollectionSessionStatus.PAUSED) {
                // The reason belongs to a pause that is over: a finished session must not ask to be resumed.
                it[CollectionSessionsTable.pauseReason] = null
            }
            if (newStatus == CollectionSessionStatus.HARVESTING) {
                it[CollectionSessionsTable.harvestError] = null
            }
        }
        updatedRows > 0
    }


    override suspend fun incrementSessionCountsRaw(
        sessionId: String,
        harvestedDelta: Int,
        scrapedDelta: Int,
        successDelta: Int,
        failureDelta: Int,
        externalErrorsDelta: Int
    ) {
        database.dbQuery {
            CollectionSessionsTable.update({ CollectionSessionsTable.id eq sessionId }) {
                it[CollectionSessionsTable.totalHarvested] = CollectionSessionsTable.totalHarvested + harvestedDelta
                it[CollectionSessionsTable.totalScraped] = CollectionSessionsTable.totalScraped + scrapedDelta
                it[CollectionSessionsTable.totalSuccess] = CollectionSessionsTable.totalSuccess + successDelta
                it[CollectionSessionsTable.totalFailure] = CollectionSessionsTable.totalFailure + failureDelta
                it[CollectionSessionsTable.externalErrors] = CollectionSessionsTable.externalErrors + externalErrorsDelta
            }
        }
    }

    override suspend fun updateSessionEnd(sessionId: String, endedAt: Instant) {
        database.dbQuery {
            CollectionSessionsTable.update({ CollectionSessionsTable.id eq sessionId }) {
                it[CollectionSessionsTable.endedAt] = endedAt.toEpochMilliseconds()
            }
        }
    }

    suspend fun getActiveSessions(): List<CollectionSession> = database.dbQuery {
        val pendingThreshold = DatabaseNow - DEFAULT_PENDING_GRACE_PERIOD_MS
        val activeInProgressStatuses = listOf(
            CollectionSessionStatus.IN_PROGRESS,
            CollectionSessionStatus.HARVESTING,
            CollectionSessionStatus.HARVESTED
        )

        val joined = CollectionSessionsTable.join(
            otherTable = ActiveSessionLeasesTable,
            joinType = JoinType.LEFT,
            onColumn = CollectionSessionsTable.id,
            otherColumn = ActiveSessionLeasesTable.sessionId
        )

        val isExpiredOrMissingLease = (ActiveSessionLeasesTable.expiresAt.isNull()) or
            (ActiveSessionLeasesTable.expiresAt less DatabaseNow)
        val isInProgressOrHarvesting = CollectionSessionsTable.status inList activeInProgressStatuses
        val isAbandonedPending = (CollectionSessionsTable.status eq CollectionSessionStatus.PENDING) and
            (CollectionSessionsTable.startedAt less pendingThreshold)

        val condition = (isInProgressOrHarvesting and isExpiredOrMissingLease) or isAbandonedPending

        joined
            .selectAll()
            .where { condition }
            .orderBy(CollectionSessionsTable.startedAt, SortOrder.DESC)
            .map { rowToSession(it) }
    }

    /** One conditional UPDATE: the session is paused only if it is still pausable and no worker holds it. */
    suspend fun pauseAbandonedSession(
        sessionId: String,
        expectedAnyOf: Set<CollectionSessionStatus>,
        pauseReason: String,
    ): Boolean = database.dbQuery {
        val updatedRows = CollectionSessionsTable.update({
            (CollectionSessionsTable.id eq sessionId) and
                (CollectionSessionsTable.status inList expectedAnyOf) and
                noWorkerHoldsIt()
        }) {
            it[CollectionSessionsTable.status] = CollectionSessionStatus.PAUSED
            it[CollectionSessionsTable.pauseReason] = pauseReason
        }
        updatedRows > 0
    }

    /** One conditional UPDATE: the session is failed only if its status is still [expected] and no worker holds it. */
    suspend fun recordSessionFailure(
        sessionId: String,
        expected: CollectionSessionStatus,
        error: String,
        endedAt: Instant,
    ): Boolean = database.dbQuery {
        val updatedRows = CollectionSessionsTable.update({
            (CollectionSessionsTable.id eq sessionId) and
                (CollectionSessionsTable.status eq expected) and
                noWorkerHoldsIt()
        }) {
            it[CollectionSessionsTable.status] = CollectionSessionStatus.FAILED
            it[CollectionSessionsTable.harvestError] = error
            it[CollectionSessionsTable.endedAt] = endedAt.toEpochMilliseconds()
        }
        updatedRows > 0
    }

    /**
     * Records which build of the worker owns the session. It describes the latest run, so a resumed session
     * overwrites it, and `null` means "unknown for this run" rather than "keep the previous value".
     */
    suspend fun recordSessionRuntime(sessionId: String, build: String?) {
        database.dbQuery {
            CollectionSessionsTable.update({ CollectionSessionsTable.id eq sessionId }) {
                it[CollectionSessionsTable.build] = build
            }
        }
    }

    private fun rowToSession(row: ResultRow): CollectionSession {
        val dataSource = row[CollectionSessionsTable.dataSource]
        val status = row[CollectionSessionsTable.status]
        val startedAt = Instant.fromEpochMilliseconds(row[CollectionSessionsTable.startedAt])
        val endedAt = row[CollectionSessionsTable.endedAt]?.let { Instant.fromEpochMilliseconds(it) }
        val totalHarvested = row[CollectionSessionsTable.totalHarvested]
        val totalScraped = row[CollectionSessionsTable.totalScraped]
        val totalSuccess = row[CollectionSessionsTable.totalSuccess]
        val totalFailure = row[CollectionSessionsTable.totalFailure]
        val externalErrors = row[CollectionSessionsTable.externalErrors]
        val isHarvestingComplete = row[CollectionSessionsTable.isHarvestingComplete]
        val concurrency = row[CollectionSessionsTable.concurrency]
        val delayMs = row[CollectionSessionsTable.delayMs]
        val pauseReason = row[CollectionSessionsTable.pauseReason]
        val harvestError = row[CollectionSessionsTable.harvestError]
        val build = row[CollectionSessionsTable.build]
        val initiatedBy = row[CollectionSessionsTable.initiatedBy]

        return when (dataSource) {
            DataSource.BOOKS_TO_SCRAPE -> CollectionSession.WebScrape.SearchSession(
                id = row[CollectionSessionsTable.id],
                initiatedBy = initiatedBy,
                searchQuery = row[CollectionSessionsTable.searchText],
                dataSource = dataSource,
                concurrency = concurrency,
                delayMs = delayMs,
                status = status,
                startedAt = startedAt,
                endedAt = endedAt,
                totalHarvested = totalHarvested,
                totalScraped = totalScraped,
                totalSuccess = totalSuccess,
                totalFailure = totalFailure,
                externalErrors = externalErrors,
                isHarvestingComplete = isHarvestingComplete,
                pauseReason = pauseReason,
                harvestError = harvestError,
                build = build
            )
            DataSource.GOOGLE_BOOKS -> CollectionSession.ApiCollection.LabelValueIndexedQuery(
                dataSource = DataSource.GOOGLE_BOOKS,
                id = row[CollectionSessionsTable.id],
                initiatedBy = initiatedBy,
                searchLabel = row[CollectionSessionsTable.searchLabel] ?: "",
                searchValue = row[CollectionSessionsTable.searchValue] ?: "",
                concurrency = concurrency,
                delayMs = delayMs,
                status = status,
                startedAt = startedAt,
                endedAt = endedAt,
                totalHarvested = totalHarvested,
                totalScraped = totalScraped,
                totalSuccess = totalSuccess,
                totalFailure = totalFailure,
                externalErrors = externalErrors,
                isHarvestingComplete = isHarvestingComplete,
                pauseReason = pauseReason,
                harvestError = harvestError,
                build = build
            )
            DataSource.GUTENBERG, DataSource.CROSSREF -> CollectionSession.ApiCollection.SimpleIndexedQuery(
                dataSource = dataSource,
                id = row[CollectionSessionsTable.id],
                initiatedBy = initiatedBy,
                query = row[CollectionSessionsTable.searchText] ?: "",
                concurrency = concurrency,
                delayMs = delayMs,
                status = status,
                startedAt = startedAt,
                endedAt = endedAt,
                totalHarvested = totalHarvested,
                totalScraped = totalScraped,
                totalSuccess = totalSuccess,
                totalFailure = totalFailure,
                externalErrors = externalErrors,
                isHarvestingComplete = isHarvestingComplete,
                pauseReason = pauseReason,
                harvestError = harvestError,
                build = build
            )
        }
    }

    override suspend fun getSessions(
        query: CollectionSessionQuery
    ): CollectionSessionPagedResult = database.dbQuery {
        val dbQuery = CollectionSessionsTable.selectAll()
        val conditions = mutableListOf<Op<Boolean>>()

        query.status?.let {
            conditions.add(CollectionSessionsTable.status eq it)
        }
        query.type?.let {
            conditions.add(CollectionSessionsTable.type eq it)
        }
        query.dataSource?.let {
            conditions.add(CollectionSessionsTable.dataSource eq it)
        }
        query.startDate?.let {
            val startMs = parseDateToEpochMillis(it, startOfDay = true)
            conditions.add(CollectionSessionsTable.startedAt greaterEq startMs)
        }
        query.endDate?.let {
            val endMs = parseDateToEpochMillis(it, startOfDay = false)
            conditions.add(CollectionSessionsTable.startedAt lessEq endMs)
        }
        query.initiatedBy?.let {
            conditions.add(CollectionSessionsTable.initiatedBy eq it)
        }

        val finalQuery = if (conditions.isNotEmpty()) {
            val combined = conditions.reduce { acc, op -> acc and op }
            dbQuery.where { combined }
        } else {
            dbQuery
        }

        val totalCount = finalQuery.count()
        val totalPages = if (query.pageSize > 0) ceil(totalCount.toDouble() / query.pageSize).toInt() else 0

        val offset = query.page.toLong() * query.pageSize
        val items = finalQuery
            .orderBy(CollectionSessionsTable.startedAt, SortOrder.DESC)
            .limit(query.pageSize)
            .offset(offset)
            .map { rowToSession(it) }

        CollectionSessionPagedResult(
            items = items,
            currentPage = query.page,
            pageSize = query.pageSize,
            totalCount = totalCount,
            totalPages = totalPages,
            hasNext = query.page < totalPages - 1,
            hasPrevious = query.page > 0
        )
    }

    private fun parseDateToEpochMillis(dateStr: String, startOfDay: Boolean): Long {
        catch({ Instant.parse(dateStr).toEpochMilliseconds() }) { null }?.let { return it }
        return catch({
            val date = LocalDate.parse(dateStr)
            if (startOfDay) {
                date.atStartOfDayIn(TimeZone.UTC).toEpochMilliseconds()
            } else {
                date.plus(1, DateTimeUnit.DAY).atStartOfDayIn(TimeZone.UTC).toEpochMilliseconds() - 1
            }
        }) {
            throw IllegalArgumentException("Invalid date format: $dateStr. Expected YYYY-MM-DD or ISO-8601.")
        }
    }

    override suspend fun updateSessionConfig(sessionId: String, concurrency: Int?, delayMs: Long?) {
        database.dbQuery {
            CollectionSessionsTable.update({ CollectionSessionsTable.id eq sessionId }) {
                if (concurrency != null) {
                    it[CollectionSessionsTable.concurrency] = concurrency
                }
                if (delayMs != null) {
                    it[CollectionSessionsTable.delayMs] = delayMs
                }
            }
        }
    }
}
