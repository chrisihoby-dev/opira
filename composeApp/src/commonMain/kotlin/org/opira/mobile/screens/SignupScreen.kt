package org.opira.mobile.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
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
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.navigation.NavController
import compose.icons.FeatherIcons
import compose.icons.feathericons.Lock
import compose.icons.feathericons.Mail
import compose.icons.feathericons.User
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
import org.opira.mobile.models.Login
import org.opira.mobile.presentation.SignupEffect
import org.opira.mobile.presentation.SignupIntent
import org.opira.mobile.presentation.SignupUiState
import org.opira.mobile.presentation.SignupViewModel
import org.opira.mobile.theme.Dimens
import org.opira.user.domain.core.MIN_PASSWORD_LENGTH
import org.opira.user.domain.core.OAuthProviderType

/** What the auth server asks of a new password; the web app's form says and checks the same. */
private const val PASSWORD_RULE = "At least $MIN_PASSWORD_LENGTH characters"

@Composable
fun SignupScreen(
    navController: NavController,
    signupViewModel: SignupViewModel = koinViewModel(),
) {
    val uiState by signupViewModel.uiState.collectAsState()

    LaunchedEffect(signupViewModel) {
        signupViewModel.effects.collect { effect ->
            when (effect) {
                SignupEffect.NavigateHome -> navController.navigate(Home)
            }
        }
    }

    SignupContent(
        uiState = uiState,
        onIntent = signupViewModel::onIntent,
        onBack = { navController.popBackStack() },
        onLogin = { navController.navigate(Login) },
    )
}

@Composable
fun SignupContent(
    uiState: SignupUiState,
    onIntent: (SignupIntent) -> Unit,
    onBack: () -> Unit,
    onLogin: () -> Unit,
) {
    Scaffold(topBar = { OpiraDetailTopBar(title = "Create account", onBack = onBack) }) { paddingValues ->
        val confirmationSentTo = uiState.confirmationSentTo
        if (confirmationSentTo != null) {
            CheckYourEmail(
                address = confirmationSentTo,
                mailCatcherUrl = uiState.mailCatcherUrl,
                onLogin = onLogin,
                modifier = Modifier.padding(paddingValues),
            )
        } else {
            SignInColumn("Join Opira", paddingValues, Modifier.testTag("signup_scroll")) {
                (uiState.formError ?: uiState.checkError)?.let { FieldErrorMessage(it) }
                SignupFields(uiState, onIntent)
                SignInButton(
                    text = "Create account",
                    onClick = { onIntent(SignupIntent.SubmitSignup) },
                    modifier = Modifier.testTag("signup_continue"),
                    enabled = !uiState.isLoading,
                )
                if (uiState.googleSignInEnabled) {
                    GoogleButton(
                        text = "Sign up with Google",
                        onClick = { onIntent(SignupIntent.SubmitSsoLogin(OAuthProviderType.GOOGLE)) },
                        enabled = !uiState.isLoading,
                    )
                }
                OtherScreenLine(
                    question = "Already have an account?",
                    action = "Sign in",
                    onClick = onLogin,
                    modifier = Modifier.testTag("login_button"),
                )
            }
        }
    }
}

@Composable
private fun SignupFields(uiState: SignupUiState, onIntent: (SignupIntent) -> Unit) {
    val focusManager = LocalFocusManager.current
    val toNextField = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) })
    AppCard(modifier = Modifier.fillMaxWidth()) {
        ProfileInputField(
            value = uiState.username,
            onValueChange = { onIntent(SignupIntent.UpdateUsername(it)) },
            label = "Username",
            icon = FeatherIcons.User,
            modifier = Modifier
                .testTag("signup_username")
                .onFocusChanged { onIntent(SignupIntent.UsernameFocusChanged(it.isFocused)) },
            config = ProfileInputFieldConfig(
                imeAction = ImeAction.Next,
                isError = uiState.usernameError != null,
                errorMessage = uiState.usernameError,
                keyboardActions = toNextField,
            ),
        )

        Spacer(modifier = Modifier.height(Dimens.md))

        ProfileInputField(
            value = uiState.email,
            onValueChange = { onIntent(SignupIntent.UpdateEmail(it)) },
            label = "Email",
            icon = FeatherIcons.Mail,
            modifier = Modifier
                .testTag("signup_email")
                .onFocusChanged { onIntent(SignupIntent.EmailFocusChanged(it.isFocused)) },
            config = ProfileInputFieldConfig(
                keyboardType = KeyboardType.Email,
                imeAction = ImeAction.Next,
                isError = uiState.emailError != null,
                errorMessage = uiState.emailError,
                keyboardActions = toNextField,
            ),
        )

        Spacer(modifier = Modifier.height(Dimens.md))

        PasswordInputField(
            value = uiState.password,
            onValueChange = { onIntent(SignupIntent.UpdatePassword(it)) },
            label = "Password",
            icon = FeatherIcons.Lock,
            hidden = uiState.hidePwd,
            onToggleHidden = { onIntent(SignupIntent.TogglePasswordVisibility) },
            onDone = { onIntent(SignupIntent.SubmitSignup) },
            modifier = Modifier.testTag("signup_password"),
            hint = PASSWORD_RULE,
        )
    }
}

/**
 * Where to find the confirmation link. [mailCatcherUrl] is an address on the computer that runs the stack, which a phone or
 * an emulator cannot open, so the text sends the user to that computer (the web app, opened there, links to it).
 */
internal fun whereTheLinkIs(address: String, mailCatcherUrl: String?): String = if (mailCatcherUrl == null) {
    "We sent a link to $address. Open it to confirm the address, then sign in."
} else {
    "This is a local demo: its mails stay on the computer that runs it. On that computer, open $mailCatcherUrl to find " +
        "the link sent to $address, then sign in."
}

/** What the screen shows once the sign-up is accepted, when the account opens only after its email is confirmed. */
@Composable
private fun CheckYourEmail(
    address: String,
    mailCatcherUrl: String?,
    onLogin: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(Dimens.lg)
            .testTag("signup_check_email"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(FeatherIcons.Mail, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(modifier = Modifier.height(Dimens.md))
        Text(
            text = "Check your email",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )
        Spacer(modifier = Modifier.height(Dimens.xs))
        Text(
            text = whereTheLinkIs(address, mailCatcherUrl),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(Dimens.lg))
        SignInButton("Go to sign in", onClick = onLogin)
    }
}
