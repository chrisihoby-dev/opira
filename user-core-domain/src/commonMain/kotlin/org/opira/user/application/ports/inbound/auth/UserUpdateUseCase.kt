package org.opira.user.application.ports.inbound.auth

import org.opira.user.domain.core.UpdateUserCommand
import org.opira.user.domain.core.UserUpdateResponse

fun interface UserUpdateUseCase {
    suspend operator fun invoke(
        command: UpdateUserCommand
    ): UserUpdateResponse
}
