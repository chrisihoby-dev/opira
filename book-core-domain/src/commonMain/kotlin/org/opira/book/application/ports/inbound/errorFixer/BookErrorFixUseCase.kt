package org.opira.book.application.ports.inbound.errorFixer

import org.opira.book.domain.model.book.model.BookFixResponse
import org.opira.book.domain.model.book.model.BookToFix

/**
 * Inbound port: proposes fixes for the mandatory fields missing from a stored book.
 *
 * Declared as a Kotlin [fun interface] to promote lightweight functional implementation.
 */
fun interface BookErrorFixUseCase {
    /**
     * @param adminId who asked; the usage limits are counted per admin.
     * @param bookToFix the book as stored (never client-supplied values).
     * @return a [BookFixResponse]: a reviewable proposal, the reason there is none, an external failure, or a refusal
     * because a usage limit was reached.
     */
    suspend fun fix(adminId: String, bookToFix: BookToFix): BookFixResponse
}
