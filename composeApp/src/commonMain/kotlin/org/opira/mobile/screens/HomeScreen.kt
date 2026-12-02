package org.opira.mobile.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.navigation.NavController
import org.koin.compose.viewmodel.koinViewModel
import org.opira.mobile.components.actions.QuickActionsRow
import org.opira.mobile.components.banners.HeroBanner
import org.opira.mobile.components.bar.AppTopBar
import org.opira.mobile.components.bar.BottomMenuBar
import org.opira.mobile.components.cards.AppCard
import org.opira.mobile.components.defaultAnnouncements
import org.opira.mobile.components.text.MarqueeTextLine
import org.opira.mobile.models.Account
import org.opira.mobile.models.Login
import org.opira.mobile.models.Notifications
import org.opira.mobile.models.items
import org.opira.mobile.models.navigateTo
import org.opira.mobile.presentation.HomeViewModel
import org.opira.mobile.theme.Dimens

private const val MARQUEE_SPEED_DP_PER_SEC = 48f

@Composable
fun HomeScreen(navController: NavController) {
    val homeViewModel = koinViewModel<HomeViewModel>()
    val user by homeViewModel.connectedUser.collectAsState()
    val unreadNotificationsCount by homeViewModel.unreadNotificationsCount.collectAsState()

    Scaffold(
        topBar = {
            AppTopBar(
                title = "OPIRA",
                username = user?.username,
                unreadMessagesCount = 0,
                unreadNotificationsCount = unreadNotificationsCount,
                onLogin = { navController.navigate(Login) },
                onNotificationsClick = { navController.navigate(Notifications) },
                onProfileClick = { navController.navigate(Account) },
            )
        },
        bottomBar = {
            BottomMenuBar(items, navController.currentDestination?.route, user != null) {
                navController.navigateTo(it)
            }
        },
    ) { paddingValues ->
        val announcementLabels = remember { defaultAnnouncements().map { it.label } }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(Dimens.md),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(Dimens.md),
            ) {
                item(key = "welcome_header") {
                    Text(
                        text = "Welcome to Opira",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(Dimens.xs))
                    Text(
                        text = "Your unified digital platform for discovering, organizing, and downloading books.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                // Visual hero and quick actions
                item(key = "hero_banner") { HeroBanner() }
                item(key = "quick_actions") { QuickActionsRow() }

                // Purpose
                item(key = "purpose_card") {
                    AppCard {
                        Text(
                            text = "Platform Overview",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.height(Dimens.sm))
                        Text(
                            text = "Opira brings together curated public-domain editions and global catalog metadata." +
                                " Search by title, author, or ISBN, inspect rich book overviews, and download" +
                                " available EPUB, Kindle, or PDF formats directly to your device.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                // Announcements / News
                item(key = "announcements_card") {
                    AppCard {
                        Text(
                            text = "📣 Announcements",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.height(Dimens.sm))
                        MarqueeTextLine(
                            items = announcementLabels,
                            separator = "   •   ",
                            speedDpPerSecond = MARQUEE_SPEED_DP_PER_SEC,
                        )
                    }
                }

                // Tips / How‑to
                item(key = "tips_card") {
                    AppCard {
                        Text(
                            text = "Tips & How‑to",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.height(Dimens.sm))
                        Column(verticalArrangement = Arrangement.spacedBy(Dimens.sm)) {
                            TipRow(
                                "🔎",
                                "Searching",
                                "Tap the Search tab in the bottom bar, then type a title, author, or keyword.",
                            )
                            TipRow("🎯", "Filters", "Use quick genre chips to narrow results in a single tap.")
                            TipRow("📖", "Details", "Open any book to view its full uncropped cover, stats, and synopsis.")
                            TipRow("⬇️", "Downloads", "Books with an emerald Download badge offer free eBook formats.")
                        }
                    }
                }

                // Contacts
                item(key = "contacts_card") {
                    AppCard {
                        Text(
                            text = "Contacts & Support",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.height(Dimens.sm))
                        Column(verticalArrangement = Arrangement.spacedBy(Dimens.sm)) {
                            ContactRow("✉️", "Email", "support@opira.app")
                            ContactRow("🕒", "Support hours", "Mon–Fri, 9:00–17:00 (UTC)")
                            ContactRow("👥", "Community", "Connect with readers and contributors across Opira.")
                        }
                    }
                }

                item(key = "bottom_spacer") { Spacer(Modifier.height(Dimens.md)) }
            }
        }
    }
}

@Composable
private fun TipRow(icon: String, title: String, description: String) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(Dimens.sm),
    ) {
        Text(icon, style = MaterialTheme.typography.titleMedium)
        Column {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ContactRow(icon: String, title: String, detail: String) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(Dimens.sm),
    ) {
        Text(icon, style = MaterialTheme.typography.titleMedium)
        Column {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
