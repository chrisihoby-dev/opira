package org.opira.mobile.models

import androidx.navigation.NavController
import compose.icons.FeatherIcons
import compose.icons.feathericons.Home
import compose.icons.feathericons.Search
import compose.icons.feathericons.Settings
import compose.icons.feathericons.User
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.opira.mobile.components.bar.BottomNavigationItem

sealed interface AppRoute

@Serializable
@SerialName("Home")
object Home : AppRoute

@Serializable
@SerialName("Login")
object Login : AppRoute

@Serializable
@SerialName("Signup")
object Signup : AppRoute

@Serializable
@SerialName("BookSearch")
object BookSearch : AppRoute

@Serializable
@SerialName("Account")
object Account : AppRoute

@Serializable
@SerialName("Settings")
object Settings : AppRoute

@Serializable
@SerialName("Notifications")
object Notifications : AppRoute

@Serializable
@SerialName("EditProfile")
object EditProfile : AppRoute

@Serializable
@SerialName("BookDetail")
data class BookDetail(val bookId: String) : AppRoute

val items = listOf(
    BottomNavigationItem("Home", FeatherIcons.Home, route = Home),
    BottomNavigationItem("Search", FeatherIcons.Search, route = BookSearch),
    BottomNavigationItem("Profile", FeatherIcons.User, route = Account, requiresAuth = true),
    BottomNavigationItem("Settings", FeatherIcons.Settings, route = Settings),
)

fun NavController.navigateTo(route: AppRoute) = navigate(route)
