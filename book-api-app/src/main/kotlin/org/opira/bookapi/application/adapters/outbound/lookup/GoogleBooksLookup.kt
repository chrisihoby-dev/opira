package org.opira.bookapi.application.adapters.outbound.lookup

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import kotlinx.serialization.Serializable
import org.opira.book.application.ports.outbound.errorFixer.BookMetadataLookup
import org.opira.book.domain.model.book.model.BookCandidate
import org.opira.book.domain.model.book.model.EvidenceSource
import org.opira.book.domain.model.book.model.LookupQuery
import org.opira.book.domain.model.book.model.LookupResult
import org.opira.common.utils.secureGoogleCoverUrl

/** Google reads the key from this header too. In the address, it would be in the trace of every request. */
private const val API_KEY_HEADER = "X-Goog-Api-Key"

private const val MAX_RESULTS = "5"
private const val FIELDS =
    "items(id,volumeInfo(title,authors,description,industryIdentifiers,imageLinks,language,publishedDate))"
private val HTML_BREAKS = Regex("""(?i)<\s*(br\s*/?|/p|/li|/div)\s*>""")
private val HTML_TAGS = Regex("""<[^>]*>""")
private val SPACES = Regex("""[ \t]+""")
private val BLANK_LINES = Regex("""\n{3,}""")

/**
 * Looks the book up in Google Books: by ISBN when the record has a valid one, otherwise by title and first author.
 * The host and key are configuration, never taken from the record, and the record's text only ever travels as an
 * encoded query value. Needs an API key: anonymous calls are answered with 429.
 */
internal class GoogleBooksLookup(
    private val client: HttpClient,
    private val baseUrl: String,
    private val apiKey: String,
) : BookMetadataLookup {

    override suspend fun invoke(query: LookupQuery): LookupResult {
        val search = query.toGoogleSearch() ?: return LookupResult()
        val volumes = client.get(baseUrl) {
            header(API_KEY_HEADER, apiKey)
            url {
                parameters.append("q", search)
                parameters.append("maxResults", MAX_RESULTS)
                parameters.append("printType", "BOOKS")
                parameters.append("fields", FIELDS)
            }
        }.decodeOrNull<GoogleVolumes>()
        return LookupResult(volumes?.items.orEmpty().mapNotNull(GoogleVolume::toCandidate))
    }
}

/** `isbn:` when the ISBN is valid, else a title+author search. Quotes are stripped so the text cannot add operators. */
private fun LookupQuery.toGoogleSearch(): String? {
    val isbn = isbn
    val title = title
    val firstAuthor = firstAuthor
    return when {
        isbn != null -> "isbn:$isbn"
        title != null && firstAuthor != null ->
            """intitle:"${title.withoutQuotes()}" inauthor:"${firstAuthor.withoutQuotes()}""""
        else -> null
    }
}

private fun String.withoutQuotes() = replace('"', ' ').trim()

@Serializable
internal data class GoogleVolumes(val items: List<GoogleVolume> = emptyList())

@Serializable
internal data class GoogleVolume(val id: String, val volumeInfo: GoogleVolumeInfo? = null)

@Serializable
internal data class GoogleVolumeInfo(
    val title: String? = null,
    val authors: List<String>? = null,
    val description: String? = null,
    val industryIdentifiers: List<GoogleIdentifier>? = null,
    val imageLinks: GoogleImageLinks? = null,
    val language: String? = null,
    val publishedDate: String? = null,
)

@Serializable
internal data class GoogleIdentifier(val type: String, val identifier: String)

@Serializable
internal data class GoogleImageLinks(val thumbnail: String? = null)

internal fun GoogleVolume.toCandidate(): BookCandidate? {
    val info = volumeInfo ?: return null
    val identifiers = info.industryIdentifiers.orEmpty()
    val isbn = identifiers.firstOrNull { it.type == "ISBN_13" } ?: identifiers.firstOrNull { it.type == "ISBN_10" }
    return BookCandidate(
        source = EvidenceSource.GOOGLE_BOOKS,
        reference = id,
        title = info.title,
        authors = info.authors.orEmpty(),
        isbn = isbn?.identifier,
        description = info.description?.let(::plainText),
        cover = info.imageLinks?.thumbnail?.let(::secureGoogleCoverUrl),
        language = info.language,
        publishedDate = info.publishedDate,
    )
}

/** Google descriptions carry HTML; keep the text, with paragraph breaks as line breaks. */
internal fun plainText(html: String): String = html
    .replace(HTML_BREAKS, "\n")
    .replace(HTML_TAGS, "")
    .replace("&nbsp;", " ")
    .replace("&quot;", "\"")
    .replace("&#39;", "'")
    .replace("&lt;", "<")
    .replace("&gt;", ">")
    .replace("&amp;", "&")
    .replace(SPACES, " ")
    .lines().joinToString("\n") { it.trim() }
    .replace(BLANK_LINES, "\n\n")
    .trim()
