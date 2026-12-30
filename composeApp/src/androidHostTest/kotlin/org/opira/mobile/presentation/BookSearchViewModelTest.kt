package org.opira.mobile.presentation

import androidx.lifecycle.SavedStateHandle
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.opira.book.application.ports.outbound.book.BooksPaginatedSearcher
import org.opira.book.domain.model.book.model.BookFacets
import org.opira.book.domain.model.book.model.BookResult
import org.opira.book.domain.model.book.model.BookSearchFilters
import org.opira.book.domain.model.book.model.BookSearchQuery
import org.opira.book.domain.model.book.model.BookSummaryItem
import org.opira.book.domain.model.book.model.FacetBucket
import org.opira.book.domain.model.book.model.FilterKind
import org.opira.book.domain.model.book.model.SearchResultModel
import org.opira.common.adapters.outbound.book.BookSearchException
import org.opira.common.notifications.NotificationRepository
import org.opira.common.services.SessionManager
import org.opira.user.domain.core.User

private fun book(title: String) = BookSummaryItem(
    id = title,
    source = "API",
    title = title,
    cover = null,
    categories = emptyList(),
    isbn = null,
    authors = emptyList(),
    publishedDate = null,
    pageCount = null,
)

private val FACETS = BookFacets(
    languages = listOf(FacetBucket("en", 40), FacetBucket("fr", 7)),
    decades = listOf(FacetBucket("1990", 9, "1990s")),
    categories = listOf(FacetBucket("fiction", 20, "Fiction")),
    authors = emptyList(),
)

private fun result(vararg titles: String, hasNext: Boolean = false, page: Int = 0, facets: BookFacets? = FACETS) = BookResult(
    books = titles.map(::book),
    currentPage = page,
    pageSize = 50,
    totalCount = titles.size.toLong(),
    totalPages = 1,
    hasNext = hasNext,
    hasPrevious = page > 0,
    facets = facets,
)

/** A searcher the test answers by hand, one call at a time, so it decides which answer comes first. */
private class ControlledSearcher : BooksPaginatedSearcher {
    val queries = mutableListOf<BookSearchQuery>()
    val pending = mutableListOf<CompletableDeferred<SearchResultModel>>()

    override suspend fun invoke(query: BookSearchQuery): SearchResultModel {
        queries += query
        val answer = CompletableDeferred<SearchResultModel>()
        pending += answer
        return answer.await()
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class BookSearchViewModelTest : BehaviorSpec({
    val dispatcher = StandardTestDispatcher()

    beforeSpec { Dispatchers.setMain(dispatcher) }
    afterSpec { Dispatchers.resetMain() }

    fun viewModelWith(
        searcher: BooksPaginatedSearcher,
        openedWith: Map<String, Any?> = emptyMap(),
    ): BookSearchViewModel {
        val session = mockk<SessionManager>(relaxed = true)
        every { session.userProfile } returns MutableStateFlow<User?>(null)
        val notifications = mockk<NotificationRepository>(relaxed = true)
        every { notifications.unreadCount } returns MutableStateFlow(0)
        return BookSearchViewModel(SavedStateHandle(openedWith), searcher, session, notifications)
    }

    /** A view model whose first search (the one it makes at start) is already answered with [first]. */
    fun startedWith(first: BookResult): Pair<BookSearchViewModel, ControlledSearcher> {
        val searcher = ControlledSearcher()
        val viewModel = viewModelWith(searcher)
        dispatcher.scheduler.advanceUntilIdle()
        searcher.pending.single().complete(first)
        dispatcher.scheduler.advanceUntilIdle()
        return viewModel to searcher
    }

    Given("a search screen opened from a subject of the home screen") {
        val searcher = ControlledSearcher()
        val viewModel = viewModelWith(searcher, openedWith = mapOf("category" to "science-fiction & fantasy"))
        dispatcher.scheduler.advanceUntilIdle()

        Then("its first search is already on that subject") {
            searcher.queries.single().filters shouldBe BookSearchFilters(categories = setOf("science-fiction & fantasy"))
        }

        When("the filters are cleared") {
            viewModel.onIntent(BookSearchIntent.ClearFilters)
            dispatcher.scheduler.advanceUntilIdle()

            Then("every book is searched") {
                searcher.queries.last().filters shouldBe BookSearchFilters()
            }
        }
    }

    Given("a search screen opened from the bottom bar") {
        val searcher = ControlledSearcher()
        viewModelWith(searcher, openedWith = mapOf("category" to null))
        dispatcher.scheduler.advanceUntilIdle()

        Then("its first search has no filter") {
            searcher.queries.single().filters shouldBe BookSearchFilters()
        }
    }

    Given("a search screen that has shown its first answer") {
        val (viewModel, searcher) = startedWith(result("Dracula"))

        Then("the facets of that answer are in the state") {
            viewModel.uiState.value.facets shouldBe FACETS
            viewModel.uiState.value.isLoading shouldBe false
        }

        When("a language is chosen") {
            viewModel.onIntent(BookSearchIntent.ToggleFilter(FilterKind.LANGUAGE, "en"))
            dispatcher.scheduler.advanceUntilIdle()

            Then("the search is made again from the first page with that filter") {
                searcher.queries.last().filters shouldBe BookSearchFilters(languages = setOf("en"))
                searcher.queries.last().page shouldBe 0
                viewModel.uiState.value.searchQuery.filters.languages shouldBe setOf("en")
            }

            Then("the facets stay on screen while the next ones are on their way") {
                viewModel.uiState.value.isLoading shouldBe true
                viewModel.uiState.value.facets shouldBe FACETS
            }
        }
    }

    Given("a search with a text and a filter") {
        val (viewModel, searcher) = startedWith(result("Dracula"))
        viewModel.onIntent(BookSearchIntent.UpdateQuery("war"))
        viewModel.onIntent(BookSearchIntent.ToggleFilter(FilterKind.CATEGORY, "fiction"))
        dispatcher.scheduler.advanceUntilIdle()

        When("a decade is chosen") {
            viewModel.onIntent(BookSearchIntent.ToggleDecade(1990))
            dispatcher.scheduler.advanceUntilIdle()

            Then("the years are that decade, and the text and the category stay") {
                val sent = searcher.queries.last()
                sent.searchTerm shouldBe "war"
                sent.filters shouldBe BookSearchFilters(categories = setOf("fiction"), yearFrom = 1990, yearTo = 1999)
            }
        }

        When("the filters are cleared") {
            viewModel.onIntent(BookSearchIntent.ClearFilters)
            dispatcher.scheduler.advanceUntilIdle()

            Then("no filter is sent, and the text stays") {
                searcher.queries.last().filters shouldBe BookSearchFilters()
                searcher.queries.last().searchTerm shouldBe "war"
            }
        }
    }

    Given("two filters chosen one after the other, the first answer being slow") {
        val (viewModel, searcher) = startedWith(result("Dracula"))
        viewModel.onIntent(BookSearchIntent.ToggleFilter(FilterKind.LANGUAGE, "en"))
        dispatcher.scheduler.advanceUntilIdle()
        val slowAnswer = searcher.pending.last()

        viewModel.onIntent(BookSearchIntent.ToggleFilter(FilterKind.LANGUAGE, "fr"))
        dispatcher.scheduler.advanceUntilIdle()

        Then("the screen is still loading: the older search ending must not switch it off") {
            viewModel.uiState.value.isLoading shouldBe true
        }

        When("the newer answer comes first and the older one after it") {
            searcher.pending.last().complete(result("Newer"))
            dispatcher.scheduler.advanceUntilIdle()
            slowAnswer.complete(result("Older"))
            dispatcher.scheduler.advanceUntilIdle()

            Then("the books are the newer ones, and the loading is over") {
                viewModel.uiState.value.booksWrapper.shouldNotBeNull().books.map { it.title } shouldBe listOf("Newer")
                viewModel.uiState.value.isLoading shouldBe false
            }
        }
    }

    Given("a first page with a next one, under a filter") {
        val (viewModel, searcher) = startedWith(result("A", hasNext = true))
        viewModel.onIntent(BookSearchIntent.ToggleFilter(FilterKind.LANGUAGE, "en"))
        dispatcher.scheduler.advanceUntilIdle()
        searcher.pending.last().complete(result("B", hasNext = true))
        dispatcher.scheduler.advanceUntilIdle()

        When("the scroll asks for the next page") {
            viewModel.onIntent(BookSearchIntent.LoadNextPage)
            dispatcher.scheduler.advanceUntilIdle()
            searcher.pending.last().complete(result("C", page = 1, facets = null))
            dispatcher.scheduler.advanceUntilIdle()

            Then("the page is asked with the same filter, and added to the list") {
                searcher.queries.last().page shouldBe 1
                searcher.queries.last().filters.languages shouldBe setOf("en")
                viewModel.uiState.value.booksWrapper.shouldNotBeNull().books.map { it.title } shouldBe listOf("B", "C")
            }

            Then("the facets of the first page are kept") {
                viewModel.uiState.value.facets shouldBe FACETS
            }
        }
    }

    Given("a next page in flight") {
        val (viewModel, searcher) = startedWith(result("A", hasNext = true))
        viewModel.onIntent(BookSearchIntent.LoadNextPage)
        dispatcher.scheduler.advanceUntilIdle()
        val latePage = searcher.pending.last()

        When("a filter is chosen before it answers") {
            viewModel.onIntent(BookSearchIntent.ToggleFilter(FilterKind.LANGUAGE, "fr"))
            dispatcher.scheduler.advanceUntilIdle()
            searcher.pending.last().complete(result("Filtered"))
            dispatcher.scheduler.advanceUntilIdle()
            latePage.complete(result("Late", page = 1))
            dispatcher.scheduler.advanceUntilIdle()

            Then("the late page of the old search is not added to the new list") {
                viewModel.uiState.value.booksWrapper.shouldNotBeNull().books.map { it.title } shouldBe listOf("Filtered")
            }
        }
    }

    Given("an answer without facets (the server could not compute them)") {
        val (viewModel, _) = startedWith(result("Dracula", facets = null))

        Then("the books show and there are no facets") {
            viewModel.uiState.value.booksWrapper.shouldNotBeNull().books.size shouldBe 1
            viewModel.uiState.value.facets.shouldBeNull()
        }
    }

    listOf(
        "the server cannot be reached" to IllegalStateException("offline"),
        "the server answers with an error" to BookSearchException("Search failed", "database"),
    ).forEach { (case, failure) ->
        Given("a search that gets no answer: $case") {
            val searcher = ControlledSearcher()
            val viewModel = viewModelWith(searcher)
            dispatcher.scheduler.advanceUntilIdle()
            searcher.pending.single().completeExceptionally(failure)
            dispatcher.scheduler.advanceUntilIdle()

            Then("the state says that it failed, so the screen does not say that there is no book") {
                viewModel.uiState.value.failed shouldBe true
                viewModel.uiState.value.isLoading shouldBe false
            }

            When("the reader tries again") {
                viewModel.onIntent(BookSearchIntent.ExecuteSearch)
                dispatcher.scheduler.advanceUntilIdle()
                val (failed, isLoading) = viewModel.uiState.value.let { it.failed to it.isLoading }
                searcher.pending.last().complete(result("Dracula"))
                dispatcher.scheduler.advanceUntilIdle()

                Then("it is loading, no longer failed, and the books follow") {
                    failed shouldBe false
                    isLoading shouldBe true
                    viewModel.uiState.value.failed shouldBe false
                    viewModel.uiState.value.booksWrapper.shouldNotBeNull().books.map { it.title } shouldBe listOf("Dracula")
                }
            }
        }
    }

    Given("an answer with no book in it") {
        val (viewModel, _) = startedWith(result())

        Then("it is an answer, not a failure") {
            viewModel.uiState.value.failed shouldBe false
            viewModel.uiState.value.booksWrapper.shouldNotBeNull().books shouldBe emptyList()
        }
    }

    Given("books on the screen, and a filter chosen in the sheet while the server is away") {
        val (viewModel, searcher) = startedWith(result("Dracula"))
        viewModel.onIntent(BookSearchIntent.OpenFilters)
        viewModel.onIntent(BookSearchIntent.ToggleFilter(FilterKind.LANGUAGE, "fr"))
        dispatcher.scheduler.advanceUntilIdle()

        When("the search fails") {
            searcher.pending.last().completeExceptionally(IllegalStateException("offline"))
            dispatcher.scheduler.advanceUntilIdle()

            Then("the books of the search before are not shown as its results, and the sheet no longer hides the message") {
                viewModel.uiState.value.failed shouldBe true
                viewModel.uiState.value.booksWrapper.shouldBeNull()
                viewModel.uiState.value.filtersOpen shouldBe false
            }

            Then("the filter stays, for the next try") {
                viewModel.uiState.value.searchQuery.filters.languages shouldBe setOf("fr")
            }
        }
    }

    Given("a slow search replaced by a newer one") {
        val (viewModel, searcher) = startedWith(result("Dracula"))
        viewModel.onIntent(BookSearchIntent.ToggleFilter(FilterKind.LANGUAGE, "en"))
        dispatcher.scheduler.advanceUntilIdle()
        val slowAnswer = searcher.pending.last()
        viewModel.onIntent(BookSearchIntent.ToggleFilter(FilterKind.LANGUAGE, "fr"))
        dispatcher.scheduler.advanceUntilIdle()

        When("the newer one is answered and the older one fails after it") {
            searcher.pending.last().complete(result("Newer"))
            dispatcher.scheduler.advanceUntilIdle()
            slowAnswer.completeExceptionally(IllegalStateException("offline"))
            dispatcher.scheduler.advanceUntilIdle()

            Then("the newer books stay, with no failure") {
                viewModel.uiState.value.failed shouldBe false
                viewModel.uiState.value.booksWrapper.shouldNotBeNull().books.map { it.title } shouldBe listOf("Newer")
            }
        }
    }

    Given("a next page that gets no answer") {
        val (viewModel, searcher) = startedWith(result("A", hasNext = true))
        viewModel.onIntent(BookSearchIntent.LoadNextPage)
        dispatcher.scheduler.advanceUntilIdle()
        searcher.pending.last().completeExceptionally(IllegalStateException("offline"))
        dispatcher.scheduler.advanceUntilIdle()

        Then("the books already there stay, and the state says that the next ones did not come") {
            viewModel.uiState.value.nextPageFailed shouldBe true
            viewModel.uiState.value.failed shouldBe false
            viewModel.uiState.value.booksWrapper.shouldNotBeNull().books.map { it.title } shouldBe listOf("A")
        }

        When("the reader tries again") {
            viewModel.onIntent(BookSearchIntent.LoadNextPage)
            dispatcher.scheduler.advanceUntilIdle()
            val failedMeanwhile = viewModel.uiState.value.nextPageFailed
            searcher.pending.last().complete(result("B", page = 1))
            dispatcher.scheduler.advanceUntilIdle()

            Then("the same page is asked again: no book is skipped") {
                failedMeanwhile shouldBe false
                searcher.queries.map { it.page } shouldBe listOf(0, 1, 1)
                viewModel.uiState.value.booksWrapper.shouldNotBeNull().books.map { it.title } shouldBe listOf("A", "B")
            }
        }
    }

    Given("a next page that failed, then another search") {
        val (viewModel, searcher) = startedWith(result("A", hasNext = true))
        viewModel.onIntent(BookSearchIntent.LoadNextPage)
        dispatcher.scheduler.advanceUntilIdle()
        searcher.pending.last().completeExceptionally(IllegalStateException("offline"))
        dispatcher.scheduler.advanceUntilIdle()
        viewModel.onIntent(BookSearchIntent.ToggleFilter(FilterKind.LANGUAGE, "en"))
        dispatcher.scheduler.advanceUntilIdle()
        searcher.pending.last().complete(result("B", hasNext = true))
        dispatcher.scheduler.advanceUntilIdle()

        Then("the new list does not carry the failure of the old one") {
            viewModel.uiState.value.nextPageFailed shouldBe false
        }
    }

    Given("a word typed while a search is on its way") {
        val searcher = ControlledSearcher()
        val viewModel = viewModelWith(searcher)
        dispatcher.scheduler.advanceUntilIdle()
        viewModel.onIntent(BookSearchIntent.UpdateQuery("war"))
        searcher.pending.last().complete(result("A", hasNext = true))
        dispatcher.scheduler.advanceUntilIdle()

        Then("the word stays in the field, and the books are named by the search that brought them") {
            viewModel.uiState.value.searchQuery.searchTerm shouldBe "war"
            viewModel.uiState.value.answeredQuery.shouldNotBeNull().searchTerm shouldBe ""
        }

        When("the scroll asks for the next page before the word is searched") {
            viewModel.onIntent(BookSearchIntent.LoadNextPage)
            dispatcher.scheduler.advanceUntilIdle()

            Then("it is the next page of the books on the screen, not of the word") {
                searcher.queries.last().page shouldBe 1
                searcher.queries.last().searchTerm shouldBe ""
            }
        }
    }

    Given("the filter sheet") {
        val (viewModel, _) = startedWith(result("Dracula"))

        When("it is opened and closed") {
            viewModel.onIntent(BookSearchIntent.OpenFilters)
            val opened = viewModel.uiState.value.filtersOpen
            viewModel.onIntent(BookSearchIntent.CloseFilters)

            Then("the state follows") {
                opened shouldBe true
                viewModel.uiState.value.filtersOpen shouldBe false
            }
        }
    }
})
