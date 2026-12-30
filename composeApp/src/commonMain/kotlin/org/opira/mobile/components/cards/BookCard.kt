package org.opira.mobile.components.cards

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.opira.book.domain.model.book.model.BookSummaryItem
import org.opira.mobile.presentation.factsLine
import org.opira.mobile.theme.BookSpineShape
import org.opira.mobile.theme.Dimens
import org.opira.mobile.theme.glassBorderColor

private const val COVER_WIDTH_DP = 88
private const val COVER_HEIGHT_DP = 128
private const val COVER_ELEVATION_DP = 6
private const val COVER_BORDER_DP = 1
private const val COVER_PADDING_DP = 4
private const val MAX_TITLE_LINES = 2
private const val MAX_SUBJECT_LINES = 2
private const val BADGE_BORDER_ALPHA = 0.35f

/**
 * A book in the search results. The web app's card gives the same information in the same order: the cover, the title,
 * the authors, the year with the length and the language, the subjects, the free download, and the source for an admin.
 */
@Composable
fun BookCard(
    book: BookSummaryItem,
    isAdmin: Boolean = false,
    onClick: () -> Unit = {},
) {
    AppCard(modifier = Modifier.fillMaxWidth(), onClick = onClick) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(Dimens.md),
            verticalAlignment = Alignment.Top,
        ) {
            BookCardCover(
                rawCoverUrl = book.cover,
                originalCover = book.originalCover,
                title = book.title.orEmpty(),
            )
            BookCardMetadata(book = book, isAdmin = isAdmin)
        }
    }
}

@Composable
private fun BookCardCover(
    rawCoverUrl: String?,
    originalCover: String?,
    title: String,
) {
    BookCover(
        cover = rawCoverUrl,
        originalCover = originalCover,
        description = "$title cover",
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
    )
}

@Composable
private fun BookCardMetadata(book: BookSummaryItem, isAdmin: Boolean) {
    val source = book.source.takeIf { isAdmin && it.isNotBlank() }
    val hasDownload = !book.downloadLinks.isNullOrEmpty()

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Dimens.xxs),
    ) {
        Text(
            text = book.title ?: "Untitled",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = MAX_TITLE_LINES,
            overflow = TextOverflow.Ellipsis,
        )
        BookCardLine(book.authors.joinToString(", "))
        BookCardLine(book.factsLine())
        BookCardLine(book.categories.joinToString(", "), maxLines = MAX_SUBJECT_LINES)

        if (hasDownload || source != null) {
            Row(
                modifier = Modifier.padding(top = Dimens.xxs),
                horizontalArrangement = Arrangement.spacedBy(Dimens.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (hasDownload) FreeDownload()
                source?.let { SourceBadge(it) }
            }
        }
    }
}

/** One line of what is known about the book; nothing at all when it is not known. */
@Composable
private fun BookCardLine(text: String, maxLines: Int = 1) {
    if (text.isBlank()) return
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun SourceBadge(source: String) {
    val isApi = source.equals("API", ignoreCase = true)
    val colors = MaterialTheme.colorScheme
    val background = if (isApi) colors.primaryContainer else colors.secondaryContainer
    val content = if (isApi) colors.onPrimaryContainer else colors.onSecondaryContainer
    Text(
        text = if (isApi) "API" else "Web",
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        color = content,
        modifier = Modifier
            .clip(MaterialTheme.shapes.extraSmall)
            .background(background)
            .border(COVER_BORDER_DP.dp, content.copy(alpha = BADGE_BORDER_ALPHA), MaterialTheme.shapes.extraSmall)
            .padding(horizontal = Dimens.xs, vertical = 2.dp),
    )
}
