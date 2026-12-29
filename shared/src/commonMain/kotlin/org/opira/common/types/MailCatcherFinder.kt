package org.opira.common.types

/**
 * Finds the address where a stack that keeps its mails shows them, as the local demo does. `null` when the mails reach
 * their inbox, and when the stack does not say.
 */
fun interface MailCatcherFinder {
    suspend operator fun invoke(): String?
}
