package org.opira.bookapi.application.adapters.outbound.persistence

import com.mongodb.client.model.Filters.eq
import com.mongodb.client.model.ReplaceOptions
import com.mongodb.kotlin.client.coroutine.MongoDatabase
import java.security.MessageDigest
import java.util.Date
import kotlin.time.Duration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.serialization.Serializable
import org.bson.Document
import org.opira.book.application.ports.outbound.errorFixer.FixProposalCacheReader
import org.opira.book.application.ports.outbound.errorFixer.FixProposalCacheWriter
import org.opira.book.domain.model.book.model.BookFixResponse
import org.opira.book.domain.model.book.model.FieldOrigin
import org.opira.book.domain.model.book.model.FieldProvenance
import org.opira.book.domain.model.book.model.FixProposal
import org.opira.book.domain.model.book.model.FixedBook
import org.opira.book.domain.model.book.model.MissingField
import org.opira.book.domain.model.book.model.NoProposalReason
import org.opira.common.utils.jsonConfig
import org.slf4j.LoggerFactory

private const val FIX_CACHE_COLLECTION = "book_fix_cache"
private const val PAYLOAD_FIELD = "payload"
private const val EXPIRE_AT_FIELD = "expireAt"

/**
 * Remembers book fix proposals in MongoDB for a short time, so a repeated click (on any pod) is answered without
 * looking anything up again.
 *
 * The entry id is a SHA-256 of the cache key (the stored record's content), so a record that changed never finds an
 * old entry. Entries carry their own `expireAt` and are ignored once it has passed, because the TTL sweep only runs
 * about once a minute. A cache problem never fails a request: an unreadable entry is a miss.
 */
class MongoFixProposalCache(
    database: MongoDatabase,
    private val ttl: Duration,
    private val nowMillis: () -> Long = System::currentTimeMillis,
) : FixProposalCacheReader, FixProposalCacheWriter {
    private val entries = database.getCollection<Document>(FIX_CACHE_COLLECTION)
    private val logger = LoggerFactory.getLogger(MongoFixProposalCache::class.java)

    override suspend fun invoke(key: String): BookFixResponse? {
        val entry = entries.find(eq("_id", key.sha256())).firstOrNull()
        val expired = entry == null || (entry.getDate(EXPIRE_AT_FIELD)?.time ?: 0L) <= nowMillis()
        val response = if (expired) null else entry.getString(PAYLOAD_FIELD)?.let(::decodeOrNull)
        logger.debug("Book fix cache {}", if (response != null) "hit" else "miss")
        return response
    }

    override suspend fun invoke(key: String, response: BookFixResponse) {
        val payload = response.toStored()?.let { jsonConfig.encodeToString(StoredResponse.serializer(), it) } ?: return
        val entry = Document("_id", key.sha256())
            .append(PAYLOAD_FIELD, payload)
            .append(EXPIRE_AT_FIELD, Date(nowMillis() + ttl.inWholeMilliseconds))
        entries.replaceOne(eq("_id", key.sha256()), entry, ReplaceOptions().upsert(true))
    }

    private fun decodeOrNull(payload: String): BookFixResponse? = try {
        jsonConfig.decodeFromString(StoredResponse.serializer(), payload).toDomain()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // An entry written by an older version, or damaged: treat it as a miss. The class name is enough to log.
        logger.warn("Ignoring an unreadable book fix cache entry ({})", e::class.simpleName)
        null
    }
}

private fun String.sha256(): String =
    MessageDigest.getInstance("SHA-256").digest(toByteArray()).joinToString("") { "%02x".format(it) }

// region Storage shape: the domain types are not serializable, so the cache keeps its own copy of what it stores.

@Serializable
private data class StoredBook(
    val id: String,
    val title: String? = null,
    val cover: String? = null,
    val categories: List<String> = emptyList(),
    val description: String? = null,
    val isbn: String? = null,
    val authors: List<String> = emptyList(),
    val pageCount: Int? = null,
    val language: String? = null,
    val publishedDate: String? = null,
)

@Serializable
private data class StoredProvenance(val field: String, val origin: String, val source: String? = null)

@Serializable
private data class StoredProposal(
    val book: StoredBook,
    val filled: List<StoredProvenance>,
    val stillMissing: List<String>,
    val warnings: List<String>,
)

@Serializable
private data class StoredNoProposal(val reason: String, val stillMissing: List<String>, val warnings: List<String>)

@Serializable
private data class StoredResponse(val proposal: StoredProposal? = null, val noProposal: StoredNoProposal? = null)

/** Only successes and "no proposal" answers are cached (see `proposeBookFixWithinLimits`); anything else is skipped. */
private fun BookFixResponse.toStored(): StoredResponse? = when (this) {
    is BookFixResponse.Success -> StoredResponse(proposal = proposal.toStored())
    is BookFixResponse.NoProposal ->
        StoredResponse(noProposal = StoredNoProposal(reason.name, stillMissing.map { it.name }, warnings))
    is BookFixResponse.ExternalFailure, is BookFixResponse.QuotaExceeded -> null
}

private fun FixProposal.toStored() = StoredProposal(
    book = StoredBook(
        book.id, book.title, book.cover, book.categories, book.description, book.isbn, book.authors,
        book.pageCount, book.language, book.publishedDate,
    ),
    filled = filled.map { (field, provenance) -> StoredProvenance(field.name, provenance.origin.name, provenance.source) },
    stillMissing = stillMissing.map { it.name },
    warnings = warnings,
)

// Used by decodeOrNull. detekt cannot see that call: its receiver comes from `StoredResponse.serializer()`, which the
// serialization compiler plugin generates and detekt's analysis does not run.
@Suppress("UnusedPrivateFunction")
private fun StoredResponse.toDomain(): BookFixResponse? = when {
    proposal != null -> BookFixResponse.Success(proposal.toDomain())
    noProposal != null -> BookFixResponse.NoProposal(
        reason = NoProposalReason.valueOf(noProposal.reason),
        stillMissing = noProposal.stillMissing.map { MissingField.valueOf(it) }.toSet(),
        warnings = noProposal.warnings,
    )
    else -> null
}

private fun StoredProposal.toDomain() = FixProposal(
    book = FixedBook(
        book.id, book.title, book.cover, book.categories, book.description, book.isbn, book.authors,
        book.pageCount, book.language, book.publishedDate,
    ),
    filled = filled.associate {
        MissingField.valueOf(it.field) to FieldProvenance(FieldOrigin.valueOf(it.origin), it.source)
    },
    stillMissing = stillMissing.map { MissingField.valueOf(it) }.toSet(),
    warnings = warnings,
)

// endregion
