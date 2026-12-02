package org.opira.mobile.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.opira.user.application.ports.inbound.auth.UserLoginUseCase
import org.opira.user.domain.core.LoginError
import org.opira.user.domain.core.LoginErrorSource
import org.opira.user.domain.core.LoginSuccess
import org.opira.user.domain.core.OAuthProviderType
import org.opira.user.domain.core.SsoLoginCommand
import org.opira.user.domain.core.StandardLoginCommand

data class LoginUiState(
    val email: String = "",
    val password: String = "",
    val errorMessage: String? = null,
    val errorSource: LoginErrorSource? = null,
    val hidePwd: Boolean = true,
    val isLoading: Boolean = false,
    /** Off when the auth server has no Google provider: the button would only fail. */
    val googleSignInEnabled: Boolean = true,
)

sealed interface LoginIntent {
    data class UpdateEmail(val email: String) : LoginIntent
    data class UpdatePassword(val password: String) : LoginIntent
    data object TogglePasswordVisibility : LoginIntent
    data object SubmitLogin : LoginIntent
    data class SubmitSsoLogin(val provider: OAuthProviderType) : LoginIntent
    data object ClearForm : LoginIntent
}

sealed interface LoginEffect {
    data object NavigateHome : LoginEffect
}

class LoginViewModel(
    private val loginUseCase: UserLoginUseCase,
    googleSignInEnabled: Boolean = true,
) : ViewModel() {

    val uiState: StateFlow<LoginUiState> field = MutableStateFlow(LoginUiState(googleSignInEnabled = googleSignInEnabled))

    private val effectChannel = Channel<LoginEffect>(Channel.BUFFERED)
    val effects: Flow<LoginEffect> = effectChannel.receiveAsFlow()

    fun onIntent(intent: LoginIntent) {
        when (intent) {
            is LoginIntent.UpdateEmail -> updateEmail(intent.email)
            is LoginIntent.UpdatePassword -> updatePassword(intent.password)
            LoginIntent.TogglePasswordVisibility -> togglePasswordVisibility()
            LoginIntent.SubmitLogin -> login()
            is LoginIntent.SubmitSsoLogin -> ssoLogin(intent.provider)
            LoginIntent.ClearForm -> clearForm()
        }
    }

    fun updateEmail(newEmail: String) = uiState.update { it.copy(email = newEmail) }

    fun updatePassword(newPassword: String) = uiState.update { it.copy(password = newPassword) }

    fun togglePasswordVisibility() = uiState.update { it.copy(hidePwd = !it.hidePwd) }

    fun login(homeRedirectFn: () -> Unit = {}) {
        viewModelScope.launch {
            uiState.update { it.copy(isLoading = true) }
            val current = uiState.value
            val command = StandardLoginCommand(current.email, current.password)
            when (val response = loginUseCase(command)) {
                is LoginSuccess -> {
                    clearForm()
                    homeRedirectFn()
                    effectChannel.send(LoginEffect.NavigateHome)
                }

                is LoginError -> {
                    uiState.update {
                        it.copy(
                            errorMessage = response.messageErrors.joinToString("\n"),
                            errorSource = response.source,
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
                    effectChannel.send(LoginEffect.NavigateHome)
                }

                is LoginError -> {
                    uiState.update {
                        it.copy(
                            errorMessage = response.messageErrors.joinToString("\n"),
                            errorSource = response.source,
                        )
                    }
                }
            }
            uiState.update { it.copy(isLoading = false) }
        }
    }

    fun clearForm() {
        uiState.update {
            it.copy(
                email = "",
                password = "",
                errorMessage = null,
                errorSource = null,
                hidePwd = true,
            )
        }
    }
}
