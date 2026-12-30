package org.opira.mobile

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import co.touchlab.kermit.Logger
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import org.opira.common.module.AppConfig
import org.opira.common.notifications.NotificationRepository
import org.opira.common.notifier.GlobalNotifier
import org.opira.mobile.components.banners.GlobalBanner
import org.opira.mobile.components.cards.LocalStackUrl
import org.opira.mobile.models.Account
import org.opira.mobile.models.BookDetail
import org.opira.mobile.models.BookSearch
import org.opira.mobile.models.EditProfile
import org.opira.mobile.models.Home
import org.opira.mobile.models.Login
import org.opira.mobile.models.Notifications
import org.opira.mobile.models.Settings
import org.opira.mobile.models.Signup
import org.opira.mobile.navigation.DeepLinkManager
import org.opira.mobile.screens.AccountScreen
import org.opira.mobile.screens.BookDetailScreen
import org.opira.mobile.screens.BookSearchScreen
import org.opira.mobile.screens.EditProfileScreen
import org.opira.mobile.screens.HomeScreen
import org.opira.mobile.screens.LoginScreen
import org.opira.mobile.screens.NotificationsScreen
import org.opira.mobile.screens.SettingsScreen
import org.opira.mobile.screens.SignupScreen
import org.opira.mobile.theme.AppTheme
import org.opira.mobile.theme.ThemeManager
import org.opira.mobile.theme.ThemeMode

import coil3.compose.setSingletonImageLoaderFactory
import org.opira.mobile.platform.SystemBarIcons

@Composable
fun App() {
    setSingletonImageLoaderFactory { context ->
        getAsyncImageLoader(context)
    }

    val navController = rememberNavController()
    val globalNotifier: GlobalNotifier = koinInject()
    val globalMessage by globalNotifier.messageState.collectAsState()
    val deepLinkManager: DeepLinkManager = koinInject()
    val notificationRepository: NotificationRepository = koinInject()
    val themeManager: ThemeManager = koinInject()
    val themeMode by themeManager.themeMode.collectAsState()
    val isSystemDark = isSystemInDarkTheme()
    val isDark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemDark
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }

    LaunchedEffect(Unit) {
        val logger = Logger.withTag("AppDeepLink")
        logger.i { "Deep link collector started" }
        deepLinkManager.deepLinks.collect { event ->
            logger.i { "Received deep link event: route=${event.route}, notificationId=${event.notificationId}" }

            event.notificationId?.let { notificationId ->
                this@LaunchedEffect.launch {
                    notificationRepository.markAsRead(notificationId)
                }
            }

            val targetRoute = when (event.route) {
                "Home" -> Home
                "Login" -> Login
                "Signup" -> Signup
                "BookSearch" -> BookSearch()
                "Account" -> Account
                "Settings" -> Settings
                "Notifications" -> Notifications
                "EditProfile" -> EditProfile
                else -> Notifications
            }
            logger.i { "Navigating to: $targetRoute" }
            navController.navigate(targetRoute)
        }
    }

    val appConfig: AppConfig = koinInject()
    SystemBarIcons(darkTheme = isDark)
    CompositionLocalProvider(LocalStackUrl provides appConfig.supabaseUrl) {
        AppTheme(darkTheme = isDark) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.background,
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    NavHost(navController = navController, startDestination = Home) {
                        composable<Home> { HomeScreen(navController) }
                        composable<Login> { LoginScreen(navController) }
                        composable<Signup> { SignupScreen(navController) }
                        composable<BookSearch> { entry ->
                            BookSearchScreen(navController, startTyping = entry.toRoute<BookSearch>().startTyping)
                        }
                        composable<Account> { AccountScreen(navController) }
                        composable<Settings> { SettingsScreen(navController) }
                        composable<Notifications> { NotificationsScreen(navController) }
                        composable<EditProfile> { EditProfileScreen(navController) }
                        composable<BookDetail> {
                            BookDetailScreen(navController = navController)
                        }
                    }
    
                    GlobalBanner(
                        globalMessage = globalMessage,
                        onDismiss = { globalNotifier.clearMessage() },
                        modifier = Modifier.align(Alignment.TopCenter)
                    )
                }
            }
        }
    }
}
