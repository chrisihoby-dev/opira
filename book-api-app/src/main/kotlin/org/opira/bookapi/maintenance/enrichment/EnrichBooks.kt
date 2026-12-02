package org.opira.bookapi.maintenance.enrichment

import java.nio.file.Path
import kotlin.system.exitProcess
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.runBlocking
import com.mongodb.kotlin.client.coroutine.MongoDatabase
import org.opira.bookapi.application.adapters.outbound.errorFixer.AiFixerSettings
import org.opira.bookapi.application.adapters.outbound.errorFixer.buildKoogDescriptionWriter
import org.opira.bookapi.application.adapters.outbound.persistence.MongoValidatedBookRepository
import org.opira.bookapi.infrastructure.config.createMongoClient

private const val DEFAULT_ENDPOINT = "mongodb://localhost:27017"
private const val DEFAULT_OPEN_LIBRARY_URL = "https://openlibrary.org"
private const val LOOKUP_TIMEOUT_SECONDS = 8L
private const val DEFAULT_AI_MODEL = "deepseek/deepseek-chat-v3-0324"
private const val DEFAULT_AI_TIMEOUT_SECONDS = 60L
private const val USAGE_EXIT_CODE = 2

private const val USAGE = """
Usage (dry run unless --apply):
  --missing=description,cover   keep records that lack all of these fields
  --present=isbn                keep records that have these fields
  --source=all|api|scrap        where the records were collected (default all)
  --stage=catalog|ai            catalog (default) or the opt-in AI description stage
  --sources=catalog,openlibrary catalogs to ask (default catalog; not for the ai stage)
  --every=K                     take about one record in K, spread over the whole queue (a representative sample)
  --limit=N                     look at most N records in this invocation
  --daily-budget=N              ask the catalogs for at most N records in this invocation
  --resume=RUN_ID               continue a stopped run (needs --apply)
  --undo=RUN_ID                 put the records of a run back as they were
  --sample-size=N --sample-dir=PATH --database=NAME --apply
"""

/**
 * Entry point of the bulk enrichment (see [BulkEnrichment]).
 *
 * Dry run (default): `./gradlew :book-api-app:enrichBooks -Pmissing=description -Ppresent=isbn -Plimit=200`
 * Apply:             add `-Papply`
 * Resume / undo:     `-Presume=RUN_ID -Papply` / `-Pundo=RUN_ID`
 *
 * Elsewhere (the installed distribution): run the class `org.opira.bookapi.maintenance.enrichment.EnrichBooksKt` with
 * every jar of the distribution's `lib` folder on the class path. It reads `MONGO_ENDPOINT` like the application does
 * and never prints it. Back the collections up first (`mongodump`) before using `--apply`.
 */
fun main(args: Array<String>) {
    parseEnrichmentArgs(args).fold(
        ifLeft = { message ->
            System.err.println(message)
            System.err.println(USAGE)
            exitProcess(USAGE_EXIT_CODE)
        },
        ifRight = { command -> runBlocking { execute(command) } },
    )
}

private suspend fun execute(command: EnrichmentCommand) {
    val endpoint = System.getenv("MONGO_ENDPOINT") ?: DEFAULT_ENDPOINT
    val owner = "${System.getenv("COMPUTERNAME") ?: System.getenv("HOSTNAME") ?: "host"}:${ProcessHandle.current().pid()}"
    createMongoClient(endpoint).use { client ->
        val database = client.getDatabase(command.database)
        when (command) {
            is EnrichmentCommand.Undo -> println(assembleUndo(database, owner).undo(command.runId).toText())
            is EnrichmentCommand.Enrich -> enrich(command, database, owner)
        }
    }
}

private suspend fun enrich(command: EnrichmentCommand.Enrich, database: MongoDatabase, owner: String) {
    val options = command.options
    println("Bulk enrichment on database '${command.database}' (${if (options.apply) "APPLY" else "dry run"}, ${options.stage.key} stage)")
    val breaker = RateLimitBreaker()
    val sampleDirectory = Path.of(command.sampleDirectory)
    when (options.stage) {
        EnrichmentStage.CATALOG -> buildEnrichmentLookup(
            sources = options.sources,
            openLibraryUrl = System.getenv("OPEN_LIBRARY_URL") ?: DEFAULT_OPEN_LIBRARY_URL,
            timeout = LOOKUP_TIMEOUT_SECONDS.seconds,
            findBookByIsbn = MongoValidatedBookRepository(database)::findBookById,
            breaker = breaker,
        ).use { lookup ->
            println(assembleEnrichment(database, catalogStage(lookup, breaker), sampleDirectory, owner).run(options).toText())
        }
        EnrichmentStage.AI -> runAiStage(options, database, breaker, sampleDirectory, owner)
    }
}

/** The AI stage needs the key of the language model; without it nothing is asked. The key is never printed. */
private suspend fun runAiStage(
    options: EnrichmentOptions,
    database: MongoDatabase,
    breaker: RateLimitBreaker,
    sampleDirectory: Path,
    owner: String,
) {
    val apiKey = System.getenv("OPENROUTER_API_KEY").orEmpty()
    if (apiKey.isBlank()) {
        println("The AI stage needs OPENROUTER_API_KEY. Nothing was asked.")
        return
    }
    val model = System.getenv("OPENROUTER_MODEL")?.takeIf { it.isNotBlank() } ?: DEFAULT_AI_MODEL
    val timeout = (System.getenv("OPENROUTER_TIMEOUT_SECONDS")?.toLongOrNull() ?: DEFAULT_AI_TIMEOUT_SECONDS).seconds
    buildKoogDescriptionWriter(AiFixerSettings(apiKey = apiKey, model = model, timeout = timeout)).use { writer ->
        println(assembleEnrichment(database, aiStage(writer, breaker, model), sampleDirectory, owner).run(options).toText())
    }
}
