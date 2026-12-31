package org.opira.scrapapi.scraper.adapters.outbound.shared.db

import arrow.core.raise.catch
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.less
import org.jetbrains.exposed.v1.core.or
import org.jetbrains.exposed.v1.core.plus
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update

private const val VARCHAR_ID_LENGTH = 50

object ActiveSessionLeasesTable : Table("active_session_leases") {
    val sessionId = varchar("session_id", VARCHAR_ID_LENGTH)
    val workerId = varchar("worker_id", VARCHAR_ID_LENGTH)
    val expiresAt = long("expires_at")

    override val primaryKey = PrimaryKey(sessionId)
}

/** Every time is read from PostgreSQL's clock ([DatabaseNow]), so the instances do not have to agree on theirs. */
class PostgresActiveSessionLeaseRepository(
    private val database: Database
) : ActiveSessionLeaseManager {

    override suspend fun acquireLease(sessionId: String, workerId: String, leaseDurationMs: Long): Boolean = database.dbQuery {
        val leaseExists = ActiveSessionLeasesTable
            .selectAll()
            .where { ActiveSessionLeasesTable.sessionId eq sessionId }
            .any()

        if (!leaseExists) {
            catch({
                ActiveSessionLeasesTable.insert {
                    it[ActiveSessionLeasesTable.sessionId] = sessionId
                    it[ActiveSessionLeasesTable.workerId] = workerId
                    it[ActiveSessionLeasesTable.expiresAt] = DatabaseNow + leaseDurationMs
                }
                true
            }) { false }
        } else {
            val updatedRows = ActiveSessionLeasesTable.update({
                (ActiveSessionLeasesTable.sessionId eq sessionId) and
                    ((ActiveSessionLeasesTable.workerId eq workerId) or (ActiveSessionLeasesTable.expiresAt less DatabaseNow))
            }) {
                it[ActiveSessionLeasesTable.workerId] = workerId
                it[ActiveSessionLeasesTable.expiresAt] = DatabaseNow + leaseDurationMs
            }
            updatedRows > 0
        }
    }

    override suspend fun renewLease(sessionId: String, workerId: String, leaseDurationMs: Long): Boolean = database.dbQuery {
        val updatedRows = ActiveSessionLeasesTable.update({
            (ActiveSessionLeasesTable.sessionId eq sessionId) and (ActiveSessionLeasesTable.workerId eq workerId)
        }) {
            it[ActiveSessionLeasesTable.expiresAt] = DatabaseNow + leaseDurationMs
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
}


