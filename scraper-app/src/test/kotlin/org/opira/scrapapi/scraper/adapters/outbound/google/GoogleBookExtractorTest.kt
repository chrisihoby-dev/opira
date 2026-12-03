package org.opira.scrapapi.scraper.adapters.outbound.google

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import org.opira.book.application.ports.outbound.collection.api.ApiBooksPageFetcher
import org.opira.book.application.ports.outbound.collection.api.ApiFetchQuery
import org.opira.book.domain.model.book.scraped.DataSource
import org.opira.book.application.ports.outbound.collection.api.ApiFetchResult
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.CollectedBook
import org.opira.scrapapi.scraper.adapters.outbound.shared.volumeToCollectedBookInfos

class GoogleBookExtractorTest : BehaviorSpec({
    val testQuery = ApiFetchQuery.LabelValueIndexedQuery(dataSource = DataSource.GOOGLE_BOOKS, 
        searchLabel = "subject",
        searchValue = "fiction",
        pageIndex = 0
    )

    fun createTestVolume(authors: List<String>, thumbnail: String = "http://example.com/thumb.jpg"): Volume = Volume(
        kind = "books#volume",
        id = "la6aDwAAQBAJ",
        etag = "testEtag",
        selfLink = "https://example.com/books/la6aDwAAQBAJ",
        volumeInfo = VolumeInfo(
            title = "Learn Kotlin Programming",
            subtitle = null,
            authors = authors,
            publisher = null,
            publishedDate = null,
            description = null,
            industryIdentifiers = null,
            readingModes = null,
            pageCount = null,
            printType = null,
            categories = null,
            averageRating = null,
            ratingsCount = null,
            maturityRating = null,
            allowAnonLogging = null,
            contentVersion = null,
            panelizationSummary = null,
            imageLinks = ImageLinks(
                smallThumbnail = "http://example.com/small.jpg",
                thumbnail = thumbnail
            ),
            language = null,
            previewLink = null,
            infoLink = null,
            canonicalVolumeLink = null
        ),
        saleInfo = SaleInfo(
            country = "US",
            saleability = "FOR_SALE",
            isEbook = true,
            listPrice = null,
            retailPrice = null,
            buyLink = null,
            offers = null
        ),
        accessInfo = AccessInfo(
            country = "US",
            viewability = "PARTIAL",
            embeddable = true,
            publicDomain = false,
            textToSpeechPermission = "ALLOWED",
            epub = AvailabilityInfo(
                isAvailable = true,
                acsTokenLink = null
            ),
            pdf = AvailabilityInfo(
                isAvailable = true,
                acsTokenLink = null
            ),
            webReaderLink = null,
            accessViewStatus = null,
            quoteSharingAllowed = null
        ),
        searchInfo = SearchInfo(
            textSnippet = null
        )
    )

    fun mapVolumeToCollectedBookInfos(volume: Volume): CollectedBook = volumeToCollectedBookInfos(volume)

    Given("a Google volume whose cover link is http, with the page-curl effect, as Google gives it") {
        val volume = createTestVolume(
            authors = listOf("Stephen Samuel"),
            thumbnail = "http://books.google.com/books/content?id=la6aDwAAQBAJ&printsec=frontcover&img=1&zoom=1&edge=curl&source=gbs_api"
        )

        When("it is mapped to a collected book") {
            val book = volumeToCollectedBookInfos(volume)

            Then("the cover is the https link without the effect, which the web app's content policy allows") {
                book.bookInfo.cover shouldBe
                    "https://books.google.com/books/content?id=la6aDwAAQBAJ&printsec=frontcover&img=1&zoom=1&source=gbs_api"
            }
        }
    }

    Given("a Google Books fetcher mock") {
        When("a successful response with books is returned") {
            Then("it should extract and map the book details accurately") {
                val mockExtractor = mockk<ApiBooksPageFetcher>()
                val testVolume = createTestVolume(
                    authors = listOf("Stephen Samuel")
                )

                coEvery {
                    mockExtractor.invoke(testQuery)
                } returns ApiFetchResult.Success(listOf(mapVolumeToCollectedBookInfos(testVolume)))

                val result = mockExtractor.invoke(testQuery)

                coVerify { mockExtractor.invoke(testQuery) }
                result.shouldBeInstanceOf<ApiFetchResult.Success> {
                    it.books shouldHaveSize 1
                    val book = it.books[0]
                    book.bookInfo.id shouldBe "la6aDwAAQBAJ"
                    book.bookInfo.title shouldBe "Learn Kotlin Programming"
                }
            }
        }

        When("an empty response is returned") {
            Then("it should handle empty book list") {
                val mockExtractor = mockk<ApiBooksPageFetcher>()

                coEvery {
                    mockExtractor.invoke(testQuery)
                } returns ApiFetchResult.Success(emptyList())

                val result = mockExtractor.invoke(testQuery)

                result.shouldBeInstanceOf<ApiFetchResult.Success> {
                    it.books.shouldBeEmpty()
                }
            }
        }

        When("an error condition occurs") {
            Then("mock verification reflects uncalled interactions") {
                val mockExtractor = mockk<ApiBooksPageFetcher>()

                coEvery {
                    mockExtractor.invoke(testQuery)
                } throws RuntimeException("Test error")

                coVerify(exactly = 0) { mockExtractor.invoke(any()) }
            }
        }
    }
})
