package org.opira.user.application.ports.inbound.auth

import org.opira.user.domain.core.SignupBaseResponse
import org.opira.user.domain.core.SignupCommand

fun interface UserSignupUseCase {
    suspend operator fun invoke(
        command: SignupCommand
    ): SignupBaseResponse
}
