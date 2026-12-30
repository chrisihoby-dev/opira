package org.opira.mobile.models

import androidx.navigation.NavController
import compose.icons.FeatherIcons
import compose.icons.feathericons.Home
import compose.icons.feathericons.Search
import compose.icons.feathericons.Settings
import compose.icons.feathericons.User
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.opira.book.domain.model.book.model.BookSummaryItem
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
data class BookSearch(
    /** The search opens on the books of this subject. */
    val category: String? = null,
    /** The search opens with the cursor in its field. */
    val startTyping: Boolean = false,
) : AppRoute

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

/** The page of a book: its ISBN when it has one, its id otherwise. */
fun BookSummaryItem.detailRoute(): BookDetail = BookDetail(isbn.takeIf { !it.isNullOrBlank() } ?: id)

val items = listOf(
    BottomNavigationItem("Home", FeatherIcons.Home, route = Home),
    BottomNavigationItem("Search", FeatherIcons.Search, route = BookSearch()),
    BottomNavigationItem("Profile", FeatherIcons.User, route = Account, requiresAuth = true),
    BottomNavigationItem("Settings", FeatherIcons.Settings, route = Settings),
)

fun NavController.navigateTo(route: AppRoute) = navigate(route)
