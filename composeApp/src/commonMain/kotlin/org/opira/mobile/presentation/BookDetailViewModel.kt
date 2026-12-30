package org.opira.mobile.presentation

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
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
import org.opira.book.application.ports.outbound.book.BookDetailsFetcher
import org.opira.book.domain.model.book.model.BookItem
import org.opira.book.domain.model.book.model.categoryKeyOf
import org.opira.mobile.models.AppRoute
import org.opira.mobile.models.BookDetail
import org.opira.mobile.models.BookSearch

private const val MAX_FILENAME_TITLE_LENGTH = 20

/** What the book page shows under its top bar. */
@Immutable
sealed interface BookPage {
    data object Loading : BookPage

    /** The server answered: it has no such book. */
    data object Missing : BookPage

    /** The server did not answer, or answered with an error: never shown as a missing book. */
    data object Unreachable : BookPage

    data class Ready(val book: BookItem) : BookPage
}

@Immutable
data class BookDetailUiState(
    val page: BookPage = BookPage.Loading,
    val isDescriptionExpanded: Boolean = false,
)

sealed interface BookDetailIntent {
    data object LoadBook : BookDetailIntent
    data object ToggleDescriptionExpanded : BookDetailIntent
    data class DownloadFormat(val url: String, val formatName: String) : BookDetailIntent

    /** One of the book's subjects: the search opens on the books that share it. */
    data class OpenSubject(val category: String) : BookDetailIntent
}

sealed interface BookDetailEffect {
    data class TriggerDownload(
        val url: String,
        val filename: String,
        val mimeType: String,
    ) : BookDetailEffect

    data class Navigate(val route: AppRoute) : BookDetailEffect
}

class BookDetailViewModel(
    savedStateHandle: SavedStateHandle,
    private val bookDetailsFetcher: BookDetailsFetcher,
) : ViewModel() {

    // Read by name: the typed route needs an Android Bundle, which the unit tests do not have.
    private val bookId: String = requireNotNull(savedStateHandle[BookDetail::bookId.name])

    val uiState: StateFlow<BookDetailUiState> field = MutableStateFlow(BookDetailUiState())

    private val effectChannel = Channel<BookDetailEffect>(Channel.BUFFERED)
    val effects: Flow<BookDetailEffect> = effectChannel.receiveAsFlow()

    private var loadJob: Job? = null

    init {
        onIntent(BookDetailIntent.LoadBook)
    }

    fun onIntent(intent: BookDetailIntent) {
        when (intent) {
            BookDetailIntent.LoadBook -> fetchBookById()
            BookDetailIntent.ToggleDescriptionExpanded -> uiState.update {
                it.copy(isDescriptionExpanded = !it.isDescriptionExpanded)
            }
            is BookDetailIntent.DownloadFormat -> emitDownloadEffect(intent.url, intent.formatName)
            is BookDetailIntent.OpenSubject -> send(
                BookDetailEffect.Navigate(BookSearch(category = categoryKeyOf(intent.category))),
            )
        }
    }

    private fun fetchBookById() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            uiState.update { it.copy(page = BookPage.Loading) }
            val page = readBook()
            uiState.update { it.copy(page = page) }
        }
    }

    @Suppress("SwallowedException", "TooGenericExceptionCaught")
    private suspend fun readBook(): BookPage = try {
        bookDetailsFetcher(bookId)?.let(BookPage::Ready) ?: BookPage.Missing
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        BookPage.Unreachable
    }

    private fun emitDownloadEffect(url: String, formatName: String) {
        val page = uiState.value.page
        val bookTitle = if (page is BookPage.Ready) page.book.title else null
        val fileType = downloadFileTypeOf(formatName)
        val titleStr = bookTitle
            ?.take(MAX_FILENAME_TITLE_LENGTH)
            ?.replace("[^a-zA-Z0-9]".toRegex(), "_")
            ?: "download"

        send(
            BookDetailEffect.TriggerDownload(
                url = url,
                filename = "$titleStr.${fileType.extension}",
                mimeType = fileType.mimeType,
            ),
        )
    }

    private fun send(effect: BookDetailEffect) {
        viewModelScope.launch { effectChannel.send(effect) }
    }
}
