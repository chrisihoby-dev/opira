package org.opira.mobile.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import compose.icons.FeatherIcons
import compose.icons.feathericons.Bell
import compose.icons.feathericons.Check
import compose.icons.feathericons.Info
import compose.icons.feathericons.LogOut
import compose.icons.feathericons.Mail
import compose.icons.feathericons.Moon
import compose.icons.feathericons.Shield
import compose.icons.feathericons.Smartphone
import compose.icons.feathericons.Sun
import compose.icons.feathericons.User
import org.koin.compose.viewmodel.koinViewModel
import org.opira.mobile.components.InfoRow
import org.opira.mobile.components.InfoSection
import org.opira.mobile.components.bar.BottomMenuBar
import org.opira.mobile.components.bar.OpiraDetailTopBar
import org.opira.mobile.components.cards.AppCard
import org.opira.mobile.models.AppRoute
import org.opira.mobile.models.Home
import org.opira.mobile.models.Login
import org.opira.mobile.models.items
import org.opira.mobile.models.navigateTo
import org.opira.mobile.presentation.SettingsEffect
import org.opira.mobile.presentation.SettingsIntent
import org.opira.mobile.presentation.SettingsUiState
import org.opira.mobile.presentation.SettingsViewModel
import org.opira.mobile.theme.Dimens
import org.opira.mobile.theme.LocalDarkTheme
import org.opira.mobile.theme.ThemeMode
import org.opira.user.domain.core.User

private const val APP_ENGINE = "Compose Multiplatform MVI"
private const val PROGRESS_STROKE_WIDTH_DP = 2
private const val LOGOUT_BORDER_WIDTH_DP = 1

@Composable
fun SettingsScreen(
    navController: NavController,
    settingsViewModel: SettingsViewModel = koinViewModel(),
) {
    val user by settingsViewModel.userProfile.collectAsState()
    val uiState by settingsViewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(settingsViewModel) {
        settingsViewModel.effects.collect { effect ->
            when (effect) {
                is SettingsEffect.ShowSnackbar -> {
                    snackbarHostState.showSnackbar(effect.message)
                }

                SettingsEffect.NavigateToLogin -> {
                    navController.navigate(Login) {
                        popUpTo(Home) { inclusive = false }
                    }
                }
            }
        }
    }

    SettingsContent(
        uiState = uiState,
        user = user,
        currentRoute = navController.currentDestination?.route,
        snackbarHostState = snackbarHostState,
        onNavigateBack = { navController.popBackStack() },
        onNavigateToRoute = { navController.navigateTo(it) },
        onNavigateToLogin = { navController.navigate(Login) },
        onIntent = settingsViewModel::onIntent,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsContent(
    uiState: SettingsUiState,
    user: User?,
    currentRoute: String?,
    snackbarHostState: SnackbarHostState,
    onNavigateBack: () -> Unit,
    onNavigateToRoute: (AppRoute) -> Unit,
    onNavigateToLogin: () -> Unit,
    onIntent: (SettingsIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            OpiraDetailTopBar(
                title = "Settings",
                onBack = onNavigateBack,
            )
        },
        bottomBar = {
            BottomMenuBar(items, currentRoute, user != null) {
                onNavigateToRoute(it)
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(Dimens.md),
            verticalArrangement = Arrangement.spacedBy(Dimens.md),
        ) {
            // Connected Account or Guest Banner
            if (user != null) {
                InfoSection(title = "Connected Account") {
                    InfoRow(
                        icon = FeatherIcons.User,
                        label = "Username",
                        value = user.username ?: "Not set",
                    )
                    InfoRow(
                        icon = FeatherIcons.Mail,
                        label = "Email",
                        value = user.email ?: "Not set",
                    )
                    if (user.roles.isNotEmpty()) {
                        InfoRow(
                            icon = FeatherIcons.Shield,
                            label = "Role",
                            value = user.roles.first().uppercase(),
                        )
                    }
                }
            } else {
                AppCard {
                    Text(
                        text = "Guest Session",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(modifier = Modifier.height(Dimens.xs))
                    Text(
                        text = "Sign in to synchronize your theme preferences, notification settings, and reading progress.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(Dimens.md))
                    OutlinedButton(
                        onClick = onNavigateToLogin,
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                    ) {
                        Icon(FeatherIcons.User, contentDescription = null, modifier = Modifier.size(Dimens.iconSizeSmall))
                        Spacer(modifier = Modifier.width(Dimens.xs))
                        Text("Sign In / Register")
                    }
                }
            }

            // Appearance & Theme Section
            val isDark = LocalDarkTheme.current
            InfoSection(title = "Appearance & Theme") {
                Text(
                    text = "Theme Preference",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Dimens.xs),
                ) {
                    ThemeModeChip(
                        selected = uiState.themeMode == ThemeMode.SYSTEM,
                        onClick = { onIntent(SettingsIntent.SetThemeMode(ThemeMode.SYSTEM)) },
                        label = "System",
                        leadingIcon = FeatherIcons.Smartphone,
                        modifier = Modifier.weight(1f),
                    )
                    ThemeModeChip(
                        selected = uiState.themeMode == ThemeMode.LIGHT,
                        onClick = { onIntent(SettingsIntent.SetThemeMode(ThemeMode.LIGHT)) },
                        label = "Light",
                        leadingIcon = FeatherIcons.Sun,
                        modifier = Modifier.weight(1f),
                    )
                    ThemeModeChip(
                        selected = uiState.themeMode == ThemeMode.DARK,
                        onClick = { onIntent(SettingsIntent.SetThemeMode(ThemeMode.DARK)) },
                        label = "Dark",
                        leadingIcon = FeatherIcons.Moon,
                        modifier = Modifier.weight(1f),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Dimens.md),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = FeatherIcons.Moon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(Dimens.iconSizeSmall),
                        )
                        Column {
                            Text("Dark Mode", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                text = if (uiState.themeMode == ThemeMode.SYSTEM) {
                                    "System preference active"
                                } else if (isDark) {
                                    "Dark mode enabled"
                                } else {
                                    "Light mode enabled"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Switch(
                        checked = isDark,
                        onCheckedChange = { onIntent(SettingsIntent.ToggleDarkMode(isDark)) },
                    )
                }
            }

            // Push Notifications Section
            InfoSection(title = "Notifications") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Dimens.md),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = FeatherIcons.Bell,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(Dimens.iconSizeSmall),
                        )
                        Column {
                            Text("Push Notifications", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                text = if (user == null) {
                                    "Sign in to configure push notifications"
                                } else {
                                    "Receive book recommendations and system alerts"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (uiState.isUpdatingNotifications) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(Dimens.iconSizeMedium),
                            strokeWidth = PROGRESS_STROKE_WIDTH_DP.dp,
                        )
                    } else {
                        Switch(
                            checked = uiState.notificationsEnabled,
                            enabled = user != null,
                            onCheckedChange = { onIntent(SettingsIntent.ToggleNotifications) },
                        )
                    }
                }
            }

            // About Opira Section
            InfoSection(title = "About Opira") {
                if (uiState.appVersion.isNotBlank()) {
                    InfoRow(icon = FeatherIcons.Info, label = "Version", value = uiState.appVersion)
                }
                InfoRow(icon = FeatherIcons.Smartphone, label = "Architecture", value = APP_ENGINE)
            }

            // Sign Out Button (Authenticated only)
            if (user != null) {
                Spacer(modifier = Modifier.height(Dimens.xs))
                Button(
                    onClick = { onIntent(SettingsIntent.Logout) },
                    enabled = !uiState.isLoggingOut,
                    modifier = Modifier.fillMaxWidth().height(Dimens.buttonHeight),
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(
                        LOGOUT_BORDER_WIDTH_DP.dp,
                        MaterialTheme.colorScheme.error.copy(alpha = 0.5f),
                    ),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    ),
                ) {
                    if (uiState.isLoggingOut) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(Dimens.iconSizeMedium),
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            strokeWidth = PROGRESS_STROKE_WIDTH_DP.dp,
                        )
                    } else {
                        Icon(
                            imageVector = FeatherIcons.LogOut,
                            contentDescription = null,
                            modifier = Modifier.size(Dimens.iconSizeSmall),
                        )
                        Spacer(modifier = Modifier.width(Dimens.xs))
                        Text("Sign Out", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

@Composable
private fun ThemeModeChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: String,
    leadingIcon: ImageVector,
    modifier: Modifier = Modifier,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, style = MaterialTheme.typography.labelSmall) },
        leadingIcon = {
            Icon(
                imageVector = if (selected) FeatherIcons.Check else leadingIcon,
                contentDescription = null,
                modifier = Modifier.size(Dimens.iconSizeSmall),
            )
        },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
            selectedLeadingIconColor = MaterialTheme.colorScheme.primary,
        ),
        modifier = modifier,
    )
}
