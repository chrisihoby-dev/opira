package org.opira.mobile.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import compose.icons.FeatherIcons
import compose.icons.feathericons.ArrowLeft
import compose.icons.feathericons.Edit
import compose.icons.feathericons.Home
import compose.icons.feathericons.Info
import compose.icons.feathericons.Mail
import compose.icons.feathericons.Phone
import compose.icons.feathericons.RefreshCw
import compose.icons.feathericons.User
import compose.icons.feathericons.UserCheck
import org.koin.compose.viewmodel.koinViewModel
import org.opira.mobile.components.InfoRow
import org.opira.mobile.components.InfoSection
import org.opira.mobile.components.ProfileGlassHeroHeader
import org.opira.mobile.components.bar.BottomMenuBar
import org.opira.mobile.components.bar.GlassIconButton
import org.opira.mobile.components.bar.OpiraDetailTopBar
import org.opira.mobile.models.EditProfile
import org.opira.mobile.models.Login
import org.opira.mobile.models.items
import org.opira.mobile.models.navigateTo
import org.opira.mobile.presentation.AccountIntent
import org.opira.mobile.presentation.AccountViewModel
import org.opira.mobile.presentation.roleLabel
import org.opira.mobile.theme.Dimens

private const val LOGOUT_BUTTON_ELEVATION_DP = 2
private const val ACTION_GAP_DP = 6

@Composable
fun AccountScreen(
    navController: NavController,
    accountViewModel: AccountViewModel = koinViewModel(),
) {
    val user by accountViewModel.userProfile.collectAsState()
    val isLoading by accountViewModel.isLoading.collectAsState()

    LaunchedEffect(user) {
        if (user == null && !isLoading) {
            navController.navigate(Login) {
                popUpTo(0)
            }
        }
    }

    Scaffold(
        topBar = {
            OpiraDetailTopBar(
                title = "Profile Information",
                onBack = { navController.popBackStack() },
                actions = {
                    GlassIconButton(
                        icon = FeatherIcons.Edit,
                        contentDescription = "Edit Profile",
                        onClick = { navController.navigate(EditProfile) },
                    )
                    Spacer(Modifier.width(ACTION_GAP_DP.dp))
                    GlassIconButton(
                        icon = FeatherIcons.RefreshCw,
                        contentDescription = "Refresh",
                        onClick = { accountViewModel.onIntent(AccountIntent.RefreshProfile) },
                    )
                },
            )
        },
        bottomBar = {
            BottomMenuBar(items, navController.currentDestination?.route, user != null) {
                navController.navigateTo(it)
            }
        },
    ) { padding ->
        if (isLoading && user == null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else {
            val fullName = listOfNotNull(user?.firstName, user?.name)
                .filter { it.isNotBlank() }
                .joinToString(" ")
                .ifBlank { user?.username ?: "Opira Member" }

            Column(
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(Dimens.md),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                ProfileGlassHeroHeader(
                    picture = user?.picture,
                    displayName = fullName,
                    subtitle = "@${user?.username ?: "username"}",
                    roleBadge = user?.roleLabel(),
                )

                Spacer(modifier = Modifier.height(Dimens.lg))

                // User Identity Section
                InfoSection(title = "Personal Details") {
                    InfoRow(icon = FeatherIcons.User, label = "First Name", value = user?.firstName ?: "Not set")
                    InfoRow(icon = FeatherIcons.UserCheck, label = "Last Name", value = user?.name ?: "Not set")
                }

                Spacer(modifier = Modifier.height(Dimens.md))

                // Contact Information Section
                InfoSection(title = "Contact Information") {
                    InfoRow(icon = FeatherIcons.Mail, label = "Email Address", value = user?.email?.value ?: "Not provided")
                    InfoRow(icon = FeatherIcons.Phone, label = "Phone Number", value = user?.phoneNumber ?: "Not provided")
                }

                Spacer(modifier = Modifier.height(Dimens.md))

                // Location Section
                InfoSection(title = "Location") {
                    InfoRow(icon = FeatherIcons.Home, label = "Residential Address", value = user?.address ?: "Not provided")
                }

                Spacer(modifier = Modifier.height(Dimens.md))

                // Account Meta Section
                InfoSection(title = "System Info") {
                    InfoRow(icon = FeatherIcons.Info, label = "Member ID", value = user?.userId ?: "Unknown")
                }

                Spacer(modifier = Modifier.height(Dimens.xl))

                Button(
                    onClick = {
                        accountViewModel.onIntent(AccountIntent.Logout)
                        navController.navigate(Login) {
                            popUpTo(0)
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(Dimens.buttonHeight),
                    shape = MaterialTheme.shapes.medium,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    ),
                    elevation = ButtonDefaults.buttonElevation(defaultElevation = LOGOUT_BUTTON_ELEVATION_DP.dp),
                ) {
                    Icon(imageVector = FeatherIcons.ArrowLeft, contentDescription = null)
                    Spacer(modifier = Modifier.width(Dimens.xs))
                    Text("Logout from Device", style = MaterialTheme.typography.labelLarge)
                }

                Spacer(modifier = Modifier.height(Dimens.lg))
            }
        }
    }
}
