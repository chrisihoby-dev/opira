package org.opira.bookapi.infrastructure.seed

import kotlinx.coroutines.CancellationException
import org.opira.book.application.ports.inbound.book.BooksValidationResult
import org.opira.book.application.ports.inbound.book.BooksValidationStorageUseCase
import org.opira.book.application.ports.outbound.errorFixer.BookErrorsSaver
import org.opira.book.domain.model.book.model.BaseBookDomainError
import org.opira.book.domain.model.book.model.DomainBaseBookErrorWithId
import org.slf4j.LoggerFactory

/** Has the catalogue seed been applied to this database? */
fun interface IsCatalogSeeded {
    suspend operator fun invoke(): Boolean
}

/** Records that the catalogue seed has been applied to this database. Idempotent. */
fun interface MarkCatalogSeeded {
    suspend operator fun invoke()
}

sealed interface CatalogSeedOutcome {
    /** The marker was found: nothing was done, so later edits of the seeded books are never overwritten. */
    data object AlreadySeeded : CatalogSeedOutcome

    data class Seeded(val books: Int) : CatalogSeedOutcome

    /** Nothing is marked: the next start tries again (saving the same books again changes nothing). */
    data class Failed(val reason: String) : CatalogSeedOutcome
}

/**
 * Saves the bundled catalogue once per database, through the same validated save path as every collected book
 * (validation, then an upsert keyed by ISBN), never straight into the `books` collection.
 *
 * The marker is written only when every book was saved. Two instances starting together may both seed: harmless, the
 * second upsert of a book changes nothing. A refused book is reported in the outcome and never lands in the triage:
 * a bad bundled file is a defect, not data to review (a test checks that the real file validates).
 */
context(isSeeded: IsCatalogSeeded, markSeeded: MarkCatalogSeeded, saveBooks: BooksValidationStorageUseCase)
suspend fun seedCatalog(catalog: SeedCatalog): CatalogSeedOutcome {
    if (isSeeded()) return CatalogSeedOutcome.AlreadySeeded

    val refused = mutableListOf<BaseBookDomainError>()
    val result = saveBooks(
        bookInfos = catalog.books.map { it.toBookInfo() },
        authorsRequired = true,
        bookErrorsSaver = BookErrorsSaver { refused += it },
    )
    return when (result) {
        is BooksValidationResult.ValidationSuccess -> {
            markSeeded()
            CatalogSeedOutcome.Seeded(result.books.size)
        }
        is BooksValidationResult.PartialValidationSuccess, is BooksValidationResult.ValidationFailure -> {
            val ids = refused.filterIsInstance<DomainBaseBookErrorWithId>().map { it.id }.distinct()
            CatalogSeedOutcome.Failed("${refused.size} problem(s) in the bundled catalogue, for the record ids $ids")
        }
    }
}

/** Startup wrapper of [seedCatalog]: never fails the application, and logs one line with counts only. */
object CatalogSeedBootstrapper {
    private val logger = LoggerFactory.getLogger(CatalogSeedBootstrapper::class.java)

    suspend fun bootstrap(
        isSeeded: IsCatalogSeeded,
        markSeeded: MarkCatalogSeeded,
        saveBooks: BooksValidationStorageUseCase,
        catalog: SeedCatalog = loadSeedCatalog(),
    ): CatalogSeedOutcome {
        val outcome = try {
            seedCatalog(catalog = catalog, isSeeded = isSeeded, markSeeded = markSeeded, saveBooks = saveBooks)
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            CatalogSeedOutcome.Failed("${e::class.simpleName}: ${e.message}")
        }
        when (outcome) {
            CatalogSeedOutcome.AlreadySeeded -> logger.info("Catalogue seed already applied; nothing to do.")
            is CatalogSeedOutcome.Seeded -> logger.info("Catalogue seed applied: {} books saved.", outcome.books)
            is CatalogSeedOutcome.Failed ->
                logger.error("Catalogue seed failed, it will be tried again at the next start: {}", outcome.reason)
        }
        return outcome
    }
}
