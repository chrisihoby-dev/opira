package org.opira.mobile.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.navigation.NavController
import compose.icons.FeatherIcons
import compose.icons.feathericons.AlertTriangle
import compose.icons.feathericons.Search
import compose.icons.feathericons.X
import org.koin.compose.viewmodel.koinViewModel
import org.opira.book.domain.model.book.model.BookFacets
import org.opira.book.domain.model.book.model.BookSearchFilters
import org.opira.book.domain.model.book.model.BookSummaryItem
import org.opira.book.domain.model.book.model.FilterKind
import org.opira.book.domain.model.book.model.active
import org.opira.mobile.components.bar.AppTopBar
import org.opira.mobile.components.bar.BottomMenuBar
import org.opira.mobile.components.cards.BookCard
import org.opira.mobile.components.chips.SearchFiltersRow
import org.opira.mobile.components.filters.FiltersSheet
import org.opira.mobile.components.states.EmptySearchState
import org.opira.mobile.components.states.PageMessage
import org.opira.mobile.models.Account
import org.opira.mobile.models.AppRoute
import org.opira.mobile.models.Login
import org.opira.mobile.models.Notifications
import org.opira.mobile.models.detailRoute
import org.opira.mobile.models.items
import org.opira.mobile.models.navigateTo
import org.opira.mobile.presentation.BookSearchIntent
import org.opira.mobile.presentation.BookSearchViewModel
import org.opira.mobile.presentation.isAdmin
import org.opira.mobile.theme.Dimens
import org.opira.mobile.theme.warningColor
import org.opira.user.domain.core.User

private const val FIRST_ITEM_INDEX = 0
private const val PAGINATION_BUFFER_ITEMS = 1
private const val SINGLE_ITEM_COUNT = 1

@Composable
fun BookSearchScreen(
    navController: NavController,
    startTyping: Boolean = false,
    bookSearchViewModel: BookSearchViewModel = koinViewModel(),
) {
    val user by bookSearchViewModel.connectedUser.collectAsState()
    val unreadNotificationsCount by bookSearchViewModel.unreadNotificationsCount.collectAsState()
    val uiState by bookSearchViewModel.uiState.collectAsState()

    val books = uiState.booksWrapper?.books.orEmpty()
    val totalCount = uiState.booksWrapper?.totalCount ?: 0L
    val hasNextPage = uiState.booksWrapper?.hasNext ?: false

    BookSearchContent(
        startTyping = startTyping,
        searchTerm = uiState.searchQuery.searchTerm,
        answeredTerm = uiState.answeredQuery?.searchTerm.orEmpty(),
        books = books,
        totalCount = totalCount,
        hasNextPage = hasNextPage,
        isLoading = uiState.isLoading,
        failed = uiState.failed,
        nextPageFailed = uiState.nextPageFailed,
        user = user,
        unreadNotificationsCount = unreadNotificationsCount,
        currentRoute = navController.currentDestination?.route,
        onSearchTermChange = { bookSearchViewModel.onIntent(BookSearchIntent.UpdateQuery(it)) },
        onSearch = { bookSearchViewModel.onIntent(BookSearchIntent.ExecuteSearch) },
        onClearSearch = { bookSearchViewModel.onIntent(BookSearchIntent.ClearSearch) },
        facets = uiState.facets,
        filters = uiState.searchQuery.filters,
        filtersOpen = uiState.filtersOpen,
        onFilterIntent = bookSearchViewModel::onIntent,
        onLoadNextPage = { bookSearchViewModel.onIntent(BookSearchIntent.LoadNextPage) },
        onBookClick = { book -> navController.navigate(book.detailRoute()) },
        onLogin = { navController.navigate(Login) },
        onNotificationsClick = { navController.navigate(Notifications) },
        onNavigationRedirect = { route -> navController.navigateTo(route) },
    )
}

@Composable
@Suppress("LongParameterList", "CyclomaticComplexMethod")
fun BookSearchContent(
    startTyping: Boolean,
    searchTerm: String,
    answeredTerm: String,
    books: List<BookSummaryItem>,
    totalCount: Long,
    hasNextPage: Boolean,
    isLoading: Boolean,
    failed: Boolean,
    nextPageFailed: Boolean,
    user: User?,
    unreadNotificationsCount: Int,
    currentRoute: String?,
    onSearchTermChange: (String) -> Unit,
    onSearch: () -> Unit,
    onClearSearch: () -> Unit = {
        onSearchTermChange("")
        onSearch()
    },
    facets: BookFacets?,
    filters: BookSearchFilters,
    filtersOpen: Boolean,
    onFilterIntent: (BookSearchIntent) -> Unit,
    onLoadNextPage: () -> Unit,
    onBookClick: (BookSummaryItem) -> Unit,
    onLogin: () -> Unit,
    onNotificationsClick: () -> Unit,
    onNavigationRedirect: (AppRoute) -> Unit,
) {
    val keyboardController = LocalSoftwareKeyboardController.current
    val fieldFocus = remember { FocusRequester() }
    // Saved, so that coming back from a book does not open the keyboard again.
    var cursorWaits by rememberSaveable { mutableStateOf(startTyping) }
    LaunchedEffect(Unit) {
        if (cursorWaits) {
            cursorWaits = false
            fieldFocus.requestFocus()
        }
    }
    val listState = rememberLazyListState()
    val activeFilters = remember(filters, facets) { filters.active(facets) }
    val isAdmin = user?.isAdmin() == true

    LaunchedEffect(searchTerm) {
        if (books.isNotEmpty()) {
            listState.scrollToItem(FIRST_ITEM_INDEX)
        }
    }

    val shouldLoadMore by remember(hasNextPage, books.size) {
        derivedStateOf {
            val layoutInfo = listState.layoutInfo
            val totalItemsNumber = layoutInfo.totalItemsCount
            val lastVisibleItemIndex = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: FIRST_ITEM_INDEX
            hasNextPage &&
                totalItemsNumber > FIRST_ITEM_INDEX &&
                lastVisibleItemIndex >= totalItemsNumber - PAGINATION_BUFFER_ITEMS
        }
    }

    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore) {
            onLoadNextPage()
        }
    }

    Scaffold(
        topBar = {
            AppTopBar(
                title = "Book Catalog",
                username = user?.username,
                unreadNotificationsCount = unreadNotificationsCount,
                onLogin = onLogin,
                onNotificationsClick = onNotificationsClick,
                onProfileClick = { onNavigationRedirect(Account) },
            )
        },
        bottomBar = {
            BottomMenuBar(items, currentRoute, user != null) { route ->
                onNavigationRedirect(route)
            }
        },
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(Dimens.md),
        ) {
            // Integrated Pill Search Bar
            OutlinedTextField(
                value = searchTerm,
                onValueChange = onSearchTermChange,
                placeholder = { Text("Search by title, author, or ISBN...") },
                leadingIcon = {
                    Icon(
                        imageVector = FeatherIcons.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                trailingIcon = {
                    if (searchTerm.isNotEmpty()) {
                        IconButton(onClick = onClearSearch) {
                            Icon(
                                imageVector = FeatherIcons.X,
                                contentDescription = "Clear the search",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                singleLine = true,
                shape = CircleShape,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(fieldFocus)
                    .semantics { contentDescription = "Search the catalog" },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = {
                        keyboardController?.hide()
                        onSearch()
                    }
                ),
            )

            Spacer(modifier = Modifier.height(Dimens.xs))

            // The filters of the search, one tap to remove, and the categories of the results
            if (facets != null || activeFilters.isNotEmpty()) {
                SearchFiltersRow(
                    activeFilters = activeFilters,
                    suggestedCategories = facets?.categories.orEmpty(),
                    chosenCategories = filters.categories,
                    canOpenFilters = facets != null,
                    onOpenFilters = { onFilterIntent(BookSearchIntent.OpenFilters) },
                    onRemoveFilter = { onFilterIntent(BookSearchIntent.RemoveFilter(it)) },
                    onToggleCategory = { onFilterIntent(BookSearchIntent.ToggleFilter(FilterKind.CATEGORY, it)) },
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(modifier = Modifier.height(Dimens.xs))
            }

            if (isLoading && books.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    Spacer(modifier = Modifier.height(Dimens.md))
                    Text(
                        text = "Searching Opira catalog...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else if (failed) {
                Spacer(modifier = Modifier.height(Dimens.xs))
                PageMessage(
                    icon = FeatherIcons.AlertTriangle,
                    tint = MaterialTheme.warningColor,
                    title = "The catalog cannot be reached",
                    text = "Check your connection, then try again.",
                    onRetry = onSearch,
                )
            } else if (books.isEmpty()) {
                EmptySearchState(
                    searchTerm = answeredTerm,
                    onClearSearch = onClearSearch,
                    hasFilters = !filters.isEmpty,
                    onClearFilters = { onFilterIntent(BookSearchIntent.ClearFilters) },
                )
            } else {
                // Results summary header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = Dimens.xs),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (answeredTerm.isBlank()) {
                            if (totalCount > books.size) {
                                "Showing ${books.size} of $totalCount books"
                            } else {
                                "Showing ${books.size} books"
                            }
                        } else {
                            if (totalCount > books.size) {
                                "Showing ${books.size} of $totalCount results for \"$answeredTerm\""
                            } else {
                                "$totalCount result${if (totalCount > SINGLE_ITEM_COUNT) "s" else ""} for \"$answeredTerm\""
                            }
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }

                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(vertical = Dimens.xs),
                    verticalArrangement = Arrangement.spacedBy(Dimens.sm),
                ) {
                    items(
                        items = books,
                        key = { bookItem -> bookItem.id },
                    ) { bookItem ->
                        BookCard(
                            book = bookItem,
                            isAdmin = isAdmin,
                            onClick = { onBookClick(bookItem) },
                        )
                    }

                    if (nextPageFailed) {
                        item(key = "next_page_failed") {
                            PageMessage(
                                icon = FeatherIcons.AlertTriangle,
                                tint = MaterialTheme.warningColor,
                                title = "The next books cannot be loaded",
                                text = "Check your connection, then try again.",
                                onRetry = onLoadNextPage,
                            )
                        }
                    } else if (hasNextPage) {
                        item(key = "loading_indicator") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = Dimens.md),
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                CircularProgressIndicator()
                            }
                        }
                    }
                }
            }
        }

        if (filtersOpen && facets != null) {
            FiltersSheet(
                facets = facets,
                filters = filters,
                totalCount = totalCount,
                onToggle = { kind, value -> onFilterIntent(BookSearchIntent.ToggleFilter(kind, value)) },
                onToggleDecade = { onFilterIntent(BookSearchIntent.ToggleDecade(it)) },
                onClear = { onFilterIntent(BookSearchIntent.ClearFilters) },
                onDismiss = { onFilterIntent(BookSearchIntent.CloseFilters) },
            )
        }
    }
}
