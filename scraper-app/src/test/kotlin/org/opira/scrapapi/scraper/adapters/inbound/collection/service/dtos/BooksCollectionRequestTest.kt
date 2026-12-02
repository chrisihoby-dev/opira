package org.opira.scrapapi.scraper.adapters.inbound.collection.service.dtos

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import org.opira.book.application.ports.inbound.collection.CollectionTarget
import org.opira.book.domain.model.book.scraped.DataSource

private const val EXPECTED_DEFAULT_DELAY_MS = 1000L
private const val EXPECTED_CUSTOM_DELAY_MS = 2500L
private const val BELOW_MIN_DELAY_MS = 500L
private const val TEST_EXCESSIVE_CONCURRENCY = 5
private const val TEST_RESUME_EXCESSIVE_CONCURRENCY = 10
private const val EXPECTED_CLAMPED_CONCURRENCY = 2
private const val EXPECTED_DEFAULT_CONCURRENCY = 1
private const val NON_GOOGLE_DEFAULT_CONCURRENCY = 3
private const val NON_GOOGLE_DEFAULT_DELAY_MS = 0L
private const val NEGATIVE_CONCURRENCY = -5
private const val NEGATIVE_DELAY_MS = -500L
private const val EXPECTED_DOUBLE_ERROR_COUNT = 2

class BooksCollectionRequestTest : BehaviorSpec({
    Given("a BooksCollectionRequest for GOOGLE_BOOKS") {
        When("delayMs is null or 0") {
            Then("it should enforce a safe default delay of 1000ms") {
                val reqNullDelay = BooksCollectionRequest(
                    type = CollectionTypeDto.API,
                    dataSource = DataSourceDto.GOOGLE_BOOKS,
                    label = "subject",
                    query = "kotlin",
                    delayMs = null
                )
                val targetNull = reqNullDelay.toTarget("user1") as CollectionTarget.ApiCollection.LabelValueIndexedQuery
                targetNull.delayMs shouldBe EXPECTED_DEFAULT_DELAY_MS
                targetNull.dataSource shouldBe DataSource.GOOGLE_BOOKS

                val reqZeroDelay = BooksCollectionRequest(
                    type = CollectionTypeDto.API,
                    dataSource = DataSourceDto.GOOGLE_BOOKS,
                    label = "subject",
                    query = "kotlin",
                    delayMs = 0L
                )
                val targetZero = reqZeroDelay.toTarget("user1") as CollectionTarget.ApiCollection.LabelValueIndexedQuery
                targetZero.delayMs shouldBe EXPECTED_DEFAULT_DELAY_MS
            }
        }

        When("delayMs is below the safe minimum threshold") {
            Then("it should coerce delayMs to minimum 1000ms") {
                val req = BooksCollectionRequest(
                    type = CollectionTypeDto.API,
                    dataSource = DataSourceDto.GOOGLE_BOOKS,
                    label = "subject",
                    query = "kotlin",
                    delayMs = BELOW_MIN_DELAY_MS
                )
                val target = req.toTarget("user1") as CollectionTarget.ApiCollection.LabelValueIndexedQuery
                target.delayMs shouldBe EXPECTED_DEFAULT_DELAY_MS
            }
        }

        When("delayMs is above safe minimum") {
            Then("it should preserve the specified delayMs") {
                val req = BooksCollectionRequest(
                    type = CollectionTypeDto.API,
                    dataSource = DataSourceDto.GOOGLE_BOOKS,
                    label = "subject",
                    query = "kotlin",
                    delayMs = EXPECTED_CUSTOM_DELAY_MS
                )
                val target = req.toTarget("user1") as CollectionTarget.ApiCollection.LabelValueIndexedQuery
                target.delayMs shouldBe EXPECTED_CUSTOM_DELAY_MS
            }
        }

        When("concurrency is null") {
            Then("it should default concurrency to 1") {
                val req = BooksCollectionRequest(
                    type = CollectionTypeDto.API,
                    dataSource = DataSourceDto.GOOGLE_BOOKS,
                    label = "subject",
                    query = "kotlin",
                    concurrency = null
                )
                val target = req.toTarget("user1") as CollectionTarget.ApiCollection.LabelValueIndexedQuery
                target.concurrency shouldBe EXPECTED_DEFAULT_CONCURRENCY
            }
        }

        When("concurrency exceeds the safe maximum limit") {
            Then("it should clamp concurrency to 2") {
                val req = BooksCollectionRequest(
                    type = CollectionTypeDto.API,
                    dataSource = DataSourceDto.GOOGLE_BOOKS,
                    label = "subject",
                    query = "kotlin",
                    concurrency = TEST_EXCESSIVE_CONCURRENCY
                )
                val target = req.toTarget("user1") as CollectionTarget.ApiCollection.LabelValueIndexedQuery
                target.concurrency shouldBe EXPECTED_CLAMPED_CONCURRENCY
            }
        }

        When("validating request with a blank apiKey") {
            Then("it should produce a validation error") {
                val req = BooksCollectionRequest(
                    type = CollectionTypeDto.API,
                    dataSource = DataSourceDto.GOOGLE_BOOKS,
                    label = "subject",
                    query = "kotlin",
                    apiKey = "   "
                )
                val errors = req.validate()
                errors.size shouldBe 1
                errors[0] shouldBe "Google Books apiKey cannot be blank when provided"
            }
        }

        When("validating request with a null or valid apiKey") {
            Then("it should produce zero validation errors") {
                val reqNull = BooksCollectionRequest(
                    type = CollectionTypeDto.API,
                    dataSource = DataSourceDto.GOOGLE_BOOKS,
                    label = "subject",
                    query = "kotlin",
                    apiKey = null
                )
                reqNull.validate().isEmpty() shouldBe true

                val reqValid = BooksCollectionRequest(
                    type = CollectionTypeDto.API,
                    dataSource = DataSourceDto.GOOGLE_BOOKS,
                    label = "subject",
                    query = "kotlin",
                    apiKey = "testApiKey123"
                )
                reqValid.validate().isEmpty() shouldBe true
            }
        }

        When("validating request with a blank or null query") {
            Then("it should produce a validation error for missing query") {
                val reqNullQuery = BooksCollectionRequest(
                    type = CollectionTypeDto.API,
                    dataSource = DataSourceDto.GOOGLE_BOOKS,
                    label = "subject",
                    query = null
                )
                val errorsNull = reqNullQuery.validate()
                errorsNull.size shouldBe 1
                errorsNull[0] shouldBe "Google Books query cannot be blank"

                val reqBlankQuery = BooksCollectionRequest(
                    type = CollectionTypeDto.API,
                    dataSource = DataSourceDto.GOOGLE_BOOKS,
                    label = "subject",
                    query = "   "
                )
                val errorsBlank = reqBlankQuery.validate()
                errorsBlank.size shouldBe 1
                errorsBlank[0] shouldBe "Google Books query cannot be blank"
            }
        }

        When("validating request with both blank query and blank apiKey") {
            Then("it should accumulate multiple validation errors") {
                val reqBothInvalid = BooksCollectionRequest(
                    type = CollectionTypeDto.API,
                    dataSource = DataSourceDto.GOOGLE_BOOKS,
                    label = "subject",
                    query = "",
                    apiKey = "   "
                )
                val errors = reqBothInvalid.validate()
                errors.size shouldBe EXPECTED_DOUBLE_ERROR_COUNT
                errors shouldBe listOf(
                    "Google Books query cannot be blank",
                    "Google Books apiKey cannot be blank when provided"
                )
            }
        }

        When("concurrency and delayMs are negative") {
            Then("it should coerce negative values to safe minimums") {
                val req = BooksCollectionRequest(
                    type = CollectionTypeDto.API,
                    dataSource = DataSourceDto.GOOGLE_BOOKS,
                    label = "subject",
                    query = "kotlin",
                    concurrency = NEGATIVE_CONCURRENCY,
                    delayMs = NEGATIVE_DELAY_MS
                )
                val target = req.toTarget("user1") as CollectionTarget.ApiCollection.LabelValueIndexedQuery
                target.concurrency shouldBe EXPECTED_DEFAULT_CONCURRENCY
                target.delayMs shouldBe EXPECTED_DEFAULT_DELAY_MS
            }
        }
    }

    Given("a BooksCollectionRequest for non-Google data source") {
        When("toTarget is invoked for GUTENBERG") {
            Then("it should retain default scraping concurrency and delay") {
                val req = BooksCollectionRequest(
                    type = CollectionTypeDto.SCRAPE,
                    dataSource = DataSourceDto.BOOKS_TO_SCRAPE,
                    searchText = "kotlin"
                )
                val target = req.toTarget("user1") as CollectionTarget.WebScrape.SearchSession
                target.concurrency shouldBe NON_GOOGLE_DEFAULT_CONCURRENCY
                target.delayMs shouldBe NON_GOOGLE_DEFAULT_DELAY_MS
            }
        }
    }

    Given("a ResumeSessionRequest for Google Books") {
        When("forGoogleBooks is invoked with excessive concurrency and zero delay") {
            Then("it should sanitize concurrency and delayMs to safe guardrail values") {
                val resumeReq = ResumeSessionRequest(concurrency = TEST_RESUME_EXCESSIVE_CONCURRENCY, delayMs = 0L)
                val sanitized = resumeReq.forGoogleBooks()
                sanitized.concurrency shouldBe EXPECTED_CLAMPED_CONCURRENCY
                sanitized.delayMs shouldBe EXPECTED_DEFAULT_DELAY_MS
            }
        }

        When("forGoogleBooks is invoked with negative concurrency and negative delay") {
            Then("it should coerce negative values to safe guardrail minimums") {
                val resumeReq = ResumeSessionRequest(concurrency = NEGATIVE_CONCURRENCY, delayMs = NEGATIVE_DELAY_MS)
                val sanitized = resumeReq.forGoogleBooks()
                sanitized.concurrency shouldBe EXPECTED_DEFAULT_CONCURRENCY
                sanitized.delayMs shouldBe EXPECTED_DEFAULT_DELAY_MS
            }
        }
    }
})
