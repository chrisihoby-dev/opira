package org.opira.bookapi.maintenance.covers

import com.mongodb.kotlin.client.coroutine.MongoDatabase
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.storage.Storage
import io.github.jan.supabase.storage.storage
import kotlin.system.exitProcess
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.runBlocking
import org.opira.book.application.ports.outbound.book.ArchivedCoverFinder
import org.opira.book.application.ports.outbound.book.CoverArchiver
import org.opira.book.application.ports.outbound.book.CoverImageSaver
import org.opira.book.application.usecase.collection.coverCopiesOf
import org.opira.bookapi.application.adapters.outbound.persistence.MongoCoverCopyFinder
import org.opira.bookapi.application.adapters.outbound.storage.HttpCoverArchiver
import org.opira.bookapi.application.adapters.outbound.storage.SupabaseCoverImageSaver
import org.opira.bookapi.application.adapters.outbound.storage.newCoverHttpClient
import org.opira.bookapi.infrastructure.config.createMongoClient
import org.opira.bookapi.infrastructure.config.parseCoverSources

private const val DEFAULT_ENDPOINT = "mongodb://localhost:27017"
private const val DEFAULT_STORAGE_DOMAIN = "localhost:54321"
private const val DEFAULT_BUCKET = "images"
private const val DEFAULT_COVER_FOLDER = "books-cover"
private const val DEFAULT_TIMEOUT_SECONDS = 10L
private const val USAGE_EXIT_CODE = 2

private const val USAGE = """
Usage (dry run unless --apply; valid books only):
  --source=NAME        the source whose covers are copied: gutenberg, open-library, google-books, books-to-scrape.
                       With --apply it must be switched on in COVER_COPY_SOURCES (the operator's choice).
  --limit=N            look at most N books in this invocation (default $DEFAULT_COVER_LIMIT)
  --resume=RUN_ID      continue a stopped run (needs --apply; the run keeps its source)
  --undo=RUN_ID        put back the covers a run changed
  --database=NAME --apply
"""

/**
 * Entry point of the cover backfill (see [CoverBackfill]).
 *
 * In the Docker stack, inside the book API container, which has every setting it needs:
 * `docker compose exec book-api java -cp "/app/lib/"'*' org.opira.bookapi.maintenance.covers.CopyBookCoversKt --source=gutenberg --limit=50`
 * On a host: `./gradlew :book-api-app:copyBookCovers -Psource=gutenberg -Plimit=50` (add `-Papply` to change data).
 *
 * It reads the settings the book API reads (`MONGO_ENDPOINT`, `SUPABASE_DOMAIN`, `SUPABASE_SERVICE_ROLE`,
 * `COVER_COPY_SOURCES`, `COVER_COPY_CONTACT`, `COVER_COPY_TIMEOUT_SECONDS`) and never prints them. Back `books` up
 * first (`mongodump`) before a large run with `--apply`.
 */
fun main(args: Array<String>) {
    parseCoverBackfillArgs(args).fold(
        ifLeft = { message ->
            System.err.println(message)
            System.err.println(USAGE)
            exitProcess(USAGE_EXIT_CODE)
        },
        ifRight = { command -> runBlocking { execute(command) } },
    )
}

private suspend fun execute(command: CoverBackfillCommand) {
    val owner = "${System.getenv("COMPUTERNAME") ?: System.getenv("HOSTNAME") ?: "host"}:${ProcessHandle.current().pid()}"
    createMongoClient(System.getenv("MONGO_ENDPOINT") ?: DEFAULT_ENDPOINT).use { client ->
        val database = client.getDatabase(command.database)
        val books = CoverBackfillBooks(database)
        val store = CoverBackfillStore(database)
        val report = when (command) {
            is CoverBackfillCommand.Undo -> CoverBackfillUndo(books, store, owner).undo(command.runId)
            is CoverBackfillCommand.Copy -> copy(command, database, books, store, owner)
        }
        println(report.toText())
    }
}

/** Copies through the same archiver, storage and lookup the book API's integration uses. */
private suspend fun copy(
    command: CoverBackfillCommand.Copy,
    database: MongoDatabase,
    books: CoverBackfillBooks,
    store: CoverBackfillStore,
    owner: String,
): CoverBackfillReport {
    val switchedOn = try {
        parseCoverSources(System.getenv("COVER_COPY_SOURCES").orEmpty())
    } catch (e: IllegalArgumentException) {
        return CoverBackfillReport(dryRun = !command.apply, command.source, command.resumeRunId, refusal = e.message)
    }
    val timeout = (System.getenv("COVER_COPY_TIMEOUT_SECONDS")?.toLongOrNull()?.takeIf { it > 0 } ?: DEFAULT_TIMEOUT_SECONDS).seconds
    val supabase = createSupabaseClient(
        supabaseUrl = System.getenv("SUPABASE_DOMAIN") ?: DEFAULT_STORAGE_DOMAIN,
        supabaseKey = System.getenv("SUPABASE_SERVICE_ROLE").orEmpty(),
    ) { install(Storage) }
    val saver = SupabaseCoverImageSaver(supabase.storage.from(DEFAULT_BUCKET), DEFAULT_COVER_FOLDER)
    return newCoverHttpClient(contact = System.getenv("COVER_COPY_CONTACT").orEmpty(), timeout = timeout).use { http ->
        val archiver = HttpCoverArchiver(client = http, saveCover = CoverImageSaver(saver::save), timeout = timeout)
        val finder = ArchivedCoverFinder(MongoCoverCopyFinder(database)::find)
        val copying = CoverCopying(
            copiesOf = { links -> coverCopiesOf(archiveCover = CoverArchiver(archiver::archive), findCopies = finder, links = links) },
            findCopies = { links -> finder(links) },
            isPausedFor = archiver::isPausedFor,
            switchedOn = switchedOn,
        )
        try {
            CoverBackfill(books, store, copying, owner).run(command)
        } finally {
            supabase.close()
        }
    }
}
