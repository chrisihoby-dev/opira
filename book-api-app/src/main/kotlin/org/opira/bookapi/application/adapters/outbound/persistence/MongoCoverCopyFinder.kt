package org.opira.bookapi.application.adapters.outbound.persistence

import com.mongodb.client.model.Filters
import com.mongodb.client.model.Projections
import com.mongodb.kotlin.client.coroutine.MongoDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.toList
import org.bson.Document
import org.slf4j.LoggerFactory

private const val BOOKS = "books"
private const val COLLECTED_BOOKS = "collected-books"

/**
 * Finds the covers already copied into the stack's storage, by the source's link each copy keeps as its original
 * cover: on valid books (`originalCover`) and on collected records (`brut.originalCover`). Both are asked because a
 * collected record that becomes valid leaves the collected records. Both fields are indexed (migration 007).
 */
class MongoCoverCopyFinder(private val database: MongoDatabase) {
    private val logger = LoggerFactory.getLogger(MongoCoverCopyFinder::class.java)

    /**
     * For each of [links] kept as an original cover, the path of its copy. Best effort: a collection that cannot be read
     * adds nothing (those covers are then copied again), and the error class is logged.
     */
    suspend fun find(links: Set<String>): Map<String, String> {
        if (links.isEmpty()) return emptyMap()
        return copiesIn(COLLECTED_BOOKS, links, inside = "brut") + copiesIn(BOOKS, links, inside = null)
    }

    /** The copies recorded in [collection], whose cover fields are at the top or [inside] a sub-document. */
    private suspend fun copiesIn(collection: String, links: Set<String>, inside: String?): Map<String, String> {
        val prefix = inside?.let { "$it." }.orEmpty()
        return try {
            database.getCollection<Document>(collection)
                .find(Filters.`in`("${prefix}originalCover", links))
                .projection(Projections.include("${prefix}originalCover", "${prefix}cover"))
                .toList()
                .mapNotNull { document ->
                    val covers = if (inside == null) document else document.get(inside, Document::class.java)
                    val link = covers?.getString("originalCover")
                    val copy = covers?.getString("cover")
                    if (link != null && copy != null) link to copy else null
                }
                .toMap()
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            logger.warn("Cover copy lookup in {} failed for {} links: {}", collection, links.size, e::class.simpleName)
            emptyMap()
        }
    }
}
