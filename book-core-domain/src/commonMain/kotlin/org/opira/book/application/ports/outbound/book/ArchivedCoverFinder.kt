package org.opira.book.application.ports.outbound.book

/**
 * Outbound port: finds the covers already copied into the stack's storage from some of [links][invoke], so a book
 * collected again reuses its copy instead of downloading the cover a second time.
 *
 * Answers, for each link a stored book or collected record keeps as its original cover, the path of its copy. Links
 * without a copy are left out. Best effort: when the records cannot be read, the answer is empty (the covers are then
 * downloaded again, which is harmless), never an exception.
 */
fun interface ArchivedCoverFinder {
    suspend operator fun invoke(links: Set<String>): Map<String, String>
}
