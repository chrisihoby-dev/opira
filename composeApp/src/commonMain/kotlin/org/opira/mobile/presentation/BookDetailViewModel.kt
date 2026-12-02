package org.opira.mobile.presentation

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.opira.book.application.ports.outbound.book.BookDetailsFetcher
import org.opira.book.domain.model.book.model.BookItem
import org.opira.mobile.models.BookDetail

private const val MAX_FILENAME_TITLE_LENGTH = 20

data class BookDetailUiState(
    val book: BookItem? = null,
    val isLoading: Boolean = false,
    val isFavorite: Boolean = false,
    val isDescriptionExpanded: Boolean = false,
)

sealed interface BookDetailIntent {
    data object LoadBook : BookDetailIntent
    data object ToggleFavorite : BookDetailIntent
    data object ToggleDescriptionExpanded : BookDetailIntent
    data class DownloadFormat(val url: String, val formatName: String) : BookDetailIntent
}

sealed interface BookDetailEffect {
    data class TriggerDownload(
        val url: String,
        val filename: String,
        val mimeType: String,
    ) : BookDetailEffect
}

class BookDetailViewModel(
    savedStateHandle: SavedStateHandle,
    private val bookDetailsFetcher: BookDetailsFetcher,
) : ViewModel() {

    val route: BookDetail = savedStateHandle.toRoute<BookDetail>()
    val bookId: String = route.bookId

    val uiState: StateFlow<BookDetailUiState> field = MutableStateFlow(BookDetailUiState())

    private val effectChannel = Channel<BookDetailEffect>(Channel.BUFFERED)
    val effects: Flow<BookDetailEffect> = effectChannel.receiveAsFlow()

    init {
        onIntent(BookDetailIntent.LoadBook)
    }

    fun onIntent(intent: BookDetailIntent) {
        when (intent) {
            BookDetailIntent.LoadBook -> fetchBookById()
            BookDetailIntent.ToggleFavorite -> uiState.update { it.copy(isFavorite = !it.isFavorite) }
            BookDetailIntent.ToggleDescriptionExpanded -> uiState.update {
                it.copy(isDescriptionExpanded = !it.isDescriptionExpanded)
            }
            is BookDetailIntent.DownloadFormat -> emitDownloadEffect(intent.url, intent.formatName)
        }
    }

    private fun fetchBookById() {
        viewModelScope.launch {
            uiState.update { it.copy(isLoading = true) }
            try {
                val foundBook = bookDetailsFetcher(bookId)
                if (foundBook != null) {
                    uiState.update { it.copy(book = foundBook) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Ignore error fallback
            } finally {
                uiState.update { it.copy(isLoading = false) }
            }
        }
    }

    private fun emitDownloadEffect(url: String, formatName: String) {
        val bookTitle = uiState.value.book?.title
        val fileType = downloadFileTypeOf(formatName)
        val titleStr = bookTitle
            ?.take(MAX_FILENAME_TITLE_LENGTH)
            ?.replace("[^a-zA-Z0-9]".toRegex(), "_")
            ?: "download"

        viewModelScope.launch {
            effectChannel.send(
                BookDetailEffect.TriggerDownload(
                    url = url,
                    filename = "$titleStr.${fileType.extension}",
                    mimeType = fileType.mimeType,
                )
            )
        }
    }
}
