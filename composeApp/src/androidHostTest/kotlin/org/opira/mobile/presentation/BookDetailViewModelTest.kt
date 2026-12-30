package org.opira.mobile.presentation

import androidx.lifecycle.SavedStateHandle
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.opira.book.application.ports.outbound.book.BookDetailsFetcher
import org.opira.book.domain.model.book.model.BookItem
import org.opira.mobile.models.BookSearch

private const val BOOK_ID = "9780306406157"

private val ALICE = BookItem(
    id = "1",
    source = "API",
    title = "Alice's Adventures in Wonderland",
    price = null,
    cover = null,
    categories = listOf("Novels"),
    description = null,
    isbn = BOOK_ID,
    createdAt = null,
    updatedAt = null,
    authors = listOf("Lewis Carroll"),
    publishedDate = null,
    pageCount = null,
    language = "en",
)

/** A fetcher the test answers by hand, so it sees the page before the answer. */
private class ControlledFetcher : BookDetailsFetcher {
    val asked = mutableListOf<String>()
    val pending = mutableListOf<CompletableDeferred<BookItem?>>()

    override suspend fun invoke(id: String): BookItem? {
        asked += id
        return CompletableDeferred<BookItem?>().also { pending += it }.await()
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class BookDetailViewModelTest : BehaviorSpec({
    val dispatcher = StandardTestDispatcher()

    beforeSpec { Dispatchers.setMain(dispatcher) }
    afterSpec { Dispatchers.resetMain() }

    fun settle() = dispatcher.scheduler.advanceUntilIdle()

    fun pageWith(fetcher: BookDetailsFetcher) =
        BookDetailViewModel(SavedStateHandle(mapOf("bookId" to BOOK_ID)), fetcher).also { settle() }

    Given("the page of a book that has just opened") {
        val fetcher = ControlledFetcher()
        val viewModel = pageWith(fetcher)

        Then("it asks for this book once, and shows that it is loading") {
            fetcher.asked shouldBe listOf(BOOK_ID)
            viewModel.uiState.value.page shouldBe BookPage.Loading
        }

        When("the book arrives") {
            fetcher.pending.single().complete(ALICE)
            settle()

            Then("it is shown") { viewModel.uiState.value.page shouldBe BookPage.Ready(ALICE) }
        }
    }

    Given("a book the server does not have") {
        val fetcher = ControlledFetcher()
        val viewModel = pageWith(fetcher)
        fetcher.pending.single().complete(null)
        settle()

        Then("the page says that it is missing") { viewModel.uiState.value.page shouldBe BookPage.Missing }
    }

    Given("a server that does not answer") {
        val fetcher = ControlledFetcher()
        val viewModel = pageWith(fetcher)
        fetcher.pending.single().completeExceptionally(IllegalStateException("offline"))
        settle()

        Then("the book is not called missing") { viewModel.uiState.value.page shouldBe BookPage.Unreachable }

        When("the reader tries again") {
            viewModel.onIntent(BookDetailIntent.LoadBook)
            settle()

            Then("it loads, then shows the book") {
                viewModel.uiState.value.page shouldBe BookPage.Loading
                fetcher.pending.last().complete(ALICE)
                settle()
                viewModel.uiState.value.page shouldBe BookPage.Ready(ALICE)
            }
        }
    }

    Given("a book on the screen") {
        val viewModel = pageWith { ALICE }

        When("one of its subjects is chosen") {
            viewModel.onIntent(BookDetailIntent.OpenSubject("Dinosaurs -- Juvenile literature"))
            settle()

            Then("the search opens on the key the filter knows it by") {
                runBlocking { viewModel.effects.first() } shouldBe
                    BookDetailEffect.Navigate(BookSearch(category = "dinosaurs"))
            }
        }

        When("a format is chosen") {
            viewModel.onIntent(BookDetailIntent.DownloadFormat("https://example.org/11.epub", "EPUB"))
            settle()

            Then("the file is named after the book") {
                runBlocking { viewModel.effects.first() } shouldBe BookDetailEffect.TriggerDownload(
                    url = "https://example.org/11.epub",
                    filename = "Alice_s_Adventures_i.epub",
                    mimeType = "application/epub+zip",
                )
            }
        }
    }
})
