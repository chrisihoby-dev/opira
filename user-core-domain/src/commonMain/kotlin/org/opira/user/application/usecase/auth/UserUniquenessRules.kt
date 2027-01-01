package org.opira.user.application.usecase.auth

import arrow.core.raise.ExperimentalRaiseAccumulateApi
import arrow.core.raise.RaiseAccumulate
import arrow.core.raise.context.ensureOrAccumulate
import org.opira.user.application.ports.outbound.auth.EmailUniquenessChecker
import org.opira.user.application.ports.outbound.auth.UsernameUniquenessChecker
import org.opira.user.domain.core.DomainError
import org.opira.user.domain.core.Email
import org.opira.user.domain.core.UniquenessCheckError
import org.opira.user.domain.core.UniquenessCheckResult
import org.opira.user.domain.core.UserFieldErrorSource

@OptIn(ExperimentalRaiseAccumulateApi::class)
context(_: RaiseAccumulate<DomainError>)
suspend fun validateEmailUniqueness(
    newValue: Email?,
    oldValue: Email?,
    message: String,
    uniquenessChecker: EmailUniquenessChecker
) {
    if (newValue != null && newValue != oldValue) {
        when (val result = uniquenessChecker(newValue)) {
            is UniquenessCheckResult -> ensureOrAccumulate(!result.exists) {
                DomainError(message, UserFieldErrorSource.EMAIL)
            }

            is UniquenessCheckError -> ensureOrAccumulate(false) {
                DomainError(result.message, UserFieldErrorSource.GENERIC)
            }
        }
    }
}

@OptIn(ExperimentalRaiseAccumulateApi::class)
context(_: RaiseAccumulate<DomainError>)
suspend fun validateUsernameUniqueness(
    newValue: String?,
    oldValue: String?,
    message: String,
    uniquenessChecker: UsernameUniquenessChecker
) {
    if (newValue != null && newValue != oldValue) {
        when (val result = uniquenessChecker(newValue)) {
            is UniquenessCheckResult -> ensureOrAccumulate(!result.exists) {
                DomainError(message, UserFieldErrorSource.USERNAME)
            }

            is UniquenessCheckError -> ensureOrAccumulate(false) {
                DomainError(result.message, UserFieldErrorSource.GENERIC)
            }
        }
    }
}
