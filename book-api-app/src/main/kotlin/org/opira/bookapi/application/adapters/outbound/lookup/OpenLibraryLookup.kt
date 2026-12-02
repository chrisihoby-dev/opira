package org.opira.bookapi.application.adapters.outbound.lookup

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.opira.book.application.ports.outbound.errorFixer.BookMetadataLookup
import org.opira.book.domain.model.book.model.BookCandidate
import org.opira.book.domain.model.book.model.EvidenceSource
import org.opira.book.domain.model.book.model.LookupQuery
import org.opira.book.domain.model.book.model.LookupResult
import org.opira.book.domain.model.book.model.toValidIsbnOrNull

private const val EDITIONS_LIMIT = "100"
private val WORK_ID = Regex("""OL\d{1,12}W""")
private val EDITION_ID = Regex("""OL\d{1,12}M""")
private val YEAR = Regex("""\d{4}""")

/**
 * Resolves a missing ISBN through the id the book was collected under (`OL...W` work or `OL...M` edition).
 *
 * Measured on real failures: re-fetching by id returns no descriptions or covers (the collector already saw them),
 * but the work's editions list yields an ISBN for about 4 in 10 books that lack one. The edition chosen is the
 * earliest one that has a valid ISBN, and its year travels with the candidate so the reviewer sees it. Only the id
 * (checked against a strict pattern) goes into the path; the host is configuration.
 *
 * @property beforeRequest runs right before each HTTP request and never when no request is made, so a caller can pace
 * the requests (the bulk enrichment keeps to Open Library's one request per second) without waiting for records that
 * are not queried at all.
 */
internal class OpenLibraryLookup(
    private val client: HttpClient,
    private val baseUrl: String,
    private val beforeRequest: suspend () -> Unit = {},
) : BookMetadataLookup {

    override suspend fun invoke(query: LookupQuery): LookupResult {
        if (query.isbn != null) return LookupResult()
        val id = query.sourceId
        val edition = when {
            WORK_ID.matches(id) -> earliestEditionWithIsbn(id)
            EDITION_ID.matches(id) -> {
                beforeRequest()
                client.get("${baseUrl.trimEnd('/')}/books/$id.json").decodeOrNull<OpenLibraryEdition>()
            }
            else -> null
        }
        val isbn = edition?.validIsbn() ?: return LookupResult()
        return LookupResult(
            listOf(
                BookCandidate(
                    source = EvidenceSource.OPEN_LIBRARY,
                    reference = id,
                    isbn = isbn,
                    publishedDate = edition.publishDate,
                    matchedBySourceId = true,
                ),
            ),
        )
    }

    private suspend fun earliestEditionWithIsbn(workId: String): OpenLibraryEdition? {
        beforeRequest()
        return client.get("${baseUrl.trimEnd('/')}/works/$workId/editions.json") {
            url { parameters.append("limit", EDITIONS_LIMIT) }
        }.decodeOrNull<OpenLibraryEditions>()
            ?.entries.orEmpty()
            .filter { it.validIsbn() != null }
            .minByOrNull { it.publicationYear() ?: Int.MAX_VALUE }
    }
}

@Serializable
internal data class OpenLibraryEditions(val entries: List<OpenLibraryEdition> = emptyList())

@Serializable
internal data class OpenLibraryEdition(
    @SerialName("isbn_13") val isbn13: List<String>? = null,
    @SerialName("isbn_10") val isbn10: List<String>? = null,
    @SerialName("publish_date") val publishDate: String? = null,
)

/** The first ISBN-13 that passes the checksum, else the first valid ISBN-10. */
internal fun OpenLibraryEdition.validIsbn(): String? =
    isbn13.orEmpty().firstNotNullOfOrNull { it.toValidIsbnOrNull() }
        ?: isbn10.orEmpty().firstNotNullOfOrNull { it.toValidIsbnOrNull() }

private fun OpenLibraryEdition.publicationYear(): Int? = publishDate?.let { YEAR.find(it)?.value?.toInt() }
