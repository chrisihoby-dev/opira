package org.opira.mobile.presentation

import androidx.compose.ui.focus.FocusState
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.opira.common.types.MailCatcherFinder
import org.opira.user.application.ports.inbound.auth.UserLoginUseCase
import org.opira.user.application.ports.outbound.auth.EmailUniquenessChecker
import org.opira.user.application.ports.outbound.auth.SignupHandler
import org.opira.user.application.ports.outbound.auth.UsernameUniquenessChecker
import org.opira.user.domain.core.Email
import org.opira.user.domain.core.LoginError
import org.opira.user.domain.core.LoginSuccess
import org.opira.user.domain.core.OAuthProviderType
import org.opira.user.domain.core.SignupError
import org.opira.user.domain.core.SignupSuccess
import org.opira.user.domain.core.SsoLoginCommand
import org.opira.user.domain.core.UniquenessCheckError
import org.opira.user.domain.core.UniquenessCheckResult
import org.opira.user.domain.core.UserFieldErrorSource.EMAIL
import org.opira.user.domain.core.UserFieldErrorSource.USERNAME
import org.opira.user.domain.core.isValidEmail

private const val INVALID_EMAIL = "Invalid email format"

data class SignupUiState(
    val username: String = "",
    val usernameError: String? = null,
    val password: String = "",
    val email: String = "",
    val emailError: String? = null,
    val hidePwd: Boolean = true,
    val formError: String? = null,
    /** Why the last email or username check could not be made; the next one that can clears it. */
    val checkError: String? = null,
    val isLoading: Boolean = false,
    /** The address a confirmation link was mailed to; the screen then says so instead of showing the form. */
    val confirmationSentTo: String? = null,
    /** Set when the stack keeps its mails instead of sending them: the link is there, not in the user's inbox. */
    val mailCatcherUrl: String? = null,
    /** Off when the auth server has no Google provider: the button would only fail (as on [LoginUiState]). */
    val googleSignInEnabled: Boolean = true,
)

sealed interface SignupIntent {
    data class UpdateUsername(val username: String) : SignupIntent
    data class UpdatePassword(val password: String) : SignupIntent
    data class UpdateEmail(val email: String) : SignupIntent
    data object TogglePasswordVisibility : SignupIntent
    data class EmailFocusChanged(val isFocused: Boolean) : SignupIntent
    data class UsernameFocusChanged(val isFocused: Boolean) : SignupIntent
    data object SubmitSignup : SignupIntent
    data class SubmitSsoLogin(val provider: OAuthProviderType) : SignupIntent
    data object ClearForm : SignupIntent
}

sealed interface SignupEffect {
    data object NavigateHome : SignupEffect
}

class SignupViewModel(
    private val signupHandler: SignupHandler,
    private val loginUseCase: UserLoginUseCase,
    private val emailUniquenessChecker: EmailUniquenessChecker,
    private val usernameUniquenessChecker: UsernameUniquenessChecker,
    private val mailCatcherFinder: MailCatcherFinder,
    googleSignInEnabled: Boolean = true,
) : ViewModel() {

    val uiState: StateFlow<SignupUiState> field =
        MutableStateFlow(SignupUiState(googleSignInEnabled = googleSignInEnabled))

    private val effectChannel = Channel<SignupEffect>(Channel.BUFFERED)
    val effects: Flow<SignupEffect> = effectChannel.receiveAsFlow()

    fun onIntent(intent: SignupIntent) {
        when (intent) {
            is SignupIntent.UpdateUsername -> updateUsername(intent.username)
            is SignupIntent.UpdatePassword -> updatePassword(intent.password)
            is SignupIntent.UpdateEmail -> updateEmail(intent.email)
            SignupIntent.TogglePasswordVisibility -> togglePasswordVisibility()
            is SignupIntent.EmailFocusChanged -> handleEmailBlur(intent.isFocused)
            is SignupIntent.UsernameFocusChanged -> handleUsernameBlur(intent.isFocused)
            SignupIntent.SubmitSignup -> signup()
            is SignupIntent.SubmitSsoLogin -> ssoLogin(intent.provider)
            SignupIntent.ClearForm -> clearForm()
        }
    }

    fun updateUsername(newUsername: String) = uiState.update { it.copy(username = newUsername) }
    fun updatePassword(newPassword: String) = uiState.update { it.copy(password = newPassword) }
    fun updateEmail(newEmail: String) = uiState.update { it.copy(email = newEmail) }
    fun togglePasswordVisibility() = uiState.update { it.copy(hidePwd = !it.hidePwd) }

    fun onEmailLeave(focusState: FocusState) {
        handleEmailBlur(focusState.isFocused)
    }

    private fun handleEmailBlur(isFocused: Boolean) {
        if (!isFocused) {
            viewModelScope.launch {
                val currentEmail = Email.of(uiState.value.email)
                if (currentEmail != null) {
                    if (!isValidEmail(currentEmail.value)) {
                        uiState.update { it.copy(emailError = INVALID_EMAIL) }
                    } else {
                        when (val result = emailUniquenessChecker(currentEmail)) {
                            is UniquenessCheckResult -> uiState.update {
                                it.copy(
                                    checkError = null,
                                    emailError = if (result.exists) {
                                        "Email $currentEmail already exists"
                                    } else {
                                        null
                                    }
                                )
                            }

                            is UniquenessCheckError -> uiState.update {
                                it.copy(checkError = result.shownFor("email"))
                            }
                        }
                    }
                }
            }
        }
    }

    fun onUsernameLeave(focusState: FocusState) {
        handleUsernameBlur(focusState.isFocused)
    }

    private fun handleUsernameBlur(isFocused: Boolean) {
        if (!isFocused) {
            viewModelScope.launch {
                val currentUsername = uiState.value.username
                if (currentUsername.isNotEmpty() && currentUsername.isNotBlank()) {
                    when (val result = usernameUniquenessChecker(currentUsername)) {
                        is UniquenessCheckResult -> uiState.update {
                            it.copy(
                                checkError = null,
                                usernameError = if (result.exists) {
                                    "User name ${it.username} already exists"
                                } else {
                                    null
                                }
                            )
                        }

                        is UniquenessCheckError -> uiState.update {
                            it.copy(checkError = result.shownFor("username"))
                        }
                    }
                }
            }
        }
    }

    private fun UniquenessCheckError.shownFor(field: String): String =
        if (tooManyChecks) message else "Couldn't verify $field availability. Check your connection and try again."

    fun signup(homeRedirectFn: () -> Unit = {}) {
        viewModelScope.launch {
            uiState.update {
                it.copy(
                    isLoading = true,
                    formError = null,
                    checkError = null,
                    usernameError = null,
                    emailError = null,
                )
            }
            (val typedEmail = email, val username, val password) = uiState.value
            val email = Email.of(typedEmail)
            val result = if (email == null) {
                SignupError(listOf(INVALID_EMAIL), mapOf(EMAIL to listOf(INVALID_EMAIL)))
            } else {
                signupHandler(email, username, password, listOf("user"))
            }
            when (result) {
                is SignupSuccess if result.emailConfirmationRequired -> {
                    val mailCatcherUrl = mailCatcherFinder()
                    clearForm()
                    uiState.update { it.copy(confirmationSentTo = result.email.value, mailCatcherUrl = mailCatcherUrl) }
                }

                is SignupSuccess -> {
                    clearForm()
                    homeRedirectFn()
                    effectChannel.send(SignupEffect.NavigateHome)
                }

                is SignupError -> {
                    (val messageErrors, val fieldErrors) = result
                    val newUsernameError = fieldErrors[USERNAME]?.joinToString("\n")
                    val newEmailError = fieldErrors[EMAIL]?.joinToString("\n")
                    // The other fields, such as the password, have no place of their own for an error: it goes above the form.
                    val newFormError = if (newUsernameError == null && newEmailError == null) {
                        messageErrors.joinToString("\n")
                    } else {
                        (fieldErrors - setOf(USERNAME, EMAIL)).values.flatten().takeIf { it.isNotEmpty() }?.joinToString("\n")
                    }

                    uiState.update {
                        it.copy(
                            usernameError = newUsernameError ?: it.usernameError,
                            emailError = newEmailError ?: it.emailError,
                            formError = newFormError ?: it.formError,
                        )
                    }
                }
            }
            uiState.update { it.copy(isLoading = false) }
        }
    }

    fun ssoLogin(provider: OAuthProviderType, homeRedirectFn: () -> Unit = {}) {
        viewModelScope.launch {
            uiState.update { it.copy(isLoading = true) }
            val command = SsoLoginCommand(provider)
            when (val response = loginUseCase(command)) {
                is LoginSuccess -> {
                    clearForm()
                    homeRedirectFn()
                    effectChannel.send(SignupEffect.NavigateHome)
                }

                is LoginError -> {
                    uiState.update {
                        it.copy(formError = response.messageErrors.joinToString("\n"))
                    }
                }
            }
            uiState.update { it.copy(isLoading = false) }
        }
    }

    fun clearForm() {
        uiState.update {
            it.copy(
                username = "",
                usernameError = null,
                password = "",
                email = "",
                formError = null,
                checkError = null,
            )
        }
    }
}
