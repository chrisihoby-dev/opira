package org.opira.mobile.screens

import androidx.compose.foundation.Image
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import compose.icons.FeatherIcons
import compose.icons.SimpleIcons
import compose.icons.feathericons.ArrowLeft
import compose.icons.feathericons.Eye
import compose.icons.feathericons.EyeOff
import compose.icons.feathericons.Lock
import compose.icons.feathericons.Mail
import compose.icons.simpleicons.Apple
import opira.composeapp.generated.resources.Res
import opira.composeapp.generated.resources.ic_google
import opira.composeapp.generated.resources.opira_logo
import org.jetbrains.compose.resources.painterResource
import org.koin.compose.viewmodel.koinViewModel
import org.opira.common.getPlatform
import org.opira.mobile.components.ProfileInputField
import org.opira.mobile.components.ProfileInputFieldConfig
import org.opira.mobile.components.cards.AppCard
import org.opira.mobile.components.text.FieldErrorMessage
import org.opira.mobile.models.Home
import org.opira.mobile.models.Signup
import org.opira.mobile.presentation.LoginEffect
import org.opira.mobile.presentation.LoginIntent
import org.opira.mobile.presentation.LoginViewModel
import org.opira.mobile.theme.Dimens
import org.opira.user.domain.core.LoginErrorSource
import org.opira.user.domain.core.OAuthProviderType

private const val LOGO_SIZE_DP = 44

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginScreen(
    navController: NavController,
    loginViewModel: LoginViewModel = koinViewModel(),
) {
    val uiState by loginViewModel.uiState.collectAsState()

    LaunchedEffect(loginViewModel) {
        loginViewModel.effects.collect { effect ->
            when (effect) {
                LoginEffect.NavigateHome -> navController.navigate(Home)
            }
        }
    }

    val platform = remember { getPlatform() }
    val focusManager = LocalFocusManager.current

    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Sign In", style = MaterialTheme.typography.titleMedium) },
            navigationIcon = {
                IconButton(
                    onClick = { navController.popBackStack() },
                    modifier = Modifier.testTag("back_button"),
                ) {
                    Icon(FeatherIcons.ArrowLeft, contentDescription = "Back")
                }
            },
        )
    }) { paddingValues ->

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(Dimens.lg)
                .verticalScroll(rememberScrollState())
                .testTag("login_scroll"),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Top,
        ) {
            Image(
                painter = painterResource(Res.drawable.opira_logo),
                contentDescription = "Opira logo",
                modifier = Modifier.size(LOGO_SIZE_DP.dp),
            )
            Spacer(modifier = Modifier.height(Dimens.xs))
            Text(
                text = "Welcome back to Opira",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "Sign in to access your catalog and profile",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(modifier = Modifier.height(Dimens.lg))

            uiState.errorMessage?.let {
                FieldErrorMessage(it)
                Spacer(modifier = Modifier.height(Dimens.md))
            }

            AppCard(modifier = Modifier.fillMaxWidth()) {
                ProfileInputField(
                    value = uiState.email,
                    onValueChange = { loginViewModel.onIntent(LoginIntent.UpdateEmail(it)) },
                    label = "Your Email",
                    icon = FeatherIcons.Mail,
                    modifier = Modifier.testTag("login_email"),
                    config = ProfileInputFieldConfig(
                        keyboardType = KeyboardType.Email,
                        imeAction = ImeAction.Next,
                        isError = uiState.errorSource == LoginErrorSource.EMAIL ||
                            uiState.errorSource == LoginErrorSource.BOTH,
                        keyboardActions = KeyboardActions(
                            onNext = { focusManager.moveFocus(FocusDirection.Down) }
                        ),
                    ),
                )

                Spacer(modifier = Modifier.height(Dimens.md))

                ProfileInputField(
                    value = uiState.password,
                    onValueChange = { loginViewModel.onIntent(LoginIntent.UpdatePassword(it)) },
                    label = "Password",
                    icon = FeatherIcons.Lock,
                    modifier = Modifier.testTag("login_password"),
                    config = ProfileInputFieldConfig(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done,
                        isError = uiState.errorSource == LoginErrorSource.PASSWORD ||
                            uiState.errorSource == LoginErrorSource.BOTH,
                        visualTransformation = if (uiState.hidePwd) {
                            PasswordVisualTransformation()
                        } else {
                            VisualTransformation.None
                        },
                        trailingIcon = {
                            IconButton(
                                onClick = { loginViewModel.onIntent(LoginIntent.TogglePasswordVisibility) },
                                modifier = Modifier.testTag("toggle_password_visibility"),
                            ) {
                                Icon(
                                    imageVector = if (uiState.hidePwd) FeatherIcons.Eye else FeatherIcons.EyeOff,
                                    contentDescription = if (uiState.hidePwd) "Show password" else "Hide password",
                                )
                            }
                        },
                        keyboardActions = KeyboardActions(
                            onDone = { loginViewModel.onIntent(LoginIntent.SubmitLogin) }
                        ),
                    ),
                )
            }

            Spacer(modifier = Modifier.height(Dimens.lg))

            Button(
                onClick = { loginViewModel.onIntent(LoginIntent.SubmitLogin) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(Dimens.buttonHeight),
                enabled = !uiState.isLoading,
                shape = MaterialTheme.shapes.medium,
                colors = ButtonDefaults.buttonColors(),
            ) {
                Text("Login", style = MaterialTheme.typography.labelLarge)
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { /* Forgot password flow */ }) { Text("Forgot password?") }
            }

            Spacer(modifier = Modifier.height(Dimens.sm))

            Text(
                "Or continue with",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(Dimens.md))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Dimens.md)) {
                if (uiState.googleSignInEnabled) {
                    OutlinedButton(
                        onClick = { loginViewModel.onIntent(LoginIntent.SubmitSsoLogin(OAuthProviderType.GOOGLE)) },
                        modifier = Modifier.weight(1f).height(Dimens.buttonHeight),
                        enabled = !uiState.isLoading,
                        shape = MaterialTheme.shapes.medium,
                    ) {
                        Image(
                            painter = painterResource(Res.drawable.ic_google),
                            contentDescription = "Google",
                            modifier = Modifier.size(Dimens.iconSizeSmall),
                        )
                        Spacer(modifier = Modifier.width(Dimens.xs))
                        Text("Google")
                    }
                }

                OutlinedButton(
                    onClick = { loginViewModel.onIntent(LoginIntent.SubmitSsoLogin(OAuthProviderType.APPLE)) },
                    modifier = Modifier.weight(1f).height(Dimens.buttonHeight),
                    enabled = !uiState.isLoading && platform.isIos,
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Icon(
                        imageVector = SimpleIcons.Apple,
                        contentDescription = "Apple",
                        modifier = Modifier.size(Dimens.iconSizeSmall),
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(modifier = Modifier.width(Dimens.xs))
                    Text("Apple")
                }
            }

            Spacer(modifier = Modifier.height(Dimens.lg))

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                Text(
                    "Don't have an account? ",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(
                    onClick = { navController.navigate(Signup) },
                    modifier = Modifier.testTag("signup_button"),
                ) {
                    Text(
                        text = "Sign up",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}
