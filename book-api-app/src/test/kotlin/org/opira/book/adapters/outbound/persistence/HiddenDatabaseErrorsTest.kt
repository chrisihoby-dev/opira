package org.opira.book.adapters.outbound.persistence

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import org.opira.book.domain.model.book.entity.BookEntity
import org.opira.book.domain.model.book.model.BookSearchQuery
import org.opira.book.domain.model.book.model.BookSource
import org.opira.book.domain.model.book.model.GenericExternalError
import org.opira.book.domain.model.book.response.BooksOperationResponse
import org.opira.bookapi.application.adapters.outbound.persistence.MongoCollectedBookRepository
import org.opira.bookapi.application.adapters.outbound.persistence.MongoUserFinder
import org.opira.bookapi.application.adapters.outbound.persistence.MongoValidatedBookRepository
import org.opira.bookapi.infrastructure.config.createMongoClient
import org.opira.user.domain.core.UserSearchError

/** Nobody listens there, and the driver's error names the address. */
private const val NO_DATABASE = "mongodb://127.0.0.1:1/?serverSelectionTimeoutMS=200"

private val A_BOOK = BookEntity(
    id = "1",
    isbn = "9780306406157",
    title = "A book",
    coverImage = "https://books.example.org/cover.jpg",
    description = "A description",
    authors = listOf("Ann Author"),
    source = BookSource.Scrap,
)

class HiddenDatabaseErrorsTest : BehaviorSpec({

    Given("a database that cannot be reached") {
        val client = createMongoClient(NO_DATABASE)
        val database = client.getDatabase("books-db")
        afterSpec { client.close() }
        val query = BookSearchQuery(searchTerm = "kotlin", page = 0, pageSize = 5)

        When("books, erroneous books or users are searched") {
            val books = MongoValidatedBookRepository(database).findBooksBySearchTerm(query)
            val erroneous = MongoCollectedBookRepository(database).findErroneousBooks(query)
            val users = MongoUserFinder(database)("reader", 0, 5)

            Then("the answers say that the search failed, and nothing about the server") {
                books shouldBe GenericExternalError("Infra error")
                erroneous shouldBe GenericExternalError("Infra error")
                users shouldBe UserSearchError("Failed to search users from database")
            }
        }

        When("a book is saved") {
            val answer = MongoValidatedBookRepository(database).saveBooks(listOf(A_BOOK))

            Then("the answer says that it was not saved, and nothing about the server") {
                answer shouldBe BooksOperationResponse.Failure("The books could not be saved. Try again later.")
            }
        }
    }
})
