package org.opira.scrapapi.scraper.infrastructure.config

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import liquibase.Liquibase
import liquibase.database.DatabaseFactory
import liquibase.database.jvm.JdbcConnection
import liquibase.resource.ClassLoaderResourceAccessor
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.core.DatabaseConfig

private const val SLOW_QUERY_THRESHOLD_MS = 200L
private const val DEFAULT_MAX_POOL_SIZE = 10
private const val INITIALIZATION_FAIL_TIMEOUT_MS = 15_000L

/** Names the lock that the migrations run under: any number will do, as long as every instance uses the same one. */
private const val MIGRATION_LOCK = 20_261_231L

/** @param closeWhenStopped Receives the connection pool, which [Database] neither closes nor gives back. */
fun createPostgresDatabase(
    url: String,
    user: String,
    password: String,
    closeWhenStopped: (AutoCloseable) -> Unit = {}
): Database {
    val config = HikariConfig().apply {
        driverClassName = "org.postgresql.Driver"
        jdbcUrl = url
        username = user
        this.password = password
        maximumPoolSize = DEFAULT_MAX_POOL_SIZE
        isAutoCommit = false
        transactionIsolation = "TRANSACTION_REPEATABLE_READ"
        initializationFailTimeout = INITIALIZATION_FAIL_TIMEOUT_MS
        validate()
    }
    val dataSource = HikariDataSource(config).also(closeWhenStopped)

    migrate(dataSource)

    return Database.connect(
        datasource = dataSource,
        databaseConfig = DatabaseConfig {
            warnLongQueriesDuration = SLOW_QUERY_THRESHOLD_MS
        }
    )
}

/**
 * Brings the schema up to date, one instance at a time. Liquibase has a lock of its own, but creates its tables before it
 * takes it: instances that start together on an empty database would create the same table, and all but one would stop.
 *
 * The PostgreSQL lock lasts as long as the transaction of its own connection, which [use] ends, even after a failure. The
 * migrations run on a second connection, opened once the lock is held: they see what the previous instance has applied.
 */
private fun migrate(dataSource: HikariDataSource) = dataSource.connection.use { lock ->
    lock.createStatement().use { it.execute("SELECT pg_advisory_xact_lock($MIGRATION_LOCK)") }
    dataSource.connection.use { connection ->
        val database = DatabaseFactory.getInstance().findCorrectDatabaseImplementation(JdbcConnection(connection))
        Liquibase("db/changelog/db.changelog-master.xml", ClassLoaderResourceAccessor(), database).update()
    }
}
