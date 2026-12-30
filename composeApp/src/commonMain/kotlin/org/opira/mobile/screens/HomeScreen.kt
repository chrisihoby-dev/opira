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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import co.touchlab.kermit.Logger
import compose.icons.FeatherIcons
import compose.icons.feathericons.AlertTriangle
import compose.icons.feathericons.BookOpen
import org.koin.compose.viewmodel.koinViewModel
import org.opira.mobile.components.banners.WelcomeBanner
import org.opira.mobile.components.bar.AppTopBar
import org.opira.mobile.components.bar.BottomMenuBar
import org.opira.mobile.components.cards.AppCard
import org.opira.mobile.components.cards.BookTile
import org.opira.mobile.components.cards.BookTilePlaceholder
import org.opira.mobile.models.Account
import org.opira.mobile.models.AppRoute
import org.opira.mobile.models.Login
import org.opira.mobile.models.Notifications
import org.opira.mobile.models.items
import org.opira.mobile.models.navigateTo
import org.opira.mobile.presentation.HomeCatalog
import org.opira.mobile.presentation.HomeEffect
import org.opira.mobile.presentation.HomeIntent
import org.opira.mobile.presentation.HomeUiState
import org.opira.mobile.presentation.HomeViewModel
import org.opira.mobile.theme.Dimens
import org.opira.mobile.theme.warningColor
import org.opira.user.domain.core.User

/** Two columns on a phone, more on a tablet. */
private const val MIN_TILE_WIDTH_DP = 130
private const val PLACEHOLDER_COUNT = 6

@Composable
fun HomeScreen(navController: NavController) {
    val homeViewModel = koinViewModel<HomeViewModel>()
    val user by homeViewModel.connectedUser.collectAsState()
    val unreadNotificationsCount by homeViewModel.unreadNotificationsCount.collectAsState()
    val uiState by homeViewModel.uiState.collectAsState()
    val uriHandler = LocalUriHandler.current

    LaunchedEffect(homeViewModel) {
        homeViewModel.effects.collect { effect ->
            when (effect) {
                is HomeEffect.Navigate -> navController.navigateTo(effect.route)
                is HomeEffect.OpenLink -> try {
                    uriHandler.openUri(effect.url)
                } catch (e: IllegalArgumentException) {
                    Logger.w(e) { "No app can open ${effect.url}" }
                }
            }
        }
    }

    HomeContent(
        uiState = uiState,
        user = user,
        unreadNotificationsCount = unreadNotificationsCount,
        currentRoute = navController.currentDestination?.route,
        onIntent = homeViewModel::onIntent,
        onNavigate = navController::navigateTo,
    )
}

@Composable
fun HomeContent(
    uiState: HomeUiState,
    user: User?,
    unreadNotificationsCount: Int,
    currentRoute: String?,
    onIntent: (HomeIntent) -> Unit,
    onNavigate: (AppRoute) -> Unit,
) {
    val catalog = uiState.catalog
    Scaffold(
        topBar = {
            AppTopBar(
                title = "OPIRA",
                username = user?.username,
                unreadMessagesCount = 0,
                unreadNotificationsCount = unreadNotificationsCount,
                onLogin = { onNavigate(Login) },
                onNotificationsClick = { onNavigate(Notifications) },
                onProfileClick = { onNavigate(Account) },
            )
        },
        bottomBar = { BottomMenuBar(items, currentRoute, user != null, onItemClick = onNavigate) },
    ) { paddingValues ->
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = MIN_TILE_WIDTH_DP.dp),
            modifier = Modifier.fillMaxSize().padding(paddingValues),
            contentPadding = PaddingValues(Dimens.md),
            horizontalArrangement = Arrangement.spacedBy(Dimens.md),
            verticalArrangement = Arrangement.spacedBy(Dimens.md),
        ) {
            wide("welcome") {
                WelcomeBanner(
                    subjects = if (catalog is HomeCatalog.Ready) catalog.subjects else emptyList(),
                    isLoading = catalog is HomeCatalog.Loading,
                    onSearch = { onIntent(HomeIntent.StartSearch) },
                    onSubject = { onIntent(HomeIntent.OpenSubject(it)) },
                )
            }
            wide("catalog_title") { CatalogTitle(catalog) { onIntent(HomeIntent.SeeAllBooks) } }
            catalog(catalog, onIntent)
            wide("contact") { Contact { onIntent(HomeIntent.OpenIssues) } }
        }
    }
}

/** An item as wide as the screen. */
private fun LazyGridScope.wide(key: String, content: @Composable () -> Unit) {
    item(key = key, span = { GridItemSpan(maxLineSpan) }) { content() }
}

private fun LazyGridScope.catalog(catalog: HomeCatalog, onIntent: (HomeIntent) -> Unit) {
    when (catalog) {
        HomeCatalog.Loading -> items(PLACEHOLDER_COUNT) { BookTilePlaceholder() }
        is HomeCatalog.Ready -> items(items = catalog.books, key = { it.id }) { book ->
            BookTile(book = book, onClick = { onIntent(HomeIntent.OpenBook(book)) })
        }
        HomeCatalog.Empty -> wide("empty") {
            CatalogMessage(
                icon = FeatherIcons.BookOpen,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                title = "No books yet",
                text = "The catalog is empty. Books appear here once a collection has run.",
            )
        }
        HomeCatalog.Unreachable -> wide("unreachable") {
            CatalogMessage(
                icon = FeatherIcons.AlertTriangle,
                tint = MaterialTheme.warningColor,
                title = "The catalog cannot be reached",
                text = "Check your connection, then try again.",
                onRetry = { onIntent(HomeIntent.LoadCatalog) },
            )
        }
    }
}

@Composable
private fun CatalogTitle(catalog: HomeCatalog, onSeeAll: () -> Unit) {
    val isLoading = catalog is HomeCatalog.Loading
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = "From the catalog",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f).semantics {
                heading()
                liveRegion = LiveRegionMode.Polite
                if (isLoading) contentDescription = "From the catalog, loading the books"
            },
        )
        if (catalog is HomeCatalog.Ready && catalog.hasMore) {
            TextButton(onClick = onSeeAll) {
                Text("See all ${catalog.totalCount}", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun CatalogMessage(
    icon: ImageVector,
    tint: Color,
    title: String,
    text: String,
    onRetry: (() -> Unit)? = null,
) {
    AppCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = Dimens.md),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(Dimens.xl))
            Spacer(Modifier.height(Dimens.sm))
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(Dimens.xxs))
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            if (onRetry != null) {
                Spacer(Modifier.height(Dimens.sm))
                Button(onClick = onRetry) { Text("Try again", fontWeight = FontWeight.Bold) }
            }
        }
    }
}

@Composable
private fun Contact(onOpenIssues: () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = "A question or an idea?",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onClick = onOpenIssues) { Text("Open an issue on GitHub", fontWeight = FontWeight.Bold) }
    }
}
