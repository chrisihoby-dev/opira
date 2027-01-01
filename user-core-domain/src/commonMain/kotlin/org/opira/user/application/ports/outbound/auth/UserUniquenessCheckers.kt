package org.opira.user.application.ports.outbound.auth

import org.opira.user.domain.core.Email
import org.opira.user.domain.core.UniquenessCheckResponse

fun interface EmailUniquenessChecker {
    suspend operator fun invoke(email: Email): UniquenessCheckResponse
}

fun interface UsernameUniquenessChecker {
    suspend operator fun invoke(username: String): UniquenessCheckResponse
}
