package org.opira.bookapi.infrastructure.db

import com.mongodb.client.MongoClients
import io.flamingock.api.annotations.EnableFlamingock
import io.flamingock.api.annotations.Stage
import io.flamingock.community.Flamingock
import io.flamingock.store.mongodb.sync.MongoDBSyncAuditStore
import io.flamingock.targetsystem.mongodb.sync.MongoDBSyncTargetSystem
import org.slf4j.LoggerFactory

private const val AUDIT_COLLECTION_NAME = "flamingock_audit"
private const val TARGET_SYSTEM_NAME = "mongodb-target"

@EnableFlamingock(
    stages = [
        Stage(name = "initial-indexes", location = "org.opira.bookapi.infrastructure.db.migrations")
    ]
)
class FlamingockConfig

object DatabaseMigrationRunner {
    private val logger = LoggerFactory.getLogger(DatabaseMigrationRunner::class.java)

    fun runMigrations(connectionString: String, databaseName: String) {
        logger.info("Starting Flamingock database migrations for database: {}", databaseName)
        val mongoClient = MongoClients.create(connectionString)
        try {
            val targetSystem = MongoDBSyncTargetSystem(TARGET_SYSTEM_NAME, mongoClient, databaseName)
            val auditStore = MongoDBSyncAuditStore.from(targetSystem).withAuditRepositoryName(AUDIT_COLLECTION_NAME)

            Flamingock.builder()
                .setAuditStore(auditStore)
                .addTargetSystem(targetSystem)
                .build()
                .run()

            logger.info("Flamingock database migrations completed successfully for database: {}", databaseName)
        } catch (@Suppress("TooGenericExceptionCaught") ex: Exception) {
            logger.error(
                "Failed to execute Flamingock database migrations for database: {}. Error: {}",
                databaseName,
                ex.message,
                ex
            )
            throw ex
        } finally {
            mongoClient.close()
        }
    }
}
