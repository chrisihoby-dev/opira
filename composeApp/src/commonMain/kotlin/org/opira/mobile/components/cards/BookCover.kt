package org.opira.mobile.components.cards

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import compose.icons.FeatherIcons
import compose.icons.feathericons.BookOpen
import org.opira.mobile.presentation.coverAddresses
import org.opira.mobile.theme.Dimens

private const val PROGRESS_STROKE_WIDTH_DP = 2
private const val PLACEHOLDER_ALPHA = 0.5f

/**
 * A book's cover, whole: it is never cropped. The copy on the stack's storage first, then the source's own link when
 * the copy cannot be loaded, then a drawing.
 *
 * @param description what a screen reader says; `null` when the title is read next to the cover
 */
@Composable
fun BookCover(
    cover: String?,
    originalCover: String?,
    description: String?,
    modifier: Modifier = Modifier,
) {
    val addresses = coverAddresses(cover, originalCover, LocalStackUrl.current)
    var attempt by remember(addresses) { mutableIntStateOf(0) }
    val coverUrl = addresses.getOrNull(attempt)
    val hasCover = coverUrl != null
    var isLoading by remember(coverUrl) { mutableStateOf(hasCover) }
    var isError by remember(coverUrl) { mutableStateOf(!hasCover) }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        if (!isError) {
            AsyncImage(
                model = coverUrl,
                contentDescription = description,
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
                    contentDescription = description?.let { "No cover placeholder" },
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(Dimens.iconSizeMedium),
                )
            }
        }
    }
}
