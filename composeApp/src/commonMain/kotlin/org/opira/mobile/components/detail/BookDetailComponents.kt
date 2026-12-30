package org.opira.mobile.components.detail

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Button
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.SuggestionChipDefaults
import androidx.compose.material3.TextButton
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import org.opira.mobile.components.cards.BookCover
import org.opira.mobile.components.cards.FreeDownload
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import compose.icons.FeatherIcons
import compose.icons.feathericons.Cpu
import org.opira.mobile.theme.BookSpineShape
import org.opira.mobile.theme.Dimens
import org.opira.mobile.theme.glassBorderColor
import org.opira.mobile.theme.glassSurfaceColor

private const val AI_NOTE_BORDER_ALPHA = 0.25f
private const val AI_NOTE_ICON_DP = 14
private const val COVER_WIDTH_DP = 168
private const val COVER_HEIGHT_DP = 242
private const val GLOW_SIZE_DP = 220
private const val COVER_ELEVATION_DP = 14
private const val COVER_BORDER_DP = 1
private const val COVER_INNER_PADDING_DP = 6
private const val MAX_DESCRIPTION_COLLAPSED_LINES = 4
private const val MAX_DESCRIPTION_PREVIEW_LENGTH = 180
private const val GLOW_ALPHA_PRIMARY = 0.24f
private const val GLOW_ALPHA_SECONDARY = 0.14f

/** The book's whole cover, with its spine, over a soft light in the app's blue and teal. */
@Composable
fun BookCoverPoster(cover: String?, originalCover: String?, modifier: Modifier = Modifier) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .size(GLOW_SIZE_DP.dp)
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.primary.copy(alpha = GLOW_ALPHA_PRIMARY),
                            MaterialTheme.colorScheme.secondary.copy(alpha = GLOW_ALPHA_SECONDARY),
                            Color.Transparent,
                        )
                    )
                )
        )
        BookCover(
            cover = cover,
            originalCover = originalCover,
            description = null,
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
                .padding(COVER_INNER_PADDING_DP.dp),
        )
    }
}

/** The subjects of a book; each opens the search on the books that share it. */
@Composable
fun BookSubjects(subjects: List<String>, onSubject: (String) -> Unit, modifier: Modifier = Modifier) {
    if (subjects.isEmpty()) return
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Dimens.xs, Alignment.CenterHorizontally),
    ) {
        subjects.forEach { subject ->
            SuggestionChip(
                onClick = { onSubject(subject) },
                label = { Text(subject, fontWeight = FontWeight.SemiBold) },
                shape = CircleShape,
                colors = SuggestionChipDefaults.suggestionChipColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    labelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ),
                border = null,
            )
        }
    }
}

@Composable
fun BookDescriptionSection(
    description: String,
    isExpanded: Boolean,
    onToggleExpanded: () -> Unit,
    modifier: Modifier = Modifier,
    note: String? = null,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = "Synopsis",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(modifier = Modifier.height(Dimens.xs))
        Text(
            text = description,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = if (isExpanded) Int.MAX_VALUE else MAX_DESCRIPTION_COLLAPSED_LINES,
            overflow = TextOverflow.Ellipsis,
        )
        note?.let {
            Spacer(modifier = Modifier.height(Dimens.xs))
            DescriptionNote(text = it)
        }
        if (description.length > MAX_DESCRIPTION_PREVIEW_LENGTH) {
            Spacer(modifier = Modifier.height(Dimens.xxs))
            TextButton(onClick = onToggleExpanded) {
                Text(if (isExpanded) "Show less" else "Read more", fontWeight = FontWeight.Bold)
            }
        }
    }
}

/** A small pill that says the synopsis was written by AI. The web app shows the same words in the same blue. */
@Composable
private fun DescriptionNote(text: String) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primaryContainer,
        border = BorderStroke(COVER_BORDER_DP.dp, MaterialTheme.colorScheme.primary.copy(alpha = AI_NOTE_BORDER_ALPHA)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = Dimens.sm, vertical = Dimens.xxs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Dimens.xxs),
        ) {
            Icon(
                imageVector = FeatherIcons.Cpu,
                contentDescription = null,
                modifier = Modifier.size(AI_NOTE_ICON_DP.dp),
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
    }
}

/** The formats a book can be downloaded in, always in view at the bottom of its page. */
@Composable
fun BookDownloadsBottomBar(
    downloadLinks: Map<String, String>,
    modifier: Modifier = Modifier,
    onDownloadClick: (downloadUrl: String, formatName: String) -> Unit,
) {
    Surface(
        modifier = modifier,
        shadowElevation = Dimens.xs,
        color = MaterialTheme.glassSurfaceColor,
        border = BorderStroke(COVER_BORDER_DP.dp, MaterialTheme.glassBorderColor),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = Dimens.md, vertical = Dimens.sm)) {
            FreeDownload()
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Dimens.xs),
            ) {
                downloadLinks.forEach { (formatName, downloadUrl) ->
                    Button(
                        onClick = { onDownloadClick(downloadUrl, formatName) },
                        modifier = Modifier.semantics { contentDescription = "Download as $formatName" },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ),
                        contentPadding = PaddingValues(horizontal = Dimens.md, vertical = Dimens.xs),
                    ) {
                        Text(text = formatName, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }
            }
        }
    }
}
