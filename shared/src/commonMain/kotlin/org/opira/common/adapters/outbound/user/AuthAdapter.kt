package org.opira.common.adapters.outbound.user

import org.opira.user.application.ports.outbound.auth.SignupHandler
import org.opira.user.domain.core.UserRegistration

fun createSignupHandler(userRepository: UserRepository) = SignupHandler { email, username, password, roles ->
    userRepository.signUpUser(
        UserRegistration(
            email = email,
            username = username,
            password = password,
            roles = roles
        )
    )
}
