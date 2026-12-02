package org.opira.mobile.components.chips

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import compose.icons.FeatherIcons
import compose.icons.feathericons.Sliders
import compose.icons.feathericons.X
import org.opira.book.domain.model.book.model.ActiveFilter
import org.opira.book.domain.model.book.model.FacetBucket
import org.opira.mobile.theme.Dimens

/** How many of the most common categories of the results are offered as one-tap chips. */
private const val SUGGESTED_CATEGORY_COUNT = 8

private fun ActiveFilter.chipKey(): String = when (this) {
    is ActiveFilter.Value -> "active:$kind:$value"
    is ActiveFilter.Years -> "active:years"
}

/**
 * One row above the results: the button that opens the filters, the filters the search has (tap one to remove it),
 * then the most common categories of the results, one tap to narrow by one.
 *
 * @param suggestedCategories the category counts of the current search; the ones already chosen are left out
 * @param chosenCategories the category keys of the active filters
 * @param canOpenFilters whether there is anything to choose from: without the counts (the server could not compute them)
 * only the chips of the filters already chosen are shown, so they can still be removed
 */
@Composable
fun SearchFiltersRow(
    activeFilters: List<ActiveFilter>,
    suggestedCategories: List<FacetBucket>,
    chosenCategories: Set<String>,
    canOpenFilters: Boolean,
    onOpenFilters: () -> Unit,
    onRemoveFilter: (ActiveFilter) -> Unit,
    onToggleCategory: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val offered = suggestedCategories.filter { it.value !in chosenCategories }.take(SUGGESTED_CATEGORY_COUNT)
    LazyRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(Dimens.xs),
        contentPadding = PaddingValues(horizontal = Dimens.xxs),
    ) {
        if (canOpenFilters) item(key = "filters-button") {
            AssistChip(
                onClick = onOpenFilters,
                label = { Text(if (activeFilters.isEmpty()) "Filters" else "Filters (${activeFilters.size})") },
                leadingIcon = {
                    Icon(
                        imageVector = FeatherIcons.Sliders,
                        contentDescription = null,
                        modifier = Modifier.size(Dimens.iconSizeSmall),
                    )
                },
            )
        }
        items(items = activeFilters, key = { it.chipKey() }) { filter ->
            InputChip(
                selected = true,
                onClick = { onRemoveFilter(filter) },
                label = { Text(filter.label) },
                trailingIcon = {
                    Icon(
                        imageVector = FeatherIcons.X,
                        contentDescription = "Remove filter ${filter.label}",
                        modifier = Modifier.size(Dimens.iconSizeSmall),
                    )
                },
            )
        }
        items(items = offered, key = { "category:${it.value}" }) { bucket ->
            FilterChip(
                selected = false,
                onClick = { onToggleCategory(bucket.value) },
                label = { Text(bucket.label) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
            )
        }
    }
}
