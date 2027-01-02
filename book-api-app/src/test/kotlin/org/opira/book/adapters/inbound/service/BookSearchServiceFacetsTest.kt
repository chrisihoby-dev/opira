package org.opira.book.adapters.inbound.service

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.opira.book.application.ports.outbound.book.BookFacetsFetcher
import org.opira.book.application.ports.outbound.book.BooksPaginatedSearcher
import org.opira.book.application.ports.outbound.errorFixer.ErroneousBooksPaginatedSearcher
import org.opira.book.domain.model.book.model.BookFacets
import org.opira.book.domain.model.book.model.BookResult
import org.opira.book.domain.model.book.model.BookSearchQuery
import org.opira.book.domain.model.book.model.BookSummaryItem
import org.opira.book.domain.model.book.model.FacetBucket
import org.opira.book.domain.model.book.model.GenericExternalError
import org.opira.book.domain.model.book.model.SearchResultModel
import org.opira.bookapi.application.adapters.inbound.book.service.BookSearchService
import org.opira.common.adapters.outbound.book.dtos.BookSearchErrorDto
import org.opira.common.adapters.outbound.book.dtos.BookSearchResponse
import org.opira.common.adapters.outbound.book.dtos.FacetBucketDto

private val query = BookSearchQuery(searchTerm = "", page = 0, pageSize = 10)

private val oneBook = BookResult(
    books = listOf(
        BookSummaryItem("1", "SCRAP", "Title", null, emptyList(), "1", listOf("Author"), "2004", null),
    ),
    currentPage = 0,
    pageSize = 10,
    totalCount = 1,
    totalPages = 1,
    hasNext = false,
    hasPrevious = false,
    nextCursor = "cursor-1",
)

private val facets = BookFacets(
    languages = listOf(FacetBucket("en", 3)),
    decades = listOf(FacetBucket("2000", 2, "2000s")),
    categories = listOf(FacetBucket("fiction", 4, "Fiction")),
    authors = listOf(FacetBucket("Ann Author", 2)),
)

private fun service(
    result: SearchResultModel = oneBook,
    facetsFetcher: BookFacetsFetcher,
) = BookSearchService(
    booksPaginatedSearcher = BooksPaginatedSearcher { result },
    erroneousBooksPaginatedSearcher = ErroneousBooksPaginatedSearcher { result },
    bookDetailsFetcher = { null },
    erroneousBookDetailsFetcher = { null },
    bookFacetsFetcher = facetsFetcher,
)

class BookSearchServiceFacetsTest : BehaviorSpec({
    Given("a search that asks for facets") {
        When("the facets are computed") {
            val answer = service(facetsFetcher = { facets }).findBooksBySearchTerm(query, withFacets = true)

            Then("they are added to the page, in the transport form") {
                val response = answer.shouldBeInstanceOf<BookSearchResponse>()
                val dto = response.facets.shouldNotBeNull()
                dto.languages shouldBe listOf(FacetBucketDto("en", 3))
                dto.decades shouldBe listOf(FacetBucketDto("2000", 2, "2000s"))
                dto.categories shouldBe listOf(FacetBucketDto("fiction", 4, "Fiction"))
                dto.authors shouldBe listOf(FacetBucketDto("Ann Author", 2))
            }

            Then("the page and its cursor are untouched") {
                val response = answer.shouldBeInstanceOf<BookSearchResponse>()
                response.items.map { it.id } shouldBe listOf("1")
                response.nextCursor shouldBe "cursor-1"
            }
        }

        When("the facets cannot be computed") {
            val answer = service(facetsFetcher = { null }).findBooksBySearchTerm(query, withFacets = true)

            Then("the page is still served, without facets") {
                val response = answer.shouldBeInstanceOf<BookSearchResponse>()
                response.items.map { it.id } shouldBe listOf("1")
                response.facets.shouldBeNull()
            }
        }

        When("the search itself fails") {
            val answer = service(result = GenericExternalError("Infra error"), facetsFetcher = { facets })
                .findBooksBySearchTerm(query, withFacets = true)

            Then("the failure is answered, not hidden behind the facets") {
                answer.shouldBeInstanceOf<BookSearchErrorDto>()
            }
        }
    }

    Given("a search that does not ask for facets") {
        var asked = false
        val answer = service(facetsFetcher = { asked = true; facets }).findBooksBySearchTerm(query)

        When("it is answered") {
            Then("the facets are not computed and the answer carries none") {
                asked shouldBe false
                answer.shouldBeInstanceOf<BookSearchResponse>().facets.shouldBeNull()
            }
        }
    }
})
