package org.opira.user.application.ports.outbound.auth

import org.opira.user.domain.core.UniquenessCheckResponse

fun interface EmailUniquenessChecker {
    suspend operator fun invoke(email: String): UniquenessCheckResponse
}

fun interface UsernameUniquenessChecker {
    suspend operator fun invoke(username: String): UniquenessCheckResponse
}
