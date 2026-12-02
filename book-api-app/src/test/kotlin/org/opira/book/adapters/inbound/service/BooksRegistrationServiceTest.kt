package org.opira.book.adapters.inbound.service

import arrow.core.nonEmptyListOf
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.opira.book.application.ports.inbound.book.BooksValidationResult
import org.opira.book.application.ports.inbound.book.BooksValidationResult.ValidationFailure
import org.opira.book.application.ports.inbound.book.BooksValidationResult.ValidationSuccess
import org.opira.book.application.ports.inbound.book.BooksValidationStorageUseCase
import org.opira.book.application.ports.outbound.errorFixer.BookErrorsSaver
import org.opira.book.application.ports.outbound.errorFixer.ErroneousBookDetailsFetcher
import org.opira.book.domain.model.book.entity.BookEntity
import org.opira.book.domain.model.book.model.BookSource
import org.opira.book.domain.model.book.model.DefaultDomainBaseBookError
import org.opira.book.domain.model.book.model.DomainBaseBookErrorWithId
import org.opira.book.domain.model.book.model.ErroneousBookItem
import org.opira.book.domain.model.book.model.FieldOrigin
import org.opira.book.domain.model.book.model.FieldProvenance
import org.opira.book.domain.model.book.model.MissingField
import org.opira.book.domain.model.book.model.GenericExternalError
import org.opira.book.domain.model.book.model.PageParsingErrorItem
import org.opira.book.domain.model.book.model.ValidationFailedItem
import org.opira.book.domain.model.book.scraped.BookInfo
import org.opira.bookapi.application.adapters.inbound.book.service.BooksRegistrationService
import org.opira.bookapi.application.adapters.inbound.book.service.EXTERNAL_ERROR
import org.opira.bookapi.application.adapters.inbound.book.service.VALIDATION_ERROR
import org.opira.common.dtos.AiFixFieldOrigin
import org.opira.common.dtos.BookInfosRequest
import org.opira.common.dtos.BookResponse

class BooksRegistrationServiceTest : BehaviorSpec({

    lateinit var booksValidationStorageUseCase: BooksValidationStorageUseCase
    lateinit var bookErrorsSaver: BookErrorsSaver
    lateinit var service: BooksRegistrationService

    Given("a BooksRegistrationService with a mocked BooksValidationStorageUseCase") {
        val request = BookInfosRequest(
            id = "1",
            title = "Effective Kotlin",
            cover = "https://img/cover.jpg",
            categories = listOf("Programming", "Kotlin"),
            description = "A great book",
            isbn = "ISBN-123",
            authors = listOf("Marcin Moskala"),
            pageCount = 350,
            publishedYear = 2021,
            previewLink = "https://preview",
            price = 42.0f,
            publishedDate = "2021-01-01",
            language = "en",
        )

        val validBook = BookEntity(
            source = BookSource.Scrap,
            isbn = "ISBN-123",
            title = "Effective Kotlin",
            coverImage = "https://img/cover.jpg",
            description = "A great book",
            categories = listOf("Programming", "Kotlin"),
            price = 42.0f,
            id = "1",
            authors = listOf("Marcin Moskala")
        )

        var validationResult: BooksValidationResult = ValidationSuccess(listOf(validBook))
        booksValidationStorageUseCase = BooksValidationStorageUseCase { _, _, _ -> validationResult }
        bookErrorsSaver = BookErrorsSaver {}

        service = BooksRegistrationService(
            booksValidatorSaver = booksValidationStorageUseCase,
            bookErrorsSaver = bookErrorsSaver,
            erroneousBookDetailsFetcher = ErroneousBookDetailsFetcher { null },
        )

        When("validateBooks returns Right (success)") {
            validationResult = ValidationSuccess(listOf(validBook))
            Then("registerBook should return BookResponse.Success") {
                val result = service.registerBook(request)
                result.shouldBeInstanceOf<BookResponse.Success>()
            }
        }

        When("validateBooks returns only external errors (EncounteredExternalError)") {
            validationResult = ValidationFailure(
                nonEmptyListOf(
                    GenericExternalError("Timeout"),
                    GenericExternalError("Storage unavailable")
                )
            )
            Then("registerBook should return Failure with type EXTERNAL_ERROR and errors serialized via toString()") {
                val result = service.registerBook(request)
                result.shouldBeInstanceOf<BookResponse.Failure>().apply {
                    type shouldBe EXTERNAL_ERROR
                    errors.shouldContainExactly(listOf("Timeout", "Storage unavailable"))
                }
            }
        }

        When("validateBooks returns only validation errors (non-external)") {
            validationResult = ValidationFailure(
                nonEmptyListOf(
                    DomainBaseBookErrorWithId("3", "Isbn should be provided"),
                    DomainBaseBookErrorWithId("3", "Title should be provided"),
                    DomainBaseBookErrorWithId("3", "Cover Image should be provided"),
                    DomainBaseBookErrorWithId("3", "Description should be provided"),
                    DomainBaseBookErrorWithId("3", "Categories should be provided"),
                    DomainBaseBookErrorWithId("3", "Authors should be provided and not empty")
                )
            )

            Then("registerBook should return Failure with type VALIDATION_ERROR and errors serialized via toString()") {
                val result = service.registerBook(request)
                result.shouldBeInstanceOf<BookResponse.Failure>().apply {
                    type shouldBe VALIDATION_ERROR
                    errors.shouldContainExactly(
                        listOf(
                            "Isbn should be provided",
                            "Title should be provided",
                            "Cover Image should be provided",
                            "Description should be provided",
                            "Categories should be provided",
                            "Authors should be provided and not empty"
                        )
                    )
                }
            }
        }

        When("the UseCase raises an unknown BaseBookDomainError subclass") {
            validationResult = ValidationFailure(
                nonEmptyListOf(DefaultDomainBaseBookError("some internal message"))
            )

            Then("registerBook should return Failure with VALIDATION_ERROR and map it to 'Unknown error'") {
                val result = service.registerBook(request)
                result.shouldBeInstanceOf<BookResponse.Failure>().apply {
                    type shouldBe VALIDATION_ERROR
                    errors.shouldContainExactly(listOf("Unknown error"))
                }
            }
        }
    }

    Given("a registration for an id that was collected before") {
        val request = BookInfosRequest(
            id = "stored-1",
            title = "Fixed title",
            cover = "https://img/cover.jpg",
            categories = listOf("Fiction"),
            description = "Fixed description",
            isbn = "9780306406157",
            authors = listOf("An Author"),
            previewLink = "https://forged.example/preview",
            price = 10f,
        )
        var storedRecord: ErroneousBookItem? = null
        var registered: BookInfo? = null
        val service = BooksRegistrationService(
            booksValidatorSaver = BooksValidationStorageUseCase { infos, _, _ ->
                registered = infos.single()
                ValidationSuccess(emptyList())
            },
            bookErrorsSaver = BookErrorsSaver {},
            erroneousBookDetailsFetcher = ErroneousBookDetailsFetcher { storedRecord },
        )

        fun storedBook(source: String, detailUrl: String?, links: Map<String, String>? = null) = ValidationFailedItem(
            id = "stored-1",
            source = source,
            title = null,
            price = null,
            cover = null,
            description = null,
            isbn = null,
            authors = emptyList(),
            detailUrl = detailUrl,
            downloadLinks = links,
        )

        When("the stored record is a scraped book") {
            storedRecord = storedBook("SCRAP", "https://shop.example/p/1", mapOf("EPUB3" to "https://shop.example/1.epub"))
            service.registerBook(request)

            Then("the book is registered as scraped, with the stored page and download links and the edited fields") {
                registered.shouldBeInstanceOf<BookInfo.ScrapedBookInfo>().apply {
                    id shouldBe "stored-1"
                    detailUrl shouldBe "https://shop.example/p/1"
                    downloadLinks shouldBe mapOf("EPUB3" to "https://shop.example/1.epub")
                    title shouldBe "Fixed title"
                    isbn shouldBe "9780306406157"
                }
            }
        }

        When("the request carries an API-only field (a preview link) for a scraped record") {
            storedRecord = storedBook("SCRAP", "https://shop.example/p/1")
            service.registerBook(request)

            Then("it stays scraped: the client cannot choose the origin") {
                registered.shouldBeInstanceOf<BookInfo.ScrapedBookInfo>()
            }
        }

        When("the stored record is an API book") {
            storedRecord = storedBook("API", "https://catalog.example/volumes/1")
            service.registerBook(request)

            Then("the book stays an API book and keeps its stored page") {
                registered.shouldBeInstanceOf<BookInfo.ApiBookInfo>().apply {
                    detailUrl shouldBe "https://catalog.example/volumes/1"
                    previewLink shouldBe "https://forged.example/preview"
                }
            }
        }

        When("the stored record has no page address") {
            storedRecord = storedBook("SCRAP", "")
            service.registerBook(request)

            Then("the book has no page address, not an empty one") {
                registered.shouldBeInstanceOf<BookInfo.ScrapedBookInfo>().detailUrl shouldBe null
            }
        }

        When("the stored record is a page that failed to parse") {
            storedRecord = PageParsingErrorItem(
                id = "stored-1",
                source = "SCRAP",
                detailUrl = "https://shop.example/p/broken",
                errors = emptyList(),
            )
            service.registerBook(request)

            Then("the book is registered as scraped from that page") {
                registered.shouldBeInstanceOf<BookInfo.ScrapedBookInfo>().apply {
                    detailUrl shouldBe "https://shop.example/p/broken"
                    downloadLinks shouldBe null
                }
            }
        }

        When("the stored links are relative, as an older parser left them") {
            storedRecord = storedBook(
                "SCRAP",
                "https://www.gutenberg.org/ebooks/8310",
                mapOf(
                    "EPUB3" to "/ebooks/8310.epub3.images",
                    "Protocol relative" to "//www.gutenberg.org/cache/epub/8310/pg8310.txt",
                    "Already absolute" to "https://example.org/8310.mobi",
                    "Not a web link" to "javascript:alert(1)",
                ),
            )
            service.registerBook(request)

            Then("they are resolved against the page, and a link that is still not http(s) is left for validation to reject") {
                registered.shouldBeInstanceOf<BookInfo.ScrapedBookInfo>().downloadLinks shouldBe mapOf(
                    "EPUB3" to "https://www.gutenberg.org/ebooks/8310.epub3.images",
                    "Protocol relative" to "https://www.gutenberg.org/cache/epub/8310/pg8310.txt",
                    "Already absolute" to "https://example.org/8310.mobi",
                    "Not a web link" to "javascript:alert(1)",
                )
            }
        }

        When("the stored links are relative and the record has no page address") {
            storedRecord = storedBook("SCRAP", "", mapOf("EPUB3" to "/ebooks/8310.epub3.images"))
            service.registerBook(request)

            Then("they are left as they are, since there is nothing to resolve them against") {
                registered.shouldBeInstanceOf<BookInfo.ScrapedBookInfo>().downloadLinks shouldBe
                    mapOf("EPUB3" to "/ebooks/8310.epub3.images")
            }
        }

        When("there is no stored record (a manual add)") {
            storedRecord = null
            service.registerBook(request)

            Then("the book is an API book without a page, as before") {
                registered.shouldBeInstanceOf<BookInfo.ApiBookInfo>().detailUrl shouldBe null
            }
        }
    }

    Given("a registration where the admin says which values a catalog or a model supplied") {
        var registered: BookInfo? = null
        val service = BooksRegistrationService(
            booksValidatorSaver = BooksValidationStorageUseCase { infos, _, _ ->
                registered = infos.single()
                ValidationSuccess(emptyList())
            },
            bookErrorsSaver = BookErrorsSaver {},
            erroneousBookDetailsFetcher = ErroneousBookDetailsFetcher { null },
        )
        val request = BookInfosRequest(
            id = "fixed-1",
            title = "A Title",
            cover = "https://img/cover.jpg",
            description = "A description written by a model.",
            isbn = "9780306406157",
            authors = listOf("An Author"),
            categories = emptyList(),
            fieldOrigins = mapOf("description" to AiFixFieldOrigin.AI, "cover" to AiFixFieldOrigin.LOOKUP),
            fieldSources = mapOf("description" to "AI (acme/model)", "cover" to "Opira catalog (b1)"),
        )

        When("the book is registered") {
            service.registerBook(request)

            Then("the book carries where each supplied value came from, and nothing for the fields not listed") {
                registered.shouldNotBeNull().provenance shouldBe mapOf(
                    MissingField.DESCRIPTION to FieldProvenance(FieldOrigin.AI, "AI (acme/model)"),
                    MissingField.COVER to FieldProvenance(FieldOrigin.LOOKUP, "Opira catalog (b1)"),
                )
            }
        }

        When("an origin names an unknown field, a field with no value, or a source that is far too long") {
            service.registerBook(
                request.copy(
                    isbn = "",
                    fieldOrigins = mapOf("price" to AiFixFieldOrigin.AI, "isbn" to AiFixFieldOrigin.LOOKUP, "title" to AiFixFieldOrigin.LOOKUP),
                    fieldSources = mapOf("title" to "x".repeat(MAX_SOURCE_CHARS)),
                ),
            )

            Then("only the real field with a value is kept, with its source cut to a sane length") {
                val provenance = registered.shouldNotBeNull().provenance
                provenance.keys shouldBe setOf(MissingField.TITLE)
                provenance.getValue(MissingField.TITLE).source shouldBe "x".repeat(SOURCE_CUT)
            }
        }

        When("the admin edited the text, so the page sends no origin for it") {
            service.registerBook(request.copy(fieldOrigins = emptyMap(), fieldSources = emptyMap()))

            Then("the book is stored as written by a person") {
                registered.shouldNotBeNull().provenance shouldBe emptyMap()
            }
        }
    }
})

private const val MAX_SOURCE_CHARS = 1000
private const val SOURCE_CUT = 200

