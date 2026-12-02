package org.opira.user.application.ports.inbound.auth

import org.opira.user.domain.core.BootstrapAdminCommand
import org.opira.user.domain.core.BootstrapAdminResponse

fun interface BootstrapAdminUseCase {
    suspend operator fun invoke(command: BootstrapAdminCommand): BootstrapAdminResponse
}
