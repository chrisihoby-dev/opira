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

fun createPostgresDatabase(url: String, user: String, password: String): Database {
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
    val dataSource = HikariDataSource(config)

    dataSource.connection.use { connection ->
        val database = DatabaseFactory.getInstance().findCorrectDatabaseImplementation(JdbcConnection(connection))
        val liquibase = Liquibase("db/changelog/db.changelog-master.xml", ClassLoaderResourceAccessor(), database)
        liquibase.update()
    }

    return Database.connect(
        datasource = dataSource,
        databaseConfig = DatabaseConfig {
            warnLongQueriesDuration = SLOW_QUERY_THRESHOLD_MS
        }
    )
}
