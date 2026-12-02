package org.opira.loadtest.common.cleanup

import com.mongodb.client.MongoClients
import com.mongodb.client.model.Filters
import org.bson.Document
import java.nio.charset.StandardCharsets
import java.util.UUID

private const val DEFAULT_MONGO_URI = "mongodb://localhost:27017"
private const val DEFAULT_DATABASE_NAME = "books-db"
private const val USERS_COLLECTION = "users"
private const val NOTIFICATIONS_COLLECTION = "notifications"
private const val AUTH_USER_ID_FIELD = "authUserId"
private const val USERNAME_FIELD = "username"
private const val EMAIL_FIELD = "email"
private const val FIRST_NAME_FIELD = "firstName"
private const val LAST_NAME_FIELD = "lastName"
private const val ROLES_FIELD = "roles"
private const val EMAIL_VERIFIED_FIELD = "emailVerified"
private const val TEXT_FIELD = "text"
private const val DEFAULT_ROLE = "user"
private const val SEED_FIRST_NAME = "Seed"
private const val SEED_LAST_NAME = "User"
private const val TEST_EMAIL_REGEX = ".*@opira\\.test$"
private const val LOAD_TEST_NOTIF_REGEX = "^\\[LOAD_TEST\\].*"
private const val PROP_MONGO_URI = "mongoUri"
private const val PROP_DATABASE_NAME = "databaseName"
private const val SEED_USER_ID_PREFIX = "loadtest-user-"
private const val USERNAME_PREFIX = "loadtest_user_"
private const val EMAIL_PREFIX = "loadtest_"
private const val EMAIL_SUFFIX = "@opira.test"

object LoadTestCleanupHelper {

    fun generateDeterministicUserId(index: Int): String =
        UUID.nameUUIDFromBytes("$SEED_USER_ID_PREFIX$index".toByteArray(StandardCharsets.UTF_8)).toString()

    fun seedTestUsers(
        count: Int,
        mongoUri: String = System.getProperty(PROP_MONGO_URI) ?: DEFAULT_MONGO_URI,
        databaseName: String = System.getProperty(PROP_DATABASE_NAME) ?: DEFAULT_DATABASE_NAME
    ) {
        runCatching {
            MongoClients.create(mongoUri).use { client ->
                val db = client.getDatabase(databaseName)
                val usersCollection = db.getCollection(USERS_COLLECTION, Document::class.java)

                val documents = (1..count).map { i ->
                    Document().apply {
                        put(AUTH_USER_ID_FIELD, generateDeterministicUserId(i))
                        put(USERNAME_FIELD, "$USERNAME_PREFIX$i")
                        put(EMAIL_FIELD, "$EMAIL_PREFIX$i$EMAIL_SUFFIX")
                        put(FIRST_NAME_FIELD, SEED_FIRST_NAME)
                        put(LAST_NAME_FIELD, SEED_LAST_NAME)
                        put(ROLES_FIELD, listOf(DEFAULT_ROLE))
                        put(EMAIL_VERIFIED_FIELD, true)
                    }
                }
                usersCollection.insertMany(documents)
                println("[LOAD_TEST_SEED] Pre-seeded $count test users in MongoDB ($databaseName).")
            }
        }.onFailure { exception ->
            System.err.println("[LOAD_TEST_SEED] Warning: Failed to pre-seed test users in MongoDB: ${exception.message}")
        }
    }

    fun cleanupTestData(
        mongoUri: String = System.getProperty(PROP_MONGO_URI) ?: DEFAULT_MONGO_URI,
        databaseName: String = System.getProperty(PROP_DATABASE_NAME) ?: DEFAULT_DATABASE_NAME
    ) {
        runCatching {
            MongoClients.create(mongoUri).use { client ->
                val db = client.getDatabase(databaseName)
                val usersCollection = db.getCollection(USERS_COLLECTION, Document::class.java)
                val notifsCollection = db.getCollection(NOTIFICATIONS_COLLECTION, Document::class.java)

                val usersDeleted = usersCollection.deleteMany(
                    Filters.regex(EMAIL_FIELD, TEST_EMAIL_REGEX)
                ).deletedCount

                val notifsDeleted = notifsCollection.deleteMany(
                    Filters.regex(TEXT_FIELD, LOAD_TEST_NOTIF_REGEX)
                ).deletedCount

                println("[LOAD_TEST_CLEANUP] Purged $usersDeleted test users and $notifsDeleted [LOAD_TEST] notifications from MongoDB ($databaseName).")
            }
        }.onFailure { exception ->
            System.err.println("[LOAD_TEST_CLEANUP] Warning: Failed to cleanup test data from MongoDB: ${exception.message}")
        }
    }
}
