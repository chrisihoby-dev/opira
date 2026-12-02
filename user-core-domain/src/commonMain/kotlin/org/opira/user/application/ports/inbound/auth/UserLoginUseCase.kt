package org.opira.user.application.ports.inbound.auth

import org.opira.user.domain.core.LoginCommand
import org.opira.user.domain.core.LoginResponse

fun interface UserLoginUseCase {
    suspend operator fun invoke(command: LoginCommand): LoginResponse
}
