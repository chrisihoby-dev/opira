package org.opira.user.application.usecase.auth

import org.opira.user.application.ports.outbound.auth.LoginHandler
import org.opira.user.application.ports.outbound.auth.SsoHandler
import org.opira.user.domain.core.LoginResponse
import org.opira.user.domain.core.SsoLoginCommand
import org.opira.user.domain.core.StandardLoginCommand

context(loginHandler: LoginHandler)
suspend fun standardLogin(
    command: StandardLoginCommand
): LoginResponse {
    return loginHandler(email = command.email, password = command.password)
}

context(ssoHandler: SsoHandler)
suspend fun ssoLogin(
    command: SsoLoginCommand
): LoginResponse {
    return ssoHandler(provider = command.provider)
}
