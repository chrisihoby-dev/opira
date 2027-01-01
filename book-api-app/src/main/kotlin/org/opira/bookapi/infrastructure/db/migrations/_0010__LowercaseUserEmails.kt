package org.opira.bookapi.infrastructure.db.migrations

import com.mongodb.ErrorCategory
import com.mongodb.MongoWriteException
import com.mongodb.client.MongoCollection
import com.mongodb.client.MongoDatabase
import com.mongodb.client.model.Filters.and
import com.mongodb.client.model.Filters.eq
import com.mongodb.client.model.Projections.include
import com.mongodb.client.model.Sorts.ascending
import com.mongodb.client.model.Updates.set
import io.flamingock.api.annotations.Apply
import io.flamingock.api.annotations.Change
import io.flamingock.api.annotations.Rollback
import io.flamingock.api.annotations.TargetSystem
import org.bson.Document
import org.slf4j.LoggerFactory

private const val CHANGE_ID = "010-lowercase-user-emails"
private const val CHANGE_AUTHOR = "opira"
private const val TARGET_SYSTEM_NAME = "mongodb-target"

private const val USERS_COLLECTION = "users"
private const val ID_FIELD = "_id"
private const val EMAIL_FIELD = "email"
private const val AUTH_USER_ID_FIELD = "authUserId"

/**
 * Emails are stored and looked for in lower case from now on, so a user stored before with a capital in theirs would no
 * longer be found.
 *
 * Two users whose emails differ only by their capitals cannot both have the address. The unique index refuses the second one:
 * it is left as it is and logged by its id, because only a person can say whose address it is. The API starts all the same.
 *
 * The rule is written here and not taken from the domain: a migration must always do what it did the first time.
 */
@Suppress("ClassNaming", "ClassName", "unused")
@Change(id = CHANGE_ID, author = CHANGE_AUTHOR, transactional = false)
@TargetSystem(id = TARGET_SYSTEM_NAME)
class _0010__LowercaseUserEmails {

    private val logger = LoggerFactory.getLogger(_0010__LowercaseUserEmails::class.java)

    @Apply
    @Suppress("unused")
    fun apply(database: MongoDatabase) {
        logger.info("Applying the lower case emails migration...")
        val users = database.getCollection(USERS_COLLECTION)
        val stored = users.find().projection(include(EMAIL_FIELD, AUTH_USER_ID_FIELD)).sort(ascending(ID_FIELD)).toList()
        val changed = stored.count { users.lowercaseEmailOf(it) }
        logger.info("Lower case emails migration applied successfully: {} user(s) changed.", changed)
    }

    /** Whether the email of [user] was changed. It is not when it is in lower case already, or when another user has it. */
    private fun MongoCollection<Document>.lowercaseEmailOf(user: Document): Boolean {
        val email = user.getString(EMAIL_FIELD).orEmpty()
        val lowercase = email.trim().lowercase()
        if (lowercase == email || lowercase.isEmpty()) return false
        return try {
            updateOne(and(eq(ID_FIELD, user[ID_FIELD]), eq(EMAIL_FIELD, email)), set(EMAIL_FIELD, lowercase)).modifiedCount > 0
        } catch (e: MongoWriteException) {
            if (e.error.category != ErrorCategory.DUPLICATE_KEY) throw e
            logger.warn(
                "The email of user {} was left as it is: another user has the same one in lower case. Decide which of the two keeps it.",
                user.getString(AUTH_USER_ID_FIELD)
            )
            false
        }
    }

    @Rollback
    @Suppress("unused")
    fun rollback() {
        logger.info("Nothing to roll back: the emails stay in lower case, their first spelling was not kept.")
    }
}
