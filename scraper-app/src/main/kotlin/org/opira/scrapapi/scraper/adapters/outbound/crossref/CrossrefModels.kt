package org.opira.scrapapi.scraper.adapters.outbound.crossref

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** The answer to `GET /works` from the Crossref REST API: the page is under `message`. */
@Serializable
data class CrossrefAnswer(val message: CrossrefPage = CrossrefPage())

@Serializable
data class CrossrefPage(
    @SerialName("total-results")
    val totalResults: Int = 0,
    val items: List<CrossrefWork> = emptyList(),
)

/** A registered work, with only the fields the fetcher selects. */
@Serializable
data class CrossrefWork(
    @SerialName("DOI")
    val doi: String,
    val title: List<String> = emptyList(),
    val author: List<CrossrefContributor> = emptyList(),
    @SerialName("ISBN")
    val isbn: List<String> = emptyList(),
    val published: CrossrefDate? = null,
    val subject: List<String> = emptyList(),
)

/** A person (`given`, `family`) or an organisation (`name`). */
@Serializable
data class CrossrefContributor(
    val given: String? = null,
    val family: String? = null,
    val name: String? = null,
)

/** A date as `[[year, month, day]]`, where month and day are optional. */
@Serializable
data class CrossrefDate(
    @SerialName("date-parts")
    val dateParts: List<List<Int?>> = emptyList(),
)
