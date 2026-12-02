package org.opira.book.domain.model.book.entity


import arrow.core.nonEmptyListOf
import arrow.core.raise.ExperimentalRaiseAccumulateApi
import arrow.core.raise.accumulate
import arrow.core.raise.either
import io.kotest.assertions.arrow.core.shouldBeLeft
import io.kotest.assertions.arrow.core.shouldBeRight
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import org.opira.book.domain.model.book.model.BookSource
import org.opira.book.domain.model.book.model.DomainBaseBookErrorWithId
import org.opira.book.domain.model.book.scraped.BookInfo

@OptIn(ExperimentalRaiseAccumulateApi::class)
class BookEntityTest : BehaviorSpec({


    // Tests for createWithId function
    Given("a valid ScrapedBook object for createWithId") {
        val bookInfo = BookInfo.ScrapedBookInfo(
            isbn = "1234567890",
            title = "A Great Book",
            cover = "https://example.com/cover.jpg",
            description = "An amazing tale of adventure.",
            category = "Fiction, Adventure",
            price = "19.99",
            id = "1",
            authors = listOf("An unknown author")
        )

        When("createWithId is called with the valid ScrapedBook") {

            val result = either {
                accumulate {

                    createBookEntityFromCollectedBook(bookInfo)

                }
            }

            Then("it should return a valid BookEntity object") {
                result.onRight { bookEntity ->
                    val actualBook = BookEntity(
                        isbn = "1234567890",
                        title = "A Great Book",
                        coverImage = "https://example.com/cover.jpg",
                        description = "An amazing tale of adventure.",
                        categories = listOf("Fiction", "Adventure"),
                        price = 19.99f,
                        id = "1",
                        authors = listOf("An unknown author"),
                        source = BookSource.Scrap
                    )
                    bookEntity.isbn shouldBe actualBook.isbn
                    bookEntity.title shouldBe actualBook.title
                    bookEntity.coverImage shouldBe actualBook.coverImage
                    bookEntity.description shouldBe actualBook.description
                    bookEntity.price shouldBe actualBook.price
                    bookEntity.id shouldBe actualBook.id
                    bookEntity.authors shouldBe actualBook.authors
                    bookEntity.categories shouldBe listOf("Fiction", "Adventure")
                    bookEntity.source shouldBe BookSource.Scrap
                }
                result.shouldBeRight()
            }
        }
    }

    Given("a ScrapedBook with missing ISBN for createBookEntityFromCollectedBook") {
        val bookInfo = BookInfo.ScrapedBookInfo(
            isbn = null,
            title = "A Great Book",
            cover = "https://example.com/cover.jpg",
            description = "An amazing tale of adventure.",
            category = "Fiction, Adventure",
            price = "19.99",
            id = "1"
        )

        When("createBookEntityFromCollectedBook is called") {
            val result = either {
                accumulate {
                    createBookEntityFromCollectedBook(bookInfo)
                }
            }

            Then("it should return an error for missing ISBN") {
                result.onLeft { error ->
                    error shouldBe nonEmptyListOf(
                        DomainBaseBookErrorWithId(
                            id = "1",
                            message = "Isbn should be provided"
                        )
                    )
                }
                result.shouldBeLeft()
            }
        }
    }

    Given("a ScrapedBook with missing title for createBookEntityFromCollectedBook") {
        val bookInfo = BookInfo.ScrapedBookInfo(
            isbn = "1234567890",
            title = null,
            cover = "https://example.com/cover.jpg",
            description = "An amazing tale of adventure.",
            category = "Fiction, Adventure",
            price = "19.99",
            id = "1"
        )

        When("createBookEntityFromCollectedBook is called") {
            val result = either {
                accumulate {
                    createBookEntityFromCollectedBook(bookInfo)
                }
            }
            Then("it should return an error for missing title") {
                result.onLeft { error ->
                    error shouldBe nonEmptyListOf(
                        DomainBaseBookErrorWithId(
                            id = "1",
                            message = "Title should be provided"
                        )
                    )
                }
                result.shouldBeLeft()
            }
        }
    }

    Given("a ScrapedBook with missing cover image for createBookEntityFromCollectedBook") {
        val bookInfo = BookInfo.ScrapedBookInfo(
            isbn = "1234567890",
            title = "A Great Book",
            cover = null,
            description = "An amazing tale of adventure.",
            category = "Fiction, Adventure",
            price = "19.99",
            id = "1"
        )

        When("createBookEntityFromCollectedBook is called") {
            val result = either {
                accumulate {
                    createBookEntityFromCollectedBook(bookInfo)
                }
            }

            Then("it should return an error for missing cover image") {
                result.onLeft { error ->
                    error shouldBe nonEmptyListOf(
                        DomainBaseBookErrorWithId(
                            id = "1",
                            message = "Cover Image should be provided"
                        )
                    )
                }
                result.shouldBeLeft()
            }
        }
    }

    Given("a ScrapedBook with missing description for createBookEntityFromCollectedBook") {
        val bookInfo = BookInfo.ScrapedBookInfo(
            isbn = "1234567890",
            title = "A Great Book",
            cover = "https://example.com/cover.jpg",
            description = null,
            category = "Fiction, Adventure",
            price = "19.99",
            id = "1"
        )

        When("createBookEntityFromCollectedBook is called") {
            val result = either {
                accumulate {
                    createBookEntityFromCollectedBook(bookInfo)
                }
            }

            Then("it should return an error for missing description") {
                result.onLeft { error ->
                    error shouldBe nonEmptyListOf(
                        DomainBaseBookErrorWithId(
                            id = "1",
                            message = "Description should be provided"
                        )
                    )
                }
                result.shouldBeLeft()
            }
        }
    }

    Given("a ScrapedBook with missing category for createBookEntityFromCollectedBook") {
        val bookInfo = BookInfo.ScrapedBookInfo(
            isbn = "1234567890",
            title = "A Great Book",
            cover = "https://example.com/cover.jpg",
            description = "An amazing tale of adventure.",
            category = null,
            price = "19.99",
            id = "1"
        )

        When("createBookEntityFromCollectedBook is called") {
            val result = either {
                accumulate {
                    createBookEntityFromCollectedBook(bookInfo)
                }
            }

            Then("it should successfully create the book entity with empty categories") {
                result.isRight() shouldBe true
                result.getOrNull()?.categories?.isEmpty() shouldBe true
            }
        }
    }

    Given("a ScrapedBook with an invalid price for createBookEntityFromCollectedBook") {
        val bookInfo = BookInfo.ScrapedBookInfo(
            isbn = "1234567890",
            title = "A Great Book",
            cover = "https://example.com/cover.jpg",
            description = "An amazing tale of adventure.",
            category = "Fiction, Adventure",
            price = "-5.99",
            id = "1"
        )

        When("createBookEntityFromCollectedBook is called") {
            val result = either {
                accumulate {
                    createBookEntityFromCollectedBook(bookInfo)
                }
            }

            Then("it should return an error for invalid price") {
                result.onLeft { error ->
                    error shouldBe nonEmptyListOf(
                        DomainBaseBookErrorWithId(
                            id = "1",
                            message = "Price should be positive (-5.99)"
                        )
                    )
                }
                result.shouldBeLeft()
            }
        }
    }

    Given("a ScrapedBook with all fields null or empty for createBookEntityFromCollectedBook") {
        val bookInfo = BookInfo.ScrapedBookInfo(
            isbn = null,
            title = "",
            cover = null,
            description = "",
            category = null,
            price = null,
            id = "1"
        )

        When("createBookEntityFromCollectedBook is called") {
            val result = either {
                accumulate {
                    createBookEntityFromCollectedBook(bookInfo)
                }
            }

            Then("it should return errors for all missing fields except category") {
                result.onLeft { errors ->
                    errors shouldBe nonEmptyListOf(
                        DomainBaseBookErrorWithId(id = "1", message = "Isbn should be provided"),
                        DomainBaseBookErrorWithId(id = "1", message = "Title should be provided"),
                        DomainBaseBookErrorWithId(id = "1", message = "Cover Image should be provided"),
                        DomainBaseBookErrorWithId(id = "1", message = "Description should be provided")
                    )
                }
                result.shouldBeLeft()
            }
        }
    }
    Given("a ScrapedBook with null authors when authors are required for createBookEntityFromCollectedBook") {
        val bookInfo = BookInfo.ScrapedBookInfo(
            isbn = "1234567890",
            title = "A Great Book",
            cover = "https://example.com/cover.jpg",
            description = "An amazing tale of adventure.",
            category = "Fiction, Adventure",
            price = "19.99",
            id = "1",
            authors = null
        )

        When("createBookEntityFromCollectedBook is called with requiresAuthors=true") {
            val result = either {
                accumulate {
                    createBookEntityFromCollectedBook(bookInfo, true)
                }
            }

            Then("it should return an error for missing authors") {
                result.onLeft { error ->
                    error shouldBe nonEmptyListOf(
                        DomainBaseBookErrorWithId(id = "1", message = "Authors should be provided and not empty")
                    )
                }
                result.shouldBeLeft()
            }
        }
    }

    Given("a ScrapedBook with blank author when authors are required for createBookEntityFromCollectedBook") {
        val bookInfo = BookInfo.ScrapedBookInfo(
            isbn = "1234567890",
            title = "A Great Book",
            cover = "https://example.com/cover.jpg",
            description = "An amazing tale of adventure.",
            category = "Fiction, Adventure",
            price = "19.99",
            id = "1",
            authors = listOf("")
        )

        When("createBookEntityFromCollectedBook is called with requiresAuthors=true") {
            val result = either {
                accumulate {
                    createBookEntityFromCollectedBook(bookInfo, true)
                }
            }

            Then("it should return an error for empty authors list") {
                result.onLeft { error ->
                    error shouldBe nonEmptyListOf(
                        DomainBaseBookErrorWithId(id = "1", message = "Authors should be provided and not empty")
                    )
                }
                result.shouldBeLeft()
            }
        }
    }
})
