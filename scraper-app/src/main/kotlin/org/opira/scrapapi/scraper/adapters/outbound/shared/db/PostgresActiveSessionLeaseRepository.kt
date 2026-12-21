package org.opira.scrapapi.scraper.adapters.outbound.shared.db

import arrow.core.raise.catch
import kotlin.time.Clock.System.now
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.less
import org.jetbrains.exposed.v1.core.or
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import org.opira.book.application.ports.outbound.collection.session.ActiveSessionLeaseRepository

private const val VARCHAR_ID_LENGTH = 50

object ActiveSessionLeasesTable : Table("active_session_leases") {
    val sessionId = varchar("session_id", VARCHAR_ID_LENGTH)
    val workerId = varchar("worker_id", VARCHAR_ID_LENGTH)
    val expiresAt = long("expires_at")

    override val primaryKey = PrimaryKey(sessionId)
}

class PostgresActiveSessionLeaseRepository(
    private val database: Database
) : ActiveSessionLeaseRepository {

    override suspend fun acquireLease(sessionId: String, workerId: String, leaseDurationMs: Long): Boolean = database.dbQuery {
        val currentTime = now().toEpochMilliseconds()
        val expirationTime = currentTime + leaseDurationMs

        val existingLease = ActiveSessionLeasesTable
            .selectAll()
            .where { ActiveSessionLeasesTable.sessionId eq sessionId }
            .singleOrNull()

        if (existingLease == null) {
            catch({
                ActiveSessionLeasesTable.insert {
                    it[ActiveSessionLeasesTable.sessionId] = sessionId
                    it[ActiveSessionLeasesTable.workerId] = workerId
                    it[ActiveSessionLeasesTable.expiresAt] = expirationTime
                }
                true
            }) { false }
        } else {
            val existingWorkerId = existingLease[ActiveSessionLeasesTable.workerId]
            val existingExpiresAt = existingLease[ActiveSessionLeasesTable.expiresAt]

            if (existingWorkerId == workerId || existingExpiresAt < currentTime) {
                val updatedRows = ActiveSessionLeasesTable.update({
                    (ActiveSessionLeasesTable.sessionId eq sessionId) and
                    ((ActiveSessionLeasesTable.workerId eq workerId) or (ActiveSessionLeasesTable.expiresAt less currentTime))
                }) {
                    it[ActiveSessionLeasesTable.workerId] = workerId
                    it[ActiveSessionLeasesTable.expiresAt] = expirationTime
                }
                updatedRows > 0
            } else {
                false
            }
        }
    }

    override suspend fun renewLease(sessionId: String, workerId: String, leaseDurationMs: Long): Boolean = database.dbQuery {
        val currentTime = now().toEpochMilliseconds()
        val newExpirationTime = currentTime + leaseDurationMs

        val updatedRows = ActiveSessionLeasesTable.update({
            (ActiveSessionLeasesTable.sessionId eq sessionId) and (ActiveSessionLeasesTable.workerId eq workerId)
        }) {
            it[ActiveSessionLeasesTable.expiresAt] = newExpirationTime
        }
        updatedRows > 0
    }

    override suspend fun releaseLease(sessionId: String, workerId: String) {
        database.dbQuery {
            ActiveSessionLeasesTable.deleteWhere {
                (ActiveSessionLeasesTable.sessionId eq sessionId) and (ActiveSessionLeasesTable.workerId eq workerId)
            }
        }
    }

    override suspend fun revokeLease(sessionId: String) {
        database.dbQuery {
            ActiveSessionLeasesTable.deleteWhere {
                (ActiveSessionLeasesTable.sessionId eq sessionId)
            }
        }
    }
}


