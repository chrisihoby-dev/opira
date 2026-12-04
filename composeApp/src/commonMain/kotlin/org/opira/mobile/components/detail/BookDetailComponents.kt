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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import compose.icons.FeatherIcons
import compose.icons.feathericons.BookOpen
import compose.icons.feathericons.Calendar
import compose.icons.feathericons.Cpu
import compose.icons.feathericons.Download
import compose.icons.feathericons.FileText
import compose.icons.feathericons.Globe
import compose.icons.feathericons.Tag
import org.opira.mobile.components.cards.LocalStackUrl
import org.opira.mobile.presentation.coverAddresses
import org.opira.mobile.theme.BookSpineShape
import org.opira.mobile.theme.Dimens
import org.opira.mobile.theme.OpiraBrandColors
import org.opira.mobile.theme.glassBorderColor
import org.opira.mobile.theme.glassSurfaceColor
import org.opira.mobile.theme.successColor

private const val AI_NOTE_FILL_ALPHA = 0.08f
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
private const val PLACEHOLDER_ALPHA = 0.5f
private const val EMERALD_BG_ALPHA = 0.12f
private const val EMERALD_BORDER_ALPHA = 0.45f

@Composable
fun BookCoverPoster(
    title: String,
    rawCoverUrl: String?,
    modifier: Modifier = Modifier,
    originalCover: String? = null,
) {
    // The copy on the stack's storage first, then the source's own link when the copy cannot be loaded.
    val addresses = coverAddresses(rawCoverUrl, originalCover, LocalStackUrl.current)
    var attempt by remember(addresses) { mutableIntStateOf(0) }
    val coverUrl = addresses.getOrNull(attempt)
    val hasCover = coverUrl != null
    var isLoading by remember(coverUrl) { mutableStateOf(hasCover) }
    var isError by remember(coverUrl) { mutableStateOf(!hasCover) }

    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        // Ambient radial Indigo/Violet glow backdrop behind the book cover
        Box(
            modifier = Modifier
                .size(GLOW_SIZE_DP.dp)
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            OpiraBrandColors.IndigoPrimary.copy(alpha = GLOW_ALPHA_PRIMARY),
                            OpiraBrandColors.VioletAccent.copy(alpha = GLOW_ALPHA_SECONDARY),
                            Color.Transparent,
                        )
                    )
                )
        )

        // Uncropped 3D physical book frame with spine curvature
        Box(
            modifier = Modifier
                .size(COVER_WIDTH_DP.dp, COVER_HEIGHT_DP.dp)
                .shadow(
                    elevation = COVER_ELEVATION_DP.dp,
                    shape = BookSpineShape,
                    clip = false,
                    ambientColor = OpiraBrandColors.IndigoPrimary,
                    spotColor = OpiraBrandColors.IndigoPrimary,
                )
                .clip(BookSpineShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                .border(COVER_BORDER_DP.dp, MaterialTheme.glassBorderColor, BookSpineShape)
                .padding(COVER_INNER_PADDING_DP.dp),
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
                    modifier = Modifier.size(Dimens.iconSizeLarge),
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
                        contentDescription = "No cover",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(Dimens.iconSizeLarge),
                    )
                }
            }
        }
    }
}

@Composable
fun BookStatsRow(
    pageCount: Int?,
    publishedDate: String?,
    category: String?,
    language: String? = null,
    modifier: Modifier = Modifier,
) {
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Dimens.xs, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(Dimens.xs),
    ) {
        pageCount?.let { count ->
            StatPill(
                icon = FeatherIcons.FileText,
                label = "$count pages",
            )
        }
        publishedDate?.let { date ->
            val year = extractYearFromDate(date)
            StatPill(
                icon = FeatherIcons.Calendar,
                label = year,
            )
        }
        language?.takeIf { it.isNotBlank() }?.let { lang ->
            StatPill(
                icon = FeatherIcons.Globe,
                label = lang.uppercase(),
            )
        }
        category?.let { cat ->
            StatPill(
                icon = FeatherIcons.Tag,
                label = cat,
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
            text = "Overview",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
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
            OutlinedButton(onClick = onToggleExpanded) {
                Text(if (isExpanded) "Show Less" else "Read More")
            }
        }
    }
}

/** A small pill that says the synopsis was written by AI. The web app shows the same words in the same indigo. */
@Composable
private fun DescriptionNote(text: String) {
    Surface(
        shape = CircleShape,
        color = OpiraBrandColors.IndigoPrimary.copy(alpha = AI_NOTE_FILL_ALPHA),
        border = BorderStroke(COVER_BORDER_DP.dp, OpiraBrandColors.IndigoPrimary.copy(alpha = AI_NOTE_BORDER_ALPHA)),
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
                tint = OpiraBrandColors.IndigoPrimary,
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = OpiraBrandColors.IndigoPrimary,
            )
        }
    }
}

@Composable
fun BookCategoriesSection(
    categories: List<String>,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = "Categories",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(Dimens.xs))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(Dimens.xs),
            verticalArrangement = Arrangement.spacedBy(Dimens.xs),
        ) {
            categories.forEach { category ->
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    border = BorderStroke(COVER_BORDER_DP.dp, MaterialTheme.glassBorderColor),
                ) {
                    Text(
                        text = category,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = Dimens.sm, vertical = Dimens.xs),
                    )
                }
            }
        }
    }
}

@Composable
fun BookDownloadsBottomBar(
    downloadLinks: Map<String, String>,
    onDownloadClick: (downloadUrl: String, formatName: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val emerald = MaterialTheme.successColor
    Surface(
        modifier = modifier,
        shadowElevation = Dimens.xs,
        color = MaterialTheme.glassSurfaceColor,
        border = BorderStroke(COVER_BORDER_DP.dp, MaterialTheme.glassBorderColor),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Dimens.md),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Dimens.xs),
            ) {
                Icon(
                    imageVector = FeatherIcons.Download,
                    contentDescription = null,
                    tint = emerald,
                    modifier = Modifier.size(Dimens.iconSizeSmall),
                )
                Text(
                    text = "Available Formats",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Spacer(modifier = Modifier.height(Dimens.sm))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Dimens.xs),
                verticalArrangement = Arrangement.spacedBy(Dimens.xs),
            ) {
                downloadLinks.forEach { (formatName, downloadUrl) ->
                    OutlinedButton(
                        onClick = { onDownloadClick(downloadUrl, formatName) },
                        border = BorderStroke(COVER_BORDER_DP.dp, emerald.copy(alpha = EMERALD_BORDER_ALPHA)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = emerald.copy(alpha = EMERALD_BG_ALPHA),
                            contentColor = emerald,
                        ),
                    ) {
                        Icon(
                            imageVector = FeatherIcons.Download,
                            contentDescription = null,
                            modifier = Modifier.size(Dimens.iconSizeSmall),
                        )
                        Spacer(modifier = Modifier.width(Dimens.xs))
                        Text(
                            text = formatName,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatPill(
    icon: ImageVector,
    label: String,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.glassSurfaceColor,
        border = BorderStroke(COVER_BORDER_DP.dp, MaterialTheme.glassBorderColor),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = Dimens.sm, vertical = Dimens.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Dimens.xxs),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(Dimens.iconSizeSmall),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun extractYearFromDate(input: String): String {
    val regex = Regex("""\b(1[0-9]{3}|2[0-9]{3})\b""")
    return regex.find(input)?.value ?: input
}
