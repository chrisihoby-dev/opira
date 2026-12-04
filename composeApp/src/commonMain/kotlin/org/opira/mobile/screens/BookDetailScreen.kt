package org.opira.mobile.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.navigation.NavController
import compose.icons.FeatherIcons
import compose.icons.feathericons.Bookmark
import compose.icons.feathericons.Heart
import org.koin.compose.viewmodel.koinViewModel
import org.opira.book.domain.model.book.model.BookItem
import org.opira.mobile.components.bar.GlassIconButton
import org.opira.mobile.components.bar.OpiraDetailTopBar
import org.opira.mobile.components.cards.AppCard
import org.opira.mobile.components.detail.BookCategoriesSection
import org.opira.mobile.components.detail.BookCoverPoster
import org.opira.mobile.components.detail.BookDescriptionSection
import org.opira.mobile.components.detail.BookDownloadsBottomBar
import org.opira.mobile.components.detail.BookStatsRow
import org.opira.mobile.platform.rememberFileDownloader
import org.opira.mobile.presentation.BookDetailEffect
import org.opira.mobile.presentation.BookDetailIntent
import org.opira.mobile.presentation.BookDetailViewModel
import org.opira.mobile.presentation.descriptionNote
import org.opira.mobile.presentation.inDisplayOrder
import org.opira.mobile.theme.Dimens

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
            }
        }
    }

    BookDetailContent(
        book = uiState.book,
        isLoading = uiState.isLoading,
        isFavorite = uiState.isFavorite,
        isDescriptionExpanded = uiState.isDescriptionExpanded,
        onFavoriteClick = { bookDetailViewModel.onIntent(BookDetailIntent.ToggleFavorite) },
        onToggleDescriptionExpanded = {
            bookDetailViewModel.onIntent(BookDetailIntent.ToggleDescriptionExpanded)
        },
        onBackClick = { navController.popBackStack() },
        onDownloadClick = { url, format ->
            bookDetailViewModel.onIntent(BookDetailIntent.DownloadFormat(url = url, formatName = format))
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookDetailContent(
    book: BookItem?,
    isLoading: Boolean = false,
    isFavorite: Boolean = false,
    isDescriptionExpanded: Boolean = false,
    onFavoriteClick: () -> Unit = {},
    onToggleDescriptionExpanded: () -> Unit = {},
    onBackClick: () -> Unit = {},
    onDownloadClick: (downloadUrl: String, formatName: String) -> Unit = { _, _ -> },
) {
    val downloadLinks = book?.downloadLinks?.filterValues { it.isNotBlank() }.orEmpty().inDisplayOrder()

    Scaffold(
        topBar = {
            OpiraDetailTopBar(
                title = "Book Details",
                onBack = onBackClick,
                actions = {
                    GlassIconButton(
                        icon = if (isFavorite) FeatherIcons.Heart else FeatherIcons.Bookmark,
                        contentDescription = "Favorite",
                        onClick = onFavoriteClick,
                        tint = if (isFavorite) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                },
            )
        },
        bottomBar = {
            if (downloadLinks.isNotEmpty()) {
                BookDownloadsBottomBar(
                    downloadLinks = downloadLinks,
                    onDownloadClick = onDownloadClick,
                )
            }
        },
    ) { paddingValues ->
        if (book == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues),
                contentAlignment = Alignment.Center,
            ) {
                if (isLoading) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                } else {
                    Text(
                        text = "Book details not found",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = Dimens.md, vertical = Dimens.sm),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                BookCoverPoster(
                    title = book.title.orEmpty(),
                    rawCoverUrl = book.cover,
                    originalCover = book.originalCover,
                )

                Spacer(modifier = Modifier.height(Dimens.md))

                Text(
                    text = book.title.orEmpty(),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (book.authors.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(Dimens.xxs))
                    Text(
                        text = "by ${book.authors.joinToString(", ")}",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                Spacer(modifier = Modifier.height(Dimens.md))

                BookStatsRow(
                    pageCount = book.pageCount,
                    publishedDate = book.publishedDate,
                    category = book.categories.firstOrNull(),
                    language = book.language,
                )

                Spacer(modifier = Modifier.height(Dimens.lg))

                book.description?.takeIf { it.isNotBlank() }?.let { description ->
                    AppCard(modifier = Modifier.fillMaxWidth()) {
                        BookDescriptionSection(
                            description = description,
                            isExpanded = isDescriptionExpanded,
                            onToggleExpanded = onToggleDescriptionExpanded,
                            note = book.descriptionNote(),
                        )
                    }
                    Spacer(modifier = Modifier.height(Dimens.md))
                }

                if (book.categories.isNotEmpty()) {
                    AppCard(modifier = Modifier.fillMaxWidth()) {
                        BookCategoriesSection(categories = book.categories)
                    }
                }
            }
        }
    }
}
