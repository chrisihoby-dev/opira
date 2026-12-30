package org.opira.mobile.components.cards

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Arrangement.spacedBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import compose.icons.FeatherIcons
import compose.icons.feathericons.BookOpen
import compose.icons.feathericons.Download
import org.opira.book.domain.model.book.model.BookSummaryItem
import org.opira.mobile.presentation.coverAddresses
import org.opira.mobile.theme.BookSpineShape
import org.opira.mobile.theme.Dimens
import org.opira.mobile.theme.glassBorderColor
import org.opira.mobile.theme.successColor
import org.opira.mobile.theme.successContainerColor

private const val COVER_WIDTH_DP = 88
private const val COVER_HEIGHT_DP = 128
private const val COVER_ELEVATION_DP = 6
private const val COVER_BORDER_DP = 1
private const val COVER_PADDING_DP = 4
private const val PROGRESS_STROKE_WIDTH_DP = 2
private const val MAX_TITLE_LINES = 2
private const val MAX_AUTHOR_LINES = 1
private const val MAX_CATEGORIES_TO_SHOW = 3
private const val BADGE_BORDER_ALPHA = 0.35f
private const val BADGE_ICON_SIZE_DP = 12
private const val PLACEHOLDER_ALPHA = 0.5f

@Composable
fun BookCard(
    book: BookSummaryItem,
    isAdmin: Boolean = false,
    onClick: () -> Unit = {},
) {
    AppCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Dimens.xs, vertical = Dimens.xxs),
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier.padding(Dimens.xs),
            verticalAlignment = Alignment.Top,
        ) {
            BookCardCover(
                rawCoverUrl = book.cover,
                originalCover = book.originalCover,
                title = book.title.orEmpty(),
            )

            Spacer(modifier = Modifier.width(Dimens.md))

            BookCardMetadata(
                book = book,
                isAdmin = isAdmin,
            )
        }
    }
}

@Composable
private fun BookCardCover(
    rawCoverUrl: String?,
    originalCover: String?,
    title: String,
) {
    // The copy on the stack's storage first, then the source's own link when the copy cannot be loaded.
    val addresses = coverAddresses(rawCoverUrl, originalCover, LocalStackUrl.current)
    var attempt by remember(addresses) { mutableIntStateOf(0) }
    val coverUrl = addresses.getOrNull(attempt)
    val hasCover = coverUrl != null
    var isLoading by remember(coverUrl) { mutableStateOf(hasCover) }
    var isError by remember(coverUrl) { mutableStateOf(!hasCover) }

    Box(
        modifier = Modifier
            .size(COVER_WIDTH_DP.dp, COVER_HEIGHT_DP.dp)
            .shadow(
                elevation = COVER_ELEVATION_DP.dp,
                shape = BookSpineShape,
                clip = false,
                ambientColor = MaterialTheme.colorScheme.primary,
                spotColor = MaterialTheme.colorScheme.primary,
            )
            .clip(BookSpineShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .border(COVER_BORDER_DP.dp, MaterialTheme.glassBorderColor, BookSpineShape)
            .padding(COVER_PADDING_DP.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (!isError) {
            AsyncImage(
                model = coverUrl,
                contentDescription = "$title cover",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit,
                onLoading = {
                    isLoading = true
                    isError = false
                },
                onSuccess = {
                    isLoading = false
                    isError = false
                },
                onError = {
                    if (attempt < addresses.lastIndex) {
                        attempt++
                    } else {
                        isLoading = false
                        isError = true
                    }
                },
            )
        }

        if (isLoading) {
            CircularProgressIndicator(
                modifier = Modifier.size(Dimens.iconSizeMedium),
                strokeWidth = PROGRESS_STROKE_WIDTH_DP.dp,
                color = MaterialTheme.colorScheme.primary,
            )
        }

        if (isError) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = PLACEHOLDER_ALPHA)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = FeatherIcons.BookOpen,
                    contentDescription = "No cover placeholder",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(Dimens.iconSizeMedium),
                )
            }
        }
    }
}

@Composable
private fun BookCardMetadata(
    book: BookSummaryItem,
    isAdmin: Boolean,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Dimens.xxs),
    ) {
        BookCardStatusBadges(
            downloadLinks = book.downloadLinks,
            source = book.source,
            isAdmin = isAdmin,
        )

        Text(
            text = book.title.orEmpty(),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = MAX_TITLE_LINES,
            overflow = TextOverflow.Ellipsis,
        )

        if (book.authors.isNotEmpty()) {
            Text(
                text = "by ${book.authors.joinToString(", ")}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = MAX_AUTHOR_LINES,
                overflow = TextOverflow.Ellipsis,
            )
        }

        val detailsText = buildDetailsText(book.publishedDate, book.pageCount)
        if (detailsText.isNotBlank()) {
            Text(
                text = detailsText,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (book.categories.isNotEmpty()) {
            Spacer(modifier = Modifier.height(Dimens.xxs))
            FlowRow(
                horizontalArrangement = spacedBy(Dimens.xs),
                verticalArrangement = spacedBy(Dimens.xxs),
            ) {
                book.categories.take(MAX_CATEGORIES_TO_SHOW).forEach { category ->
                    CategoryBadge(text = category)
                }
            }
        }
    }
}

@Composable
private fun BookCardStatusBadges(
    downloadLinks: Map<String, String>?,
    source: String,
    isAdmin: Boolean,
) {
    val hasDownloadLinks = !downloadLinks.isNullOrEmpty()
    val showAdminSource = isAdmin && source.isNotBlank()
    if (hasDownloadLinks || showAdminSource) {
        Row(
            horizontalArrangement = spacedBy(Dimens.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (hasDownloadLinks) {
                DownloadAvailableBadge()
            }
            if (showAdminSource) {
                SourceBadge(source = source)
            }
        }
    }
}

private fun buildDetailsText(publishedDate: String?, pageCount: Int?): String = buildList {
    publishedDate?.let { pd ->
        val year = extractYear(pd) ?: pd
        add(year)
    }
    pageCount?.let { pc ->
        add(formatPages(pc))
    }
}.joinToString("  •  ")

@Composable
private fun DownloadAvailableBadge() {
    val success = MaterialTheme.successColor
    Row(
        modifier = Modifier
            .clip(MaterialTheme.shapes.extraSmall)
            .background(MaterialTheme.successContainerColor)
            .border(COVER_BORDER_DP.dp, success.copy(alpha = BADGE_BORDER_ALPHA), MaterialTheme.shapes.extraSmall)
            .padding(horizontal = Dimens.xs, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = spacedBy(Dimens.xxs),
    ) {
        Icon(
            imageVector = FeatherIcons.Download,
            contentDescription = null,
            tint = success,
            modifier = Modifier.size(BADGE_ICON_SIZE_DP.dp),
        )
        Text(
            text = "Download",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = success,
        )
    }
}

@Composable
private fun SourceBadge(source: String) {
    val isApi = source.equals("API", ignoreCase = true)
    val colors = MaterialTheme.colorScheme
    val background = if (isApi) colors.primaryContainer else colors.secondaryContainer
    val content = if (isApi) colors.onPrimaryContainer else colors.onSecondaryContainer
    val label = if (isApi) "API" else "Web"
    Box(
        modifier = Modifier
            .clip(MaterialTheme.shapes.extraSmall)
            .background(background)
            .border(COVER_BORDER_DP.dp, content.copy(alpha = BADGE_BORDER_ALPHA), MaterialTheme.shapes.extraSmall)
            .padding(horizontal = Dimens.xs, vertical = 2.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = content,
        )
    }
}

@Composable
private fun CategoryBadge(text: String) {
    Box(
        modifier = Modifier
            .clip(MaterialTheme.shapes.small)
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .padding(horizontal = Dimens.xs, vertical = Dimens.xxs),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
        )
    }
}

private fun extractYear(input: String): String? {
    val regex = Regex("""\b(1[0-9]{3}|2[0-9]{3})\b""")
    return regex.find(input)?.value
}

private fun formatPages(count: Int): String {
    val abs = kotlin.math.abs(count)
    val unit = if (abs == 1) "page" else "pages"
    return "$abs $unit"
}
