package org.opira.common.adapters.outbound.user

import org.opira.user.application.ports.outbound.auth.SignupHandler
import org.opira.user.domain.core.RegistrationError
import org.opira.user.domain.core.SignupError
import org.opira.user.domain.core.SignupSuccess
import org.opira.user.domain.core.UserEntity
import org.opira.user.domain.core.UserRegistration


fun createSignupHandler(userRepository: UserRepository) = SignupHandler { email, username, password, roles ->
    when (
        val signupResponse =
            userRepository.signUpUser(
                UserRegistration(
                    email = email,
                    username = username,
                    password = password,
                    roles = roles
                )
            )
    ) {
        is UserRegistration -> SignupSuccess(
            userId = signupResponse.userId.orEmpty(),
            email = signupResponse.email,
            emailConfirmationRequired = signupResponse.emailConfirmationRequired,
        )
        is UserEntity -> SignupSuccess(userId = signupResponse.userId.orEmpty(), email = signupResponse.email)
        is RegistrationError -> SignupError(
            messageErrors = signupResponse.messageErrors,
            fieldErrors = signupResponse.fieldErrors
        )
    }
}
