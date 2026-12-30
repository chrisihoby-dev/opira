package org.opira.mobile.components.filters

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.opira.book.domain.model.book.model.BookFacets
import org.opira.book.domain.model.book.model.BookSearchFilters
import org.opira.book.domain.model.book.model.FacetOption
import org.opira.book.domain.model.book.model.FilterKind
import org.opira.book.domain.model.book.model.decadeOptions
import org.opira.book.domain.model.book.model.optionsFor
import org.opira.mobile.theme.Dimens

private const val ONE_BOOK = 1L

/** The height of the list under the tabs: about eight lines, the same for every group. */
private val FACET_LIST_HEIGHT = 360.dp

/** One group of the sheet: a title, its lines, and what choosing a line does. */
private class FacetGroup(val title: String, val options: List<FacetOption>, val onToggle: (String) -> Unit)

/**
 * The filters of a search with the counts, as a bottom sheet. Each tap changes the search at once (the list behind the
 * sheet follows), and the button at the bottom closes it with the number of books the filters leave.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FiltersSheet(
    facets: BookFacets,
    filters: BookSearchFilters,
    totalCount: Long,
    onToggle: (FilterKind, String) -> Unit,
    onToggleDecade: (Int) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
) {
    @Suppress("DEPRECATION")
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val groups = remember(facets, filters) {
        listOf(
            FacetGroup("Language", facets.optionsFor(FilterKind.LANGUAGE, filters)) { onToggle(FilterKind.LANGUAGE, it) },
            FacetGroup("Decade", facets.decadeOptions(filters)) { decade -> decade.toIntOrNull()?.let(onToggleDecade) },
            FacetGroup("Category", facets.optionsFor(FilterKind.CATEGORY, filters)) { onToggle(FilterKind.CATEGORY, it) },
            FacetGroup("Author", facets.optionsFor(FilterKind.AUTHOR, filters)) { onToggle(FilterKind.AUTHOR, it) },
        ).filter { it.options.isNotEmpty() }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Dimens.md),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Filters",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.semantics { heading() },
                )
                TextButton(onClick = onClear, enabled = !filters.isEmpty) { Text("Clear all") }
            }

            if (groups.isNotEmpty()) FacetPager(groups)

            Button(
                onClick = onDismiss,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(Dimens.md),
            ) {
                Text(if (totalCount == ONE_BOOK) "Show 1 book" else "Show $totalCount books")
            }
        }
    }
}

/**
 * The groups as tabs, each with how many of its values are chosen, over a pager: a tap on a tab or a swipe changes the
 * group. The pager has a fixed height so the sheet and its button do not jump between a long and a short group.
 */
@Composable
private fun FacetPager(groups: List<FacetGroup>) {
    val pagerState = rememberPagerState(pageCount = { groups.size })
    val scope = rememberCoroutineScope()
    val current = pagerState.currentPage.coerceIn(0, groups.lastIndex)

    PrimaryScrollableTabRow(selectedTabIndex = current, edgePadding = Dimens.md) {
        groups.forEachIndexed { index, group ->
            val chosen = group.options.count { it.selected }
            Tab(
                selected = index == current,
                onClick = { scope.launch { pagerState.animateScrollToPage(index) } },
                text = { Text(if (chosen == 0) group.title else "${group.title} ($chosen)") },
            )
        }
    }

    HorizontalPager(
        state = pagerState,
        modifier = Modifier
            .fillMaxWidth()
            .height(FACET_LIST_HEIGHT),
        key = { groups.getOrNull(it)?.title ?: it },
    ) { page ->
        val group = groups[page]
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = Dimens.md, vertical = Dimens.xs),
        ) {
            items(items = group.options, key = { it.value }) { option ->
                FacetRow(option = option, onToggle = { group.onToggle(option.value) })
            }
        }
    }
}

/** One line: a checkbox, the label, and how many books of the search have it. */
@Composable
private fun FacetRow(option: FacetOption, onToggle: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = Dimens.touchTarget)
            .toggleable(value = option.selected, role = Role.Checkbox, onValueChange = { onToggle() })
            .padding(vertical = Dimens.xxs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.xs),
    ) {
        Checkbox(checked = option.selected, onCheckedChange = null)
        Text(
            text = option.label,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        option.count?.let { count ->
            Text(
                text = "$count",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
