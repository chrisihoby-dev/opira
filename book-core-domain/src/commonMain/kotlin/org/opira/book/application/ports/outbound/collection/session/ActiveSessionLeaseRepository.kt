package org.opira.book.application.ports.outbound.collection.session

/**
 * Functional interface to acquire a lease for a given session.
 */
fun interface SessionLeaseAcquirer {
    suspend fun acquireLease(sessionId: String, workerId: String, leaseDurationMs: Long): Boolean
}

/**
 * Functional interface to renew an existing lease.
 */
fun interface SessionLeaseRenewer {
    suspend fun renewLease(sessionId: String, workerId: String, leaseDurationMs: Long): Boolean
}

/**
 * Functional interface to release a lease gracefully.
 */
fun interface SessionLeaseReleaser {
    suspend fun releaseLease(sessionId: String, workerId: String)
}

/**
 * Functional interface to unconditionally revoke any lease for a given session.
 */
fun interface SessionLeaseRevoker {
    suspend fun revokeLease(sessionId: String)
}

/**
 * Composite interface used by workers to manage their own active leases.
 */
interface ActiveSessionLeaseManager : SessionLeaseAcquirer, SessionLeaseRenewer, SessionLeaseReleaser

/**
 * Complete repository interface encompassing all lease operations.
 */
interface ActiveSessionLeaseRepository : ActiveSessionLeaseManager, SessionLeaseRevoker
