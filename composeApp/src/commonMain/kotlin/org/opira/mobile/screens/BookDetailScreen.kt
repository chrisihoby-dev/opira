package org.opira.mobile.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.navigation.NavController
import compose.icons.FeatherIcons
import compose.icons.feathericons.AlertTriangle
import compose.icons.feathericons.BookOpen
import org.koin.compose.viewmodel.koinViewModel
import org.opira.book.domain.model.book.model.BookItem
import org.opira.mobile.components.bar.OpiraDetailTopBar
import org.opira.mobile.components.cards.AppCard
import org.opira.mobile.components.detail.BookCoverPoster
import org.opira.mobile.components.detail.BookDescriptionSection
import org.opira.mobile.components.detail.BookDownloadsBottomBar
import org.opira.mobile.components.detail.BookSubjects
import org.opira.mobile.components.states.PageMessage
import org.opira.mobile.models.navigateTo
import org.opira.mobile.platform.rememberFileDownloader
import org.opira.mobile.presentation.BookDetailEffect
import org.opira.mobile.presentation.BookDetailIntent
import org.opira.mobile.presentation.BookDetailUiState
import org.opira.mobile.presentation.BookDetailViewModel
import org.opira.mobile.presentation.BookPage
import org.opira.mobile.presentation.descriptionNote
import org.opira.mobile.presentation.factsLine
import org.opira.mobile.presentation.inDisplayOrder
import org.opira.mobile.presentation.shownIsbn
import org.opira.mobile.theme.Dimens
import org.opira.mobile.theme.warningColor

@Composable
fun BookDetailScreen(
    navController: NavController,
    bookDetailViewModel: BookDetailViewModel = koinViewModel(),
) {
    val uiState by bookDetailViewModel.uiState.collectAsState()
    val fileDownloader = rememberFileDownloader()

    LaunchedEffect(bookDetailViewModel) {
        bookDetailViewModel.effects.collect { effect ->
            when (effect) {
                is BookDetailEffect.TriggerDownload -> {
                    fileDownloader.downloadBook(effect.url, effect.filename, effect.mimeType)
                }
                is BookDetailEffect.Navigate -> navController.navigateTo(effect.route)
            }
        }
    }

    BookDetailContent(
        uiState = uiState,
        onIntent = bookDetailViewModel::onIntent,
        onBack = { navController.popBackStack() },
    )
}

/**
 * One book. The web app's page gives the same information in the same order: the cover, the title, the authors, the year
 * with the length and the language, the subjects, the downloads, the synopsis and the ISBN. Here the downloads stay at
 * the bottom of the screen, under the thumb.
 */
@Composable
fun BookDetailContent(
    uiState: BookDetailUiState,
    onIntent: (BookDetailIntent) -> Unit,
    onBack: () -> Unit,
) {
    val page = uiState.page
    Scaffold(
        topBar = { OpiraDetailTopBar(title = "Book details", onBack = onBack) },
        bottomBar = {
            if (page is BookPage.Ready) {
                val links = page.book.downloadLinks?.filterValues { it.isNotBlank() }.orEmpty().inDisplayOrder()
                if (links.isNotEmpty()) {
                    BookDownloadsBottomBar(downloadLinks = links) { url, format ->
                        onIntent(BookDetailIntent.DownloadFormat(url = url, formatName = format))
                    }
                }
            }
        },
    ) { paddingValues ->
        when (page) {
            BookPage.Loading -> NoBook(paddingValues) {
                CircularProgressIndicator(Modifier.semantics { contentDescription = "Loading the book" })
            }
            BookPage.Missing -> NoBook(paddingValues) {
                PageMessage(
                    icon = FeatherIcons.BookOpen,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    title = "Book not found",
                    text = "This book is no longer in the catalog.",
                )
            }
            BookPage.Unreachable -> NoBook(paddingValues) {
                PageMessage(
                    icon = FeatherIcons.AlertTriangle,
                    tint = MaterialTheme.warningColor,
                    title = "The book cannot be loaded",
                    text = "Check your connection, then try again.",
                    onRetry = { onIntent(BookDetailIntent.LoadBook) },
                )
            }
            is BookPage.Ready -> Book(page.book, uiState.isDescriptionExpanded, onIntent, paddingValues)
        }
    }
}

@Composable
private fun NoBook(paddingValues: PaddingValues, content: @Composable () -> Unit) {
    Box(
        modifier = Modifier.fillMaxSize().padding(paddingValues).padding(Dimens.md),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

@Composable
private fun Book(
    book: BookItem,
    isDescriptionExpanded: Boolean,
    onIntent: (BookDetailIntent) -> Unit,
    paddingValues: PaddingValues,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(paddingValues)
            .verticalScroll(rememberScrollState())
            .padding(Dimens.md),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Dimens.md),
    ) {
        BookCoverPoster(cover = book.cover, originalCover = book.originalCover)
        BookHeading(book)
        BookSubjects(subjects = book.categories, onSubject = { onIntent(BookDetailIntent.OpenSubject(it)) })
        book.description?.takeIf { it.isNotBlank() }?.let { description ->
            AppCard(modifier = Modifier.fillMaxWidth()) {
                BookDescriptionSection(
                    description = description,
                    isExpanded = isDescriptionExpanded,
                    onToggleExpanded = { onIntent(BookDetailIntent.ToggleDescriptionExpanded) },
                    note = book.descriptionNote(),
                )
            }
        }
        book.shownIsbn()?.let { BookLine("ISBN $it") }
    }
}

@Composable
private fun BookHeading(book: BookItem) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Dimens.xxs),
    ) {
        Text(
            text = book.title ?: "Untitled",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        if (book.authors.isNotEmpty()) {
            Text(
                text = "by ${book.authors.joinToString(", ")}",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
        }
        BookLine(book.factsLine())
    }
}

/** A quiet line about the book; nothing at all when it is not known. */
@Composable
private fun BookLine(text: String) {
    if (text.isBlank()) return
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
}
