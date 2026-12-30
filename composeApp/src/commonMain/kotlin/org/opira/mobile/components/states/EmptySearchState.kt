package org.opira.mobile.components.states

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import compose.icons.FeatherIcons
import compose.icons.feathericons.BookOpen
import org.opira.mobile.theme.Dimens

private const val ICON_CONTAINER_ALPHA = 0.4f

@Composable
fun EmptySearchState(
    searchTerm: String,
    onClearSearch: () -> Unit,
    hasFilters: Boolean = false,
    onClearFilters: () -> Unit = {},
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(Dimens.lg),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = ICON_CONTAINER_ALPHA),
            modifier = Modifier.size(Dimens.iconSizeLarge)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = FeatherIcons.BookOpen,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(Dimens.xl)
                )
            }
        }
        Spacer(modifier = Modifier.height(Dimens.md))
        Text(
            text = if (searchTerm.isBlank() && !hasFilters) "No Books Available" else "No Books Found",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics {
                heading()
                liveRegion = LiveRegionMode.Polite
            },
        )
        Spacer(modifier = Modifier.height(Dimens.xs))
        Text(
            text = if (hasFilters) {
                "No book matches the search with these filters."
            } else if (searchTerm.isBlank()) {
                "The library database does not have any books listed at the moment."
            } else {
                "We couldn't find any books matching \"$searchTerm\". Try checking for spelling errors or searching by author."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        if (hasFilters) {
            Spacer(modifier = Modifier.height(Dimens.md))
            OutlinedButton(onClick = onClearFilters) {
                Text("Clear Filters")
            }
        } else if (searchTerm.isNotBlank()) {
            Spacer(modifier = Modifier.height(Dimens.md))
            OutlinedButton(onClick = onClearSearch) {
                Text("Clear Search")
            }
        }
    }
}
