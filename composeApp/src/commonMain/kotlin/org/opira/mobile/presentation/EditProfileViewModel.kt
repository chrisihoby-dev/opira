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
import org.opira.common.adapters.outbound.user.UserRepository
import org.opira.common.adapters.outbound.user.dtos.UpdateProfilePayload
import org.opira.common.notifier.GlobalNotifier
import org.opira.common.notifier.MessageType.ERROR
import org.opira.common.services.SessionManager
import org.opira.mobile.platform.compressForAvatar
import org.opira.mobile.services.PictureUploadException
import org.opira.mobile.services.ProfilePictureUploader
import org.opira.user.domain.core.UserFieldErrorSource
import org.opira.user.domain.core.UserFieldErrorSource.ADDRESS
import org.opira.user.domain.core.UserFieldErrorSource.EMAIL
import org.opira.user.domain.core.UserFieldErrorSource.FIRSTNAME
import org.opira.user.domain.core.UserFieldErrorSource.LASTNAME
import org.opira.user.domain.core.UserFieldErrorSource.PHONE_NUMBER
import org.opira.user.domain.core.UserFieldErrorSource.USERNAME
import org.opira.user.domain.core.UserUpdateError
import org.opira.user.domain.core.UserUpdateSuccess

@Suppress("ArrayInDataClass")
data class EditProfileUiState(
    val firstName: String = "",
    val firstNameError: String? = null,
    val lastName: String = "",
    val lastNameError: String? = null,
    val email: String = "",
    val emailError: String? = null,
    val username: String = "",
    val usernameError: String? = null,
    val phoneNumber: String = "",
    val phoneNumberError: String? = null,
    val address: String = "",
    val addressError: String? = null,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val pendingPicture: ByteArray? = null,
)

sealed interface EditProfileIntent {
    data class UpdateFirstName(val value: String) : EditProfileIntent
    data class UpdateLastName(val value: String) : EditProfileIntent
    data class UpdateEmail(val value: String) : EditProfileIntent
    data class UpdateUsername(val value: String) : EditProfileIntent
    data class UpdatePhoneNumber(val value: String) : EditProfileIntent
    data class UpdateAddress(val value: String) : EditProfileIntent
    data class SelectPicture(@Suppress("ArrayInDataClass") val bytes: ByteArray) : EditProfileIntent
    data object SaveProfile : EditProfileIntent
}

sealed interface EditProfileEffect {
    data object ProfileSaved : EditProfileEffect
}

/**
 * ViewModel for editing the user profile.
 * Manages form state, validation, and interaction with the [UserRepository] via MVI.
 */
class EditProfileViewModel(
    private val userRepository: UserRepository,
    private val sessionManager: SessionManager,
    private val globalNotifier: GlobalNotifier,
    private val profilePictureUploader: ProfilePictureUploader,
) : ViewModel() {

    val uiState: StateFlow<EditProfileUiState> field = MutableStateFlow(EditProfileUiState())

    private val effectChannel = Channel<EditProfileEffect>(Channel.BUFFERED)
    val effects: Flow<EditProfileEffect> = effectChannel.receiveAsFlow()

    init {
        viewModelScope.launch {
            sessionManager.userProfile.collect { user ->
                user?.let { nonNullUser ->
                    uiState.update { state ->
                        state.copy(
                            firstName = nonNullUser.firstName.orEmpty(),
                            lastName = nonNullUser.name.orEmpty(),
                            email = nonNullUser.email.orEmpty(),
                            username = nonNullUser.username.orEmpty(),
                            phoneNumber = nonNullUser.phoneNumber.orEmpty(),
                            address = nonNullUser.address.orEmpty(),
                        )
                    }
                }
            }
        }
    }

    fun onIntent(intent: EditProfileIntent) {
        when (intent) {
            is EditProfileIntent.UpdateFirstName -> updateFirstName(intent.value)
            is EditProfileIntent.UpdateLastName -> updateLastName(intent.value)
            is EditProfileIntent.UpdateEmail -> updateEmail(intent.value)
            is EditProfileIntent.UpdateUsername -> updateUsername(intent.value)
            is EditProfileIntent.UpdatePhoneNumber -> updatePhoneNumber(intent.value)
            is EditProfileIntent.UpdateAddress -> updateAddress(intent.value)
            is EditProfileIntent.SelectPicture -> onPictureSelected(intent.bytes)
            EditProfileIntent.SaveProfile -> saveProfile()
        }
    }

    fun updateFirstName(value: String) = uiState.update { it.copy(firstName = value) }
    fun updateLastName(value: String) = uiState.update { it.copy(lastName = value) }
    fun updateEmail(value: String) = uiState.update { it.copy(email = value) }
    fun updateUsername(value: String) = uiState.update { it.copy(username = value) }
    fun updatePhoneNumber(value: String) = uiState.update { it.copy(phoneNumber = value) }
    fun updateAddress(value: String) = uiState.update { it.copy(address = value) }

    fun onPictureSelected(bytes: ByteArray) = uiState.update { it.copy(pendingPicture = bytes) }

    private fun clearErrors() {
        uiState.update {
            it.copy(
                errorMessage = null,
                firstNameError = null,
                lastNameError = null,
                emailError = null,
                usernameError = null,
                phoneNumberError = null,
                addressError = null,
            )
        }
    }

    fun saveProfile(onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            uiState.update { it.copy(isLoading = true) }
            clearErrors()

            val pictureUrl = resolvePictureUrl().getOrElse { error ->
                uiState.update { it.copy(errorMessage = error.message, isLoading = false) }
                return@launch
            }

            when (val result = userRepository.updateUser(buildPayload(pictureUrl))) {
                is UserUpdateSuccess -> handleUpdateSuccess(onSuccess)
                is UserUpdateError -> handleUpdateError(result)
            }
            uiState.update { it.copy(isLoading = false) }
        }
    }

    private suspend fun resolvePictureUrl(): Result<String?> {
        val bytes = uiState.value.pendingPicture ?: return Result.success(null)
        return when (val userId = sessionManager.userProfile.value?.userId) {
            null -> Result.failure(PictureUploadException("Cannot upload picture: user not authenticated."))
            else -> runCatching { profilePictureUploader.upload(compressForAvatar(bytes), userId) }.fold(
                onSuccess = { Result.success(it) },
                onFailure = { cause ->
                    Result.failure(
                        PictureUploadException("Failed to upload profile picture: ${cause.message}", cause)
                    )
                }
            )
        }
    }

    private fun buildPayload(pictureUrl: String?): UpdateProfilePayload {
        val current = uiState.value
        return UpdateProfilePayload(
            username = current.username.ifBlank { null },
            email = current.email.ifBlank { null },
            lastName = current.lastName.ifBlank { null },
            firstName = current.firstName.ifBlank { null },
            phoneNumber = current.phoneNumber.ifBlank { null },
            address = current.address.ifBlank { null },
            picture = pictureUrl,
        )
    }

    private suspend fun handleUpdateSuccess(onSuccess: () -> Unit) {
        uiState.update { it.copy(pendingPicture = null) }
        sessionManager.refreshProfile()
        onSuccess()
        effectChannel.send(EditProfileEffect.ProfileSaved)
    }

    private fun handleUpdateError(result: UserUpdateError) {
        result.fieldErrors.forEach { (field, errors) -> applyFieldError(field, errors.firstOrNull()) }
        if (result.fieldErrors.isEmpty() && result.messageErrors.isNotEmpty()) {
            globalNotifier.showMessage(result.messageErrors.joinToString("\n"), ERROR)
        }
    }

    private fun applyFieldError(field: UserFieldErrorSource, error: String?) {
        uiState.update { state ->
            when (field) {
                FIRSTNAME -> state.copy(firstNameError = error)
                LASTNAME -> state.copy(lastNameError = error)
                EMAIL -> state.copy(emailError = error)
                USERNAME -> state.copy(usernameError = error)
                PHONE_NUMBER -> state.copy(phoneNumberError = error)
                ADDRESS -> state.copy(addressError = error)
                else -> state.copy(errorMessage = error)
            }
        }
    }
}
