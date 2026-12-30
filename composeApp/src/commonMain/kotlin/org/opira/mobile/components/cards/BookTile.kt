package org.opira.mobile.components.cards

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import compose.icons.FeatherIcons
import compose.icons.feathericons.Download
import org.opira.book.domain.model.book.model.BookSummaryItem
import org.opira.mobile.theme.Dimens
import org.opira.mobile.theme.successColor

private const val COVER_RATIO = 2f / 3f
private const val COVER_BORDER_DP = 1
private const val COVER_PADDING_DP = 10
private const val MAX_TITLE_LINES = 2
private const val DOWNLOAD_ICON_SIZE_DP = 14
private const val PLACEHOLDER_TITLE_HEIGHT_DP = 14
private const val PLACEHOLDER_AUTHOR_HEIGHT_DP = 11
private const val PLACEHOLDER_TITLE_WIDTH = 0.9f
private const val PLACEHOLDER_AUTHOR_WIDTH = 0.55f

/** A book in a grid: its whole cover in a frame of a fixed shape, then the title, the authors and the free download. */
@Composable
fun BookTile(book: BookSummaryItem, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick, role = Role.Button),
        verticalArrangement = Arrangement.spacedBy(Dimens.xxs),
    ) {
        CoverFrame {
            BookCover(
                cover = book.cover,
                originalCover = book.originalCover,
                description = null,
                modifier = Modifier.matchParentSize().padding(COVER_PADDING_DP.dp),
            )
        }
        Text(
            text = book.title ?: "Untitled",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = MAX_TITLE_LINES,
            overflow = TextOverflow.Ellipsis,
        )
        if (book.authors.isNotEmpty()) {
            Text(
                text = book.authors.joinToString(", "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (!book.downloadLinks.isNullOrEmpty()) FreeDownload()
    }
}

/** The place of a [BookTile] while the books load. */
@Composable
fun BookTilePlaceholder(modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(Dimens.xs)) {
        CoverFrame {}
        PlaceholderLine(PLACEHOLDER_TITLE_WIDTH, PLACEHOLDER_TITLE_HEIGHT_DP)
        PlaceholderLine(PLACEHOLDER_AUTHOR_WIDTH, PLACEHOLDER_AUTHOR_HEIGHT_DP)
    }
}

@Composable
private fun CoverFrame(content: @Composable BoxScope.() -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(COVER_RATIO)
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .border(COVER_BORDER_DP.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium),
        content = content,
    )
}

@Composable
private fun PlaceholderLine(width: Float, height: Int) {
    Spacer(
        modifier = Modifier
            .fillMaxWidth(width)
            .height(height.dp)
            .clip(MaterialTheme.shapes.extraSmall)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
    )
}

@Composable
private fun FreeDownload() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.xxs),
    ) {
        Icon(
            imageVector = FeatherIcons.Download,
            contentDescription = null,
            tint = MaterialTheme.successColor,
            modifier = Modifier.size(DOWNLOAD_ICON_SIZE_DP.dp),
        )
        Text(
            text = "Free download",
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.successColor,
        )
    }
}
