package org.opira.mobile.presentation

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.opira.book.application.ports.outbound.book.BooksPaginatedSearcher
import org.opira.book.domain.model.book.model.BookResult
import org.opira.book.domain.model.book.model.BookSearchQuery
import org.opira.book.domain.model.book.model.BookSummaryItem
import org.opira.book.domain.model.book.model.FacetBucket
import org.opira.common.notifications.NotificationRepository
import org.opira.common.services.SessionManager
import org.opira.mobile.models.AppRoute
import org.opira.mobile.models.BookSearch
import org.opira.mobile.models.detailRoute
import org.opira.user.domain.core.User

private const val BOOKS_SHOWN = 6
private const val SUBJECTS_SHOWN = 5
private const val ISSUES_URL = "https://github.com/chrisihoby-dev/opira/issues"

/** What the home screen shows under its banner. */
@Immutable
sealed interface HomeCatalog {
    data object Loading : HomeCatalog

    /** The server answered, and it has no book. */
    data object Empty : HomeCatalog

    /** The server did not answer, or answered with an error: never shown as an empty catalog. */
    data object Unreachable : HomeCatalog

    data class Ready(
        val books: List<BookSummaryItem>,
        val subjects: List<FacetBucket>,
        val totalCount: Long,
    ) : HomeCatalog {
        val hasMore: Boolean get() = totalCount > books.size
    }
}

@Immutable
data class HomeUiState(val catalog: HomeCatalog = HomeCatalog.Loading)

sealed interface HomeIntent {
    data object LoadCatalog : HomeIntent

    /** The search field of the banner: the search opens, ready to type. */
    data object StartSearch : HomeIntent
    data object SeeAllBooks : HomeIntent
    data class OpenSubject(val subject: FacetBucket) : HomeIntent
    data class OpenBook(val book: BookSummaryItem) : HomeIntent
    data object OpenIssues : HomeIntent
}

sealed interface HomeEffect {
    data class Navigate(val route: AppRoute) : HomeEffect
    data class OpenLink(val url: String) : HomeEffect
}

class HomeViewModel(
    private val booksPaginatedSearcher: BooksPaginatedSearcher,
    sessionManager: SessionManager,
    notificationRepository: NotificationRepository,
) : ViewModel() {
    val connectedUser: StateFlow<User?> = sessionManager.userProfile
    val unreadNotificationsCount: StateFlow<Int> = notificationRepository.unreadCount

    val uiState: StateFlow<HomeUiState> field = MutableStateFlow(HomeUiState())

    private val effectChannel = Channel<HomeEffect>(Channel.BUFFERED)
    val effects: Flow<HomeEffect> = effectChannel.receiveAsFlow()

    private var loadJob: Job? = null

    init {
        onIntent(HomeIntent.LoadCatalog)
    }

    fun onIntent(intent: HomeIntent) {
        when (intent) {
            HomeIntent.LoadCatalog -> loadCatalog()
            HomeIntent.StartSearch -> send(HomeEffect.Navigate(BookSearch(startTyping = true)))
            HomeIntent.SeeAllBooks -> send(HomeEffect.Navigate(BookSearch()))
            is HomeIntent.OpenSubject -> send(HomeEffect.Navigate(BookSearch(category = intent.subject.value)))
            is HomeIntent.OpenBook -> send(HomeEffect.Navigate(intent.book.detailRoute()))
            HomeIntent.OpenIssues -> send(HomeEffect.OpenLink(ISSUES_URL))
        }
    }

    /** One request for the whole screen: its first page brings the books, the subjects with their counts and the total. */
    private fun loadCatalog() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            uiState.update { it.copy(catalog = HomeCatalog.Loading) }
            val catalog = readCatalog()
            uiState.update { it.copy(catalog = catalog) }
        }
    }

    @Suppress("SwallowedException", "TooGenericExceptionCaught")
    private suspend fun readCatalog(): HomeCatalog = try {
        when (val answer = booksPaginatedSearcher(BookSearchQuery("", 0, BOOKS_SHOWN))) {
            is BookResult -> if (answer.books.isEmpty()) {
                HomeCatalog.Empty
            } else {
                HomeCatalog.Ready(
                    books = answer.books,
                    subjects = answer.facets?.categories.orEmpty().take(SUBJECTS_SHOWN),
                    totalCount = answer.totalCount,
                )
            }
            else -> HomeCatalog.Unreachable
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        HomeCatalog.Unreachable
    }

    private fun send(effect: HomeEffect) {
        viewModelScope.launch { effectChannel.send(effect) }
    }
}
