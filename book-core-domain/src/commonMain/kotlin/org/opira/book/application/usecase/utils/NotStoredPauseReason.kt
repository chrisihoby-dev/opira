package org.opira.book.application.usecase.utils

/**
 * The pause reason shown to the user when a batch was collected but not stored: how many books, and why, in the store's
 * own words. Both collection engines return the batch to the queue first, so a resume collects it again.
 */
internal fun notStoredPauseReason(bookCount: Int, reason: String): String {
    val books = if (bookCount == 1) "1 collected book" else "$bookCount collected books"
    return "$books could not be saved: ${reason.trim().trimEnd('.')}. Resume the session to collect them again."
}
