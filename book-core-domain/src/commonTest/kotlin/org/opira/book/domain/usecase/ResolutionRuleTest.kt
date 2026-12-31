package org.opira.book.domain.usecase

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlin.coroutines.cancellation.CancellationException
import org.opira.book.application.ports.inbound.book.BooksValidationResult
import org.opira.book.application.ports.inbound.book.BooksValidationResult.PartialValidationSuccess
import org.opira.book.application.ports.inbound.book.BooksValidationResult.ValidationFailure
import org.opira.book.application.ports.inbound.book.BooksValidationUseCase
import org.opira.book.application.ports.outbound.book.BookEntitiesSaver
import org.opira.book.application.ports.outbound.book.ResolvedRecordsPurger
import org.opira.book.application.ports.outbound.book.ValidBookIsbnLookup
import org.opira.book.application.ports.outbound.errorFixer.BookErrorsSaver
import org.opira.book.application.usecase.book.saveAndValidateBooks
import org.opira.book.application.usecase.book.validateBooks
import org.opira.book.application.usecase.utils.buildProcessReportModel
import org.opira.book.domain.model.book.model.BaseBookDomainError
import org.opira.book.domain.model.book.model.DomainBaseBookErrorWithId
import org.opira.book.domain.model.book.model.GenericExternalError
import org.opira.book.domain.model.book.response.BooksOperationResponse
import org.opira.book.domain.model.book.scraped.BookInfo

private fun page(id: String, isbn: String? = "ISBN-$id", title: String? = "Title $id") = BookInfo.ScrapedBookInfo(
    id = id,
    isbn = isbn,
    title = title,
    cover = "https://example.com/$id.jpg",
    description = "Description $id",
    category = "Fiction",
    price = "10.00",
    authors = listOf("Author"),
)

/** One run of the use case with in-memory ports that record what happened and in which order. */
private class Run(
    private val saveResponse: BooksOperationResponse = BooksOperationResponse.Success,
    private val storedIsbns: Set<String> = emptySet(),
    private val purgeBehavior: suspend () -> Unit = {},
    private val lookupBehavior: suspend () -> Unit = {},
) {
    val events = mutableListOf<String>()
    var purgedIds: List<String>? = null
    var askedIsbns: Set<String>? = null
    var storedErrors: List<BaseBookDomainError> = emptyList()

    /** Ids of the books that got a failure row. */
    val failedIds: List<String> get() = storedErrors.filterIsInstance<DomainBaseBookErrorWithId>().map { it.id }.distinct()

    suspend fun execute(vararg infos: BookInfo): BooksValidationResult = saveAndValidateBooks(
        validateBooks = BooksValidationUseCase { books, authorsRequired -> validateBooks(books, authorsRequired) },
        bookEntitiesSaver = BookEntitiesSaver {
            events += "save"
            saveResponse
        },
        purgeResolvedRecords = ResolvedRecordsPurger { ids ->
            events += "purge"
            purgedIds = ids
            purgeBehavior()
        },
        validBookIsbns = ValidBookIsbnLookup { isbns ->
            events += "lookup"
            askedIsbns = isbns
            lookupBehavior()
            isbns.intersect(storedIsbns)
        },
        bookInfos = infos.toList(),
        authorsRequired = true,
        bookErrorsSaver = BookErrorsSaver { errors ->
            events += "errors"
            storedErrors = errors.all
        },
    )
}

class ResolutionRuleTest : BehaviorSpec({
    Given("books that are saved without a database error") {
        When("every book is valid") {
            val run = Run()
            val result = run.execute(page("1"), page("2"))

            Then("their failure rows and raw records are purged after the save, and no error is stored") {
                result.shouldBeInstanceOf<BooksValidationResult.ValidationSuccess>()
                run.purgedIds shouldBe listOf("1", "2")
                run.events shouldContainExactly listOf("save", "purge")
            }
        }

        When("one book is valid and one fails validation") {
            val run = Run()
            val result = run.execute(page("1"), page("2", title = null))

            Then("only the saved book is purged, and the failing one keeps its failure") {
                result.shouldBeInstanceOf<PartialValidationSuccess>()
                run.purgedIds shouldBe listOf("1")
                run.failedIds shouldBe listOf("2")
            }
        }
    }

    Given("books whose save fails") {
        When("the database refuses the save") {
            val run = Run(saveResponse = BooksOperationResponse.Failure("down"))
            val result = run.execute(page("1"), page("2", title = null))

            Then("nothing is purged, and only the invalid book gets a failure row: a failed save would name no book") {
                result.shouldBeInstanceOf<ValidationFailure>().errors.filterIsInstance<GenericExternalError>().size shouldBe 1
                run.purgedIds.shouldBeNull()
                run.failedIds shouldBe listOf("2")
                run.storedErrors.size shouldBe 1
            }
        }
    }

    Given("a book that fails validation while its ISBN is already stored on a valid book") {
        When("the spelling is the same") {
            val run = Run(storedIsbns = setOf("ISBN-1"))
            val result = run.execute(page("1", title = null))

            Then("no failure is stored and its raw record is purged, but the result still reports the failure") {
                run.storedErrors.shouldBeEmpty()
                run.events shouldContainExactly listOf("lookup", "purge")
                run.purgedIds shouldBe listOf("1")
                result.shouldBeInstanceOf<ValidationFailure>()
            }

            Then("the run's report is the same as when nothing is stored") {
                val withoutStored = Run().execute(page("1", title = null))
                buildProcessReportModel(result, readCount = 1) shouldBe buildProcessReportModel(withoutStored, readCount = 1)
            }
        }

        When("the stored ISBN is the ISBN-13 form of the ISBN-10 on the record") {
            val run = Run(storedIsbns = setOf("9780306406157"))
            run.execute(page("1", isbn = "0-306-40615-2", title = null))

            Then("it is recognized as the same edition") {
                run.storedErrors.shouldBeEmpty()
                run.purgedIds shouldBe listOf("1")
            }
        }

        When("the stored ISBN is the ISBN-10 form of the ISBN-13 on the record") {
            val run = Run(storedIsbns = setOf("0306406152"))
            run.execute(page("1", isbn = "9780306406157", title = null))

            Then("it is recognized as the same edition too") {
                run.storedErrors.shouldBeEmpty()
                run.purgedIds shouldBe listOf("1")
            }
        }

        When("another record of the same batch with the same ISBN is valid") {
            val run = Run(storedIsbns = setOf("SAME"))
            run.execute(page("1", isbn = "SAME"), page("2", isbn = "SAME", title = null))

            Then("the failing one is dropped as well, since the lookup runs after the save") {
                run.storedErrors.shouldBeEmpty()
                run.purgedIds shouldBe listOf("1", "2")
            }
        }
    }

    Given("a book that fails validation with an ISBN that is not stored") {
        When("the batch is processed") {
            val run = Run(storedIsbns = setOf("OTHER"))
            run.execute(page("1", title = null))

            Then("its failure is stored and nothing is purged") {
                run.failedIds shouldBe listOf("1")
                run.purgedIds.shouldBeNull()
            }
        }
    }

    Given("a book that fails validation without an ISBN") {
        When("the batch is processed") {
            val run = Run(storedIsbns = setOf(""))
            run.execute(page("1", isbn = "  "))

            Then("the ISBN lookup is not called and the failure is stored") {
                run.askedIsbns.shouldBeNull()
                run.failedIds shouldBe listOf("1")
            }
        }
    }

    Given("one page that appears twice in the batch, once valid and once not") {
        When("the valid one is saved") {
            val run = Run()
            run.execute(page("same"), page("same", title = null))

            Then("no failure row is written for it after the purge") {
                run.purgedIds shouldBe listOf("same")
                run.storedErrors.shouldBeEmpty()
            }
        }
    }

    Given("an ISBN lookup that fails") {
        When("a book fails validation") {
            val run = Run(lookupBehavior = { error("lookup down") })
            val result = run.execute(page("1", title = null))

            Then("the book is treated as not resolved: its failure is stored and the result is unchanged") {
                result.shouldBeInstanceOf<ValidationFailure>()
                run.failedIds shouldBe listOf("1")
            }
        }

        When("the lookup is cancelled") {
            val run = Run(lookupBehavior = { throw CancellationException("cancelled") })

            Then("the cancellation is not swallowed") {
                shouldThrow<CancellationException> { run.execute(page("1", title = null)) }
            }
        }
    }

    Given("a purger that fails") {
        When("a valid book is saved and a failing one is stored") {
            val run = Run(purgeBehavior = { error("purge down") })
            val result = run.execute(page("1"), page("2", title = null))

            Then("the result and the stored failures are the same as with a working purger") {
                val reference = Run().execute(page("1"), page("2", title = null))
                result shouldBe reference
                run.failedIds shouldBe listOf("2")
            }
        }

        When("the purge is cancelled") {
            val run = Run(purgeBehavior = { throw CancellationException("cancelled") })

            Then("the cancellation is not swallowed") {
                shouldThrow<CancellationException> { run.execute(page("1")) }
            }
        }
    }
})
