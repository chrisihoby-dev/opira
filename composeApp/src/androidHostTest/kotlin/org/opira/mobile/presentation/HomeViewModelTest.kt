package org.opira.mobile.presentation

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.opira.book.application.ports.outbound.book.BooksPaginatedSearcher
import org.opira.book.domain.model.book.model.BookFacets
import org.opira.book.domain.model.book.model.BookResult
import org.opira.book.domain.model.book.model.BookSearchQuery
import org.opira.book.domain.model.book.model.BookSummaryItem
import org.opira.book.domain.model.book.model.FacetBucket
import org.opira.book.domain.model.book.model.SearchResultModel
import org.opira.common.adapters.outbound.book.BookSearchException
import org.opira.common.notifications.NotificationRepository
import org.opira.common.services.SessionManager
import org.opira.mobile.models.BookDetail
import org.opira.mobile.models.BookSearch
import org.opira.user.domain.core.User

private fun homeBook(id: String, isbn: String? = null) = BookSummaryItem(
    id = id,
    source = "API",
    title = "Title $id",
    cover = null,
    categories = emptyList(),
    isbn = isbn,
    authors = emptyList(),
    publishedDate = null,
    pageCount = null,
)

private val SUBJECTS = listOf("novels", "adventure", "crime", "poetry", "essays", "romance").map { FacetBucket(it, 3) }

private fun firstPage(books: List<BookSummaryItem>, total: Long, facets: BookFacets?) = BookResult(
    books = books,
    currentPage = 0,
    pageSize = 6,
    totalCount = total,
    totalPages = 1,
    hasNext = total > books.size,
    hasPrevious = false,
    facets = facets,
)

/** Answers each search with what the test puts in [pending], in order; the test can also make one fail. */
private class HomeSearcher : BooksPaginatedSearcher {
    val queries = mutableListOf<BookSearchQuery>()
    val pending = mutableListOf<CompletableDeferred<SearchResultModel>>()

    override suspend fun invoke(query: BookSearchQuery): SearchResultModel {
        queries += query
        return CompletableDeferred<SearchResultModel>().also { pending += it }.await()
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelTest : BehaviorSpec({
    val dispatcher = StandardTestDispatcher()
    val books = listOf(homeBook("1"), homeBook("2", isbn = "9780306406157"))
    val facets = BookFacets(languages = emptyList(), decades = emptyList(), categories = SUBJECTS, authors = emptyList())

    beforeSpec { Dispatchers.setMain(dispatcher) }
    afterSpec { Dispatchers.resetMain() }

    fun settle() = dispatcher.scheduler.advanceUntilIdle()

    fun homeWith(searcher: BooksPaginatedSearcher): HomeViewModel {
        val session = mockk<SessionManager>(relaxed = true)
        every { session.userProfile } returns MutableStateFlow<User?>(null)
        val notifications = mockk<NotificationRepository>(relaxed = true)
        every { notifications.unreadCount } returns MutableStateFlow(0)
        return HomeViewModel(searcher, session, notifications).also { settle() }
    }

    Given("a home screen that has just opened") {
        val searcher = HomeSearcher()
        val home = homeWith(searcher)

        Then("it asks for the first books once, and shows that it is loading") {
            searcher.queries shouldBe listOf(BookSearchQuery("", 0, 6))
            home.uiState.value.catalog shouldBe HomeCatalog.Loading
        }

        When("the books arrive") {
            searcher.pending.single().complete(firstPage(books, total = 36, facets = facets))
            settle()

            Then("it shows them, the five largest subjects and the total") {
                home.uiState.value.catalog shouldBe HomeCatalog.Ready(books, SUBJECTS.take(5), totalCount = 36)
            }
        }
    }

    Given("answers of the server that have something particular") {
        When("the catalog has no book") {
            val searcher = HomeSearcher()
            val home = homeWith(searcher)
            searcher.pending.single().complete(firstPage(emptyList(), total = 0, facets = facets))
            settle()

            Then("it says that the catalog is empty") { home.uiState.value.catalog shouldBe HomeCatalog.Empty }
        }

        When("the subjects could not be counted") {
            val searcher = HomeSearcher()
            val home = homeWith(searcher)
            searcher.pending.single().complete(firstPage(books, total = 2, facets = null))
            settle()

            Then("the books are shown without them, and there is nothing more to see") {
                val ready = home.uiState.value.catalog.shouldBeInstanceOf<HomeCatalog.Ready>()
                ready.books shouldBe books
                ready.subjects.shouldBeEmpty()
                ready.hasMore shouldBe false
            }
        }
    }

    listOf(
        "the server cannot be reached" to IllegalStateException("offline"),
        "the server answers with an error" to BookSearchException("Search failed", "database"),
    ).forEach { (case, failure) ->
        Given("a home screen whose books do not come: $case") {
            val searcher = HomeSearcher()
            val home = homeWith(searcher)
            searcher.pending.single().completeExceptionally(failure)
            settle()

            Then("it never calls the catalog empty") {
                home.uiState.value.catalog shouldBe HomeCatalog.Unreachable
            }

            When("the user tries again") {
                home.onIntent(HomeIntent.LoadCatalog)
                settle()

                Then("it shows that it is loading, then the books") {
                    home.uiState.value.catalog shouldBe HomeCatalog.Loading
                    searcher.pending.last().complete(firstPage(books, total = 36, facets = facets))
                    settle()
                    home.uiState.value.catalog shouldBe HomeCatalog.Ready(books, SUBJECTS.take(5), totalCount = 36)
                }
            }
        }
    }

    Given("the ways out of the home screen") {
        listOf(
            HomeIntent.StartSearch to HomeEffect.Navigate(BookSearch(startTyping = true)),
            HomeIntent.SeeAllBooks to HomeEffect.Navigate(BookSearch()),
            HomeIntent.OpenSubject(SUBJECTS.first()) to HomeEffect.Navigate(BookSearch(category = "novels")),
            HomeIntent.OpenBook(books[0]) to HomeEffect.Navigate(BookDetail("1")),
            HomeIntent.OpenBook(books[1]) to HomeEffect.Navigate(BookDetail("9780306406157")),
            HomeIntent.OpenIssues to HomeEffect.OpenLink("https://github.com/chrisihoby-dev/opira/issues"),
        ).forEach { (intent, effect) ->
            When("the user asks for $intent") {
                val home = homeWith(HomeSearcher())
                home.onIntent(intent)
                settle()

                Then("it asks the screen for $effect") { home.effects.first() shouldBe effect }
            }
        }
    }
})
