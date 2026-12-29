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
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import compose.icons.FeatherIcons
import compose.icons.feathericons.ArrowLeft
import compose.icons.feathericons.Lock
import compose.icons.feathericons.Mail
import compose.icons.feathericons.User
import opira.composeapp.generated.resources.Res
import opira.composeapp.generated.resources.ic_google
import opira.composeapp.generated.resources.opira_logo
import org.jetbrains.compose.resources.painterResource
import org.koin.compose.viewmodel.koinViewModel
import org.opira.mobile.components.PasswordInputField
import org.opira.mobile.components.ProfileInputField
import org.opira.mobile.components.ProfileInputFieldConfig
import org.opira.mobile.components.cards.AppCard
import org.opira.mobile.components.text.FieldErrorMessage
import org.opira.mobile.models.Home
import org.opira.mobile.models.Login
import org.opira.mobile.presentation.SignupEffect
import org.opira.mobile.presentation.SignupIntent
import org.opira.mobile.presentation.SignupViewModel
import org.opira.mobile.theme.Dimens
import org.opira.user.domain.core.OAuthProviderType

private const val LOGO_SIZE_DP = 44

@OptIn(ExperimentalMaterial3Api::class)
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

    val focusManager = LocalFocusManager.current

    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Create Account", style = MaterialTheme.typography.titleMedium) },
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
        val confirmationSentTo = uiState.confirmationSentTo
        if (confirmationSentTo != null) {
            CheckYourEmail(
                address = confirmationSentTo,
                mailCatcherUrl = uiState.mailCatcherUrl,
                onLogin = { navController.navigate(Login) },
                modifier = Modifier.padding(paddingValues),
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .padding(Dimens.lg)
                    .verticalScroll(rememberScrollState())
                    .testTag("signup_scroll"),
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
                    text = "Join Opira",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "Create your account to explore and download books",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Spacer(modifier = Modifier.height(Dimens.lg))

                (uiState.formError ?: uiState.checkError)?.let {
                    FieldErrorMessage(it)
                    Spacer(modifier = Modifier.height(Dimens.md))
                }

                AppCard(modifier = Modifier.fillMaxWidth()) {
                    ProfileInputField(
                        value = uiState.username,
                        onValueChange = { signupViewModel.onIntent(SignupIntent.UpdateUsername(it)) },
                        label = "Username",
                        icon = FeatherIcons.User,
                        modifier = Modifier
                            .testTag("signup_username")
                            .onFocusChanged { signupViewModel.onIntent(SignupIntent.UsernameFocusChanged(it.isFocused)) },
                        config = ProfileInputFieldConfig(
                            imeAction = ImeAction.Next,
                            isError = uiState.usernameError != null,
                            errorMessage = uiState.usernameError,
                            keyboardActions = KeyboardActions(
                                onNext = { focusManager.moveFocus(FocusDirection.Down) }
                            ),
                        ),
                    )

                    Spacer(modifier = Modifier.height(Dimens.md))

                    ProfileInputField(
                        value = uiState.email,
                        onValueChange = { signupViewModel.onIntent(SignupIntent.UpdateEmail(it)) },
                        label = "Email address",
                        icon = FeatherIcons.Mail,
                        modifier = Modifier
                            .testTag("signup_email")
                            .onFocusChanged { signupViewModel.onIntent(SignupIntent.EmailFocusChanged(it.isFocused)) },
                        config = ProfileInputFieldConfig(
                            keyboardType = KeyboardType.Email,
                            imeAction = ImeAction.Next,
                            isError = uiState.emailError != null,
                            errorMessage = uiState.emailError,
                            keyboardActions = KeyboardActions(
                                onNext = { focusManager.moveFocus(FocusDirection.Down) }
                            ),
                        ),
                    )

                    Spacer(modifier = Modifier.height(Dimens.md))

                    PasswordInputField(
                        value = uiState.password,
                        onValueChange = { signupViewModel.onIntent(SignupIntent.UpdatePassword(it)) },
                        label = "Password",
                        icon = FeatherIcons.Lock,
                        hidden = uiState.hidePwd,
                        onToggleHidden = { signupViewModel.onIntent(SignupIntent.TogglePasswordVisibility) },
                        onDone = { signupViewModel.onIntent(SignupIntent.SubmitSignup) },
                        modifier = Modifier.testTag("signup_password"),
                    )
                }

                Spacer(modifier = Modifier.height(Dimens.lg))

                Button(
                    onClick = { signupViewModel.onIntent(SignupIntent.SubmitSignup) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(Dimens.buttonHeight)
                        .testTag("signup_continue"),
                    enabled = !uiState.isLoading,
                    shape = MaterialTheme.shapes.medium,
                    colors = ButtonDefaults.buttonColors(),
                ) {
                    Text("Sign up", style = MaterialTheme.typography.labelLarge)
                }

                Spacer(modifier = Modifier.height(Dimens.md))

                if (uiState.googleSignInEnabled) {
                    Text(
                        "Or continue with",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(Dimens.md))

                    OutlinedButton(
                        onClick = { signupViewModel.onIntent(SignupIntent.SubmitSsoLogin(OAuthProviderType.GOOGLE)) },
                        modifier = Modifier.fillMaxWidth().height(Dimens.buttonHeight),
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

                Spacer(modifier = Modifier.height(Dimens.lg))

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                    Text(
                        "Already have an account? ",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(
                        onClick = { navController.navigate(Login) },
                        modifier = Modifier.testTag("login_button"),
                    ) {
                        Text(
                            text = "Login",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Where to find the confirmation link. [mailCatcherUrl] is an address on the computer that runs the stack, which a phone or
 * an emulator cannot open, so the text sends the user to that computer (the web app, opened there, links to it).
 */
internal fun whereTheLinkIs(address: String, mailCatcherUrl: String?): String = if (mailCatcherUrl == null) {
    "We sent a link to $address. Open it to confirm the address, then log in."
} else {
    "This is a local demo: its mails stay on the computer that runs it. On that computer, open $mailCatcherUrl to find " +
        "the link sent to $address, then log in."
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
        Button(
            onClick = onLogin,
            modifier = Modifier.fillMaxWidth().height(Dimens.buttonHeight),
            shape = MaterialTheme.shapes.medium,
        ) {
            Text("Go to login", style = MaterialTheme.typography.labelLarge)
        }
    }
}
