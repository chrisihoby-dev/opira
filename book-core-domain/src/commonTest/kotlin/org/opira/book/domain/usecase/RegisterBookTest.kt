package org.opira.book.domain.usecase

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlin.coroutines.cancellation.CancellationException
import org.opira.book.application.ports.inbound.book.BooksValidationResult
import org.opira.book.application.ports.inbound.book.BooksValidationResult.ValidationFailure
import org.opira.book.application.ports.inbound.book.BooksValidationResult.ValidationSuccess
import org.opira.book.application.ports.inbound.book.BooksValidationUseCase
import org.opira.book.application.ports.outbound.book.BookEntitiesSaver
import org.opira.book.application.ports.outbound.book.ResolvedRecordsPurger
import org.opira.book.application.usecase.book.registerBook
import org.opira.book.application.usecase.book.validateBooks
import org.opira.book.domain.model.book.model.DomainBaseBookErrorWithId
import org.opira.book.domain.model.book.model.GenericExternalError
import org.opira.book.domain.model.book.response.BooksOperationResponse
import org.opira.book.domain.model.book.scraped.BookInfo

private fun edited(title: String? = "A title", authors: List<String> = listOf("An Author")) = BookInfo.ScrapedBookInfo(
    id = "edited-1",
    isbn = "9780306406157",
    title = title,
    cover = "https://example.com/cover.jpg",
    description = "A description",
    category = "Fiction",
    price = "10.00",
    authors = authors,
)

/** One registration with in-memory ports that record what was written, in order. */
private class Registration(
    private val saveResponse: BooksOperationResponse = BooksOperationResponse.Success,
    private val purgeBehavior: suspend () -> Unit = {},
) {
    val writes = mutableListOf<String>()

    suspend fun execute(bookInfo: BookInfo): BooksValidationResult = registerBook(
        validateBooks = BooksValidationUseCase { books, authorsRequired -> validateBooks(books, authorsRequired) },
        bookEntitiesSaver = BookEntitiesSaver { books ->
            writes += "save ${books.map { it.id }}"
            saveResponse
        },
        purgeResolvedRecords = ResolvedRecordsPurger { ids ->
            writes += "purge $ids"
            purgeBehavior()
        },
        bookInfo = bookInfo,
    )
}

class RegisterBookTest : BehaviorSpec({
    Given("a book an admin edited") {
        When("it is valid") {
            val registration = Registration()
            val result = registration.execute(edited())

            Then("it is saved, and only then its failure row and raw record are purged") {
                result.shouldBeInstanceOf<ValidationSuccess>().books.map { it.id } shouldBe listOf("edited-1")
                registration.writes shouldContainExactly listOf("save [edited-1]", "purge [edited-1]")
            }
        }

        When("it is refused") {
            val registration = Registration()
            val result = registration.execute(edited(title = null))

            Then("the admin gets the error, and nothing is written or purged") {
                result.shouldBeInstanceOf<ValidationFailure>().errors.toList() shouldBe
                    listOf(DomainBaseBookErrorWithId("edited-1", "Title should be provided"))
                registration.writes.shouldBeEmpty()
            }
        }

        When("it has no author") {
            val registration = Registration()
            val result = registration.execute(edited(authors = emptyList()))

            Then("it is refused: an edited book always needs one") {
                result.shouldBeInstanceOf<ValidationFailure>()
                registration.writes.shouldBeEmpty()
            }
        }

        When("the database refuses the save") {
            val registration = Registration(saveResponse = BooksOperationResponse.Failure("down"))
            val result = registration.execute(edited())

            Then("the error comes back and nothing is purged, so the admin can try again") {
                result.shouldBeInstanceOf<ValidationFailure>().errors.toList().single().shouldBeInstanceOf<GenericExternalError>()
                registration.writes shouldContainExactly listOf("save [edited-1]")
            }
        }

        When("it is saved but the purge fails") {
            val result = Registration(purgeBehavior = { error("purge down") }).execute(edited())

            Then("the registration still succeeds: a leftover is harmless") {
                result.shouldBeInstanceOf<ValidationSuccess>()
            }
        }

        When("the purge is cancelled") {
            val registration = Registration(purgeBehavior = { throw CancellationException("cancelled") })

            Then("the cancellation is not swallowed") {
                shouldThrow<CancellationException> { registration.execute(edited()) }
            }
        }
    }
})
