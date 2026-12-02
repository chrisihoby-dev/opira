package org.opira.user.domain.core

data class DomainError(
    val message: String,
    val source: UserFieldErrorSource = UserFieldErrorSource.GENERIC
)
