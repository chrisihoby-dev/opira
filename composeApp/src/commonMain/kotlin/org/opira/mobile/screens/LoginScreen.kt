package org.opira.mobile.screens

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.navigation.NavController
import compose.icons.FeatherIcons
import compose.icons.feathericons.Lock
import compose.icons.feathericons.Mail
import org.koin.compose.viewmodel.koinViewModel
import org.opira.mobile.components.GoogleButton
import org.opira.mobile.components.OtherScreenLine
import org.opira.mobile.components.PasswordInputField
import org.opira.mobile.components.ProfileInputField
import org.opira.mobile.components.ProfileInputFieldConfig
import org.opira.mobile.components.SignInButton
import org.opira.mobile.components.SignInColumn
import org.opira.mobile.components.bar.OpiraDetailTopBar
import org.opira.mobile.components.cards.AppCard
import org.opira.mobile.components.text.FieldErrorMessage
import org.opira.mobile.models.Home
import org.opira.mobile.models.Signup
import org.opira.mobile.presentation.LoginEffect
import org.opira.mobile.presentation.LoginIntent
import org.opira.mobile.presentation.LoginUiState
import org.opira.mobile.presentation.LoginViewModel
import org.opira.mobile.theme.Dimens
import org.opira.user.domain.core.LoginErrorSource
import org.opira.user.domain.core.OAuthProviderType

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

    LoginContent(
        uiState = uiState,
        onIntent = loginViewModel::onIntent,
        onBack = { navController.popBackStack() },
        onCreateAccount = { navController.navigate(Signup) },
    )
}

@Composable
fun LoginContent(
    uiState: LoginUiState,
    onIntent: (LoginIntent) -> Unit,
    onBack: () -> Unit,
    onCreateAccount: () -> Unit,
) {
    Scaffold(topBar = { OpiraDetailTopBar(title = "Sign in", onBack = onBack) }) { paddingValues ->
        SignInColumn("Welcome back to Opira", paddingValues, Modifier.testTag("login_scroll")) {
            uiState.errorMessage?.let { FieldErrorMessage(it) }
            LoginFields(uiState, onIntent)
            SignInButton("Sign in", onClick = { onIntent(LoginIntent.SubmitLogin) }, enabled = !uiState.isLoading)
            if (uiState.googleSignInEnabled) {
                GoogleButton(
                    text = "Continue with Google",
                    onClick = { onIntent(LoginIntent.SubmitSsoLogin(OAuthProviderType.GOOGLE)) },
                    enabled = !uiState.isLoading,
                )
            }
            OtherScreenLine(
                question = "Don't have an account?",
                action = "Create account",
                onClick = onCreateAccount,
                modifier = Modifier.testTag("signup_button"),
            )
        }
    }
}

@Composable
private fun LoginFields(uiState: LoginUiState, onIntent: (LoginIntent) -> Unit) {
    val focusManager = LocalFocusManager.current
    AppCard(modifier = Modifier.fillMaxWidth()) {
        ProfileInputField(
            value = uiState.email,
            onValueChange = { onIntent(LoginIntent.UpdateEmail(it)) },
            label = "Email",
            icon = FeatherIcons.Mail,
            modifier = Modifier.testTag("login_email"),
            config = ProfileInputFieldConfig(
                keyboardType = KeyboardType.Email,
                imeAction = ImeAction.Next,
                isError = uiState.errorSource == LoginErrorSource.EMAIL ||
                    uiState.errorSource == LoginErrorSource.BOTH,
                keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) }),
            ),
        )

        Spacer(modifier = Modifier.height(Dimens.md))

        PasswordInputField(
            value = uiState.password,
            onValueChange = { onIntent(LoginIntent.UpdatePassword(it)) },
            label = "Password",
            icon = FeatherIcons.Lock,
            hidden = uiState.hidePwd,
            onToggleHidden = { onIntent(LoginIntent.TogglePasswordVisibility) },
            onDone = { onIntent(LoginIntent.SubmitLogin) },
            modifier = Modifier.testTag("login_password"),
            isError = uiState.errorSource == LoginErrorSource.PASSWORD ||
                uiState.errorSource == LoginErrorSource.BOTH,
        )
    }
}
