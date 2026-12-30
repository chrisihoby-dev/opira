package org.opira.mobile.presentation

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.opira.book.application.ports.outbound.book.BooksPaginatedSearcher
import org.opira.book.domain.model.book.model.ActiveFilter
import org.opira.book.domain.model.book.model.BookFacets
import org.opira.book.domain.model.book.model.BookResult
import org.opira.book.domain.model.book.model.BookSearchFilters
import org.opira.book.domain.model.book.model.BookSearchQuery
import org.opira.book.domain.model.book.model.FilterKind
import org.opira.book.domain.model.book.model.toggled
import org.opira.book.domain.model.book.model.without
import org.opira.book.domain.model.book.model.withDecadeToggled
import org.opira.common.adapters.outbound.book.BookSearchException
import org.opira.common.notifications.NotificationRepository
import org.opira.common.notifier.GlobalNotifier
import org.opira.common.notifier.MessageType.ERROR
import org.opira.common.services.SessionManager
import org.opira.mobile.models.BookSearch
import org.opira.user.domain.core.User

private const val DEFAULT_PAGE_SIZE = 50

/** The search the screen opens with: on one subject when it was opened from it, on every book otherwise. */
private fun searchOn(category: String?): BookSearchQuery {
    val everyBook = BookSearchQuery("", 0, DEFAULT_PAGE_SIZE)
    return if (category == null) {
        everyBook
    } else {
        everyBook.copy(filters = everyBook.filters.toggled(FilterKind.CATEGORY, category))
    }
}

data class BookSearchUiState(
    val searchQuery: BookSearchQuery = BookSearchQuery("", 0, DEFAULT_PAGE_SIZE),
    val booksWrapper: BookResult? = null,
    val isLoading: Boolean = false,
    /** The last search got no answer: the screen says so, and never that there is no book. */
    val failed: Boolean = false,
    /** Whether the filter sheet is open. */
    val filtersOpen: Boolean = false,
) {
    /**
     * The counts that narrow the search, from the first page of the last answer. They stay until the next answer
     * replaces them, so the filters do not blink at every tap; `null` when the server sent none.
     */
    val facets: BookFacets? get() = booksWrapper?.facets
}

sealed interface BookSearchIntent {
    data class UpdateQuery(val query: String) : BookSearchIntent
    data object ExecuteSearch : BookSearchIntent
    data object ClearSearch : BookSearchIntent
    data class ToggleFilter(val kind: FilterKind, val value: String) : BookSearchIntent
    data class ToggleDecade(val decade: Int) : BookSearchIntent
    data class RemoveFilter(val filter: ActiveFilter) : BookSearchIntent
    data object ClearFilters : BookSearchIntent
    data object OpenFilters : BookSearchIntent
    data object CloseFilters : BookSearchIntent
    data object LoadNextPage : BookSearchIntent
    data object Logout : BookSearchIntent
}

class BookSearchViewModel(
    savedStateHandle: SavedStateHandle,
    private val booksPaginatedSearcher: BooksPaginatedSearcher,
    private val sessionManager: SessionManager,
    private val globalNotifier: GlobalNotifier,
    notificationRepository: NotificationRepository,
) : ViewModel() {
    val connectedUser: StateFlow<User?> = sessionManager.userProfile
    val unreadNotificationsCount: StateFlow<Int> = notificationRepository.unreadCount

    val uiState: StateFlow<BookSearchUiState> field = MutableStateFlow(
        BookSearchUiState(searchOn(savedStateHandle[BookSearch::category.name])),
    )

    init {
        onIntent(BookSearchIntent.ExecuteSearch)
    }

    fun onIntent(intent: BookSearchIntent) {
        when (intent) {
            is BookSearchIntent.UpdateQuery -> updateSearchQuery(intent.query)
            BookSearchIntent.ExecuteSearch -> searchBooks()
            BookSearchIntent.ClearSearch -> {
                updateSearchQuery("")
                searchBooks()
            }
            is BookSearchIntent.ToggleFilter -> changeFilters { it.toggled(intent.kind, intent.value) }
            is BookSearchIntent.ToggleDecade -> changeFilters { it.withDecadeToggled(intent.decade) }
            is BookSearchIntent.RemoveFilter -> changeFilters { it.without(intent.filter) }
            BookSearchIntent.ClearFilters -> changeFilters { BookSearchFilters() }
            BookSearchIntent.OpenFilters -> uiState.update { it.copy(filtersOpen = true) }
            BookSearchIntent.CloseFilters -> uiState.update { it.copy(filtersOpen = false) }
            BookSearchIntent.LoadNextPage -> accumulateNextPage()
            BookSearchIntent.Logout -> logout()
        }
    }

    /** The request that may still change the screen: an older one, finished late, is ignored. */
    private var latestRequest = 0
    private var loadJob: Job? = null

    /**
     * A new search replaces the one in flight: with filters tapped quickly, a slow older answer must never show over a
     * newer one.
     */
    fun searchBooks() {
        val request = ++latestRequest
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            uiState.update { it.copy(isLoading = true, failed = false) }
            val query = uiState.value.searchQuery.copy(page = 0, pageSize = DEFAULT_PAGE_SIZE)
            val answer = readFirstPage(query)
            if (request == latestRequest) {
                uiState.update { state ->
                    if (answer == null) {
                        // The books of the previous search would not be what was asked.
                        state.copy(booksWrapper = null, isLoading = false, failed = true, filtersOpen = false)
                    } else {
                        state.copy(booksWrapper = answer, searchQuery = query, isLoading = false)
                    }
                }
            }
        }
    }

    /** `null` when the server did not answer, or answered with an error. */
    @Suppress("SwallowedException", "TooGenericExceptionCaught")
    private suspend fun readFirstPage(query: BookSearchQuery): BookResult? = try {
        when (val answer = booksPaginatedSearcher(query)) {
            is BookResult -> answer
            else -> null
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    /** Changes the filters and searches again from the first page; the search text stays. */
    private fun changeFilters(transform: (BookSearchFilters) -> BookSearchFilters) {
        uiState.update { state ->
            state.copy(searchQuery = state.searchQuery.copy(page = 0, filters = transform(state.searchQuery.filters)))
        }
        searchBooks()
    }

    fun updateSearchQuery(query: String) {
        uiState.update { state ->
            state.copy(
                searchQuery = state.searchQuery.copy(
                    searchTerm = query,
                    page = 0,
                    pageSize = DEFAULT_PAGE_SIZE,
                )
            )
        }
    }

    @Suppress("SwallowedException")
    fun accumulateNextPage() {
        if (loadJob?.isActive == true || uiState.value.booksWrapper?.hasNext != true) return
        val request = ++latestRequest
        loadJob = viewModelScope.launch {
            val nextQuery = uiState.value.searchQuery.let { it.copy(page = it.page + 1) }
            uiState.update { it.copy(searchQuery = nextQuery) }

            try {
                val response = booksPaginatedSearcher(query = nextQuery)
                if (request == latestRequest && response is BookResult) {
                    uiState.update { state ->
                        state.copy(
                            booksWrapper = state.booksWrapper?.let { existing ->
                                existing.copy(
                                    books = existing.books + response.books,
                                    hasNext = response.hasNext,
                                    hasPrevious = response.hasPrevious,
                                    currentPage = response.currentPage,
                                )
                            }
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (@Suppress("SwallowedException") e: BookSearchException) {
                if (request == latestRequest) globalNotifier.showMessage(e.error, ERROR)
            } catch (@Suppress("TooGenericExceptionCaught") exception: Exception) {
                if (request == latestRequest) globalNotifier.showMessage("Failed to load more books. Please try again.", ERROR)
            }
        }
    }

    fun logout() {
        viewModelScope.launch {
            sessionManager.signOut()
        }
    }
}
