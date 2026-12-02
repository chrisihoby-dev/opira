package org.opira.bookapi.maintenance.enrichment

import arrow.core.Either
import arrow.core.raise.Raise
import arrow.core.raise.either
import arrow.core.raise.ensure
import arrow.core.raise.ensureNotNull
import org.opira.book.domain.model.book.model.MissingField

private const val DEFAULT_DATABASE = "books-db"
private const val DEFAULT_SAMPLE_DIRECTORY = "build/enrichment"
private const val APPLY_SWITCH = "--apply"
private const val FLAG_PREFIX = "--"

/** What the command line asks for. */
internal sealed interface EnrichmentCommand {
    val database: String

    data class Enrich(
        override val database: String,
        val options: EnrichmentOptions,
        val sampleDirectory: String,
    ) : EnrichmentCommand

    data class Undo(override val database: String, val runId: String) : EnrichmentCommand
}

private val KNOWN_FLAGS = setOf(
    "stage", "missing", "present", "source", "sources", "every", "limit", "daily-budget", "resume", "undo", "sample-size",
    "sample-dir", "database",
)

/**
 * Reads the command line. The switch is `--apply`; every other option is `--name=value`:
 * `--missing=description,cover` `--present=isbn` `--source=all|api|scrap` `--sources=catalog,openlibrary`
 * `--stage=catalog|ai` `--every=K` `--limit=N` `--daily-budget=N` `--resume=RUN_ID` `--undo=RUN_ID` `--sample-size=N` `--sample-dir=PATH`
 * `--database=NAME`.
 *
 * An option that is not understood is an error and never ignored: a typo must not turn into a wider run.
 */
internal fun parseEnrichmentArgs(args: Array<String>): Either<String, EnrichmentCommand> = either {
    val flags = args.filter { it != APPLY_SWITCH }.map { it.removePrefix(FLAG_PREFIX).split("=", limit = 2) }
    flags.forEach { parts ->
        ensure(parts[0] in KNOWN_FLAGS) { "Unknown option: $FLAG_PREFIX${parts[0]}" }
        ensure(parts.size == 2 && parts[1].isNotBlank()) { "Option $FLAG_PREFIX${parts[0]} needs a value: $FLAG_PREFIX${parts[0]}=VALUE" }
    }
    val values = flags.associate { (name, value) -> name to value }
    val database = values["database"] ?: DEFAULT_DATABASE
    val undo = values["undo"]
    if (undo != null) {
        EnrichmentCommand.Undo(database, undo)
    } else {
        enrichCommand(values, database, apply = APPLY_SWITCH in args)
    }
}

/** The AI stage looks at records whose description is the only gap, unless the command line says otherwise. */
private val AI_MISSING = setOf(MissingField.DESCRIPTION)
private val AI_PRESENT = setOf(MissingField.TITLE, MissingField.AUTHORS, MissingField.COVER, MissingField.ISBN)

private fun Raise<String>.enrichCommand(values: Map<String, String>, database: String, apply: Boolean): EnrichmentCommand {
    val stage = values["stage"]?.let { ensureNotNull(EnrichmentStage.fromKey(it)) { "Unknown --stage: $it. Use: catalog, ai." } }
        ?: EnrichmentStage.CATALOG
    ensure(stage == EnrichmentStage.CATALOG || "sources" !in values) { "--sources applies to the catalog stage only." }
    val aiDefaults = stage == EnrichmentStage.AI && "missing" !in values && "present" !in values
    val filter = EnrichmentFilter(
        missing = if (aiDefaults) AI_MISSING else fields(values, "missing"),
        present = if (aiDefaults) AI_PRESENT else fields(values, "present"),
        source = values["source"]?.let { ensureNotNull(QueueSource.fromKey(it)) { "Unknown --source: $it" } } ?: QueueSource.ALL,
        every = positive(values, "every"),
    )
    val sources = values["sources"]?.split(",")
        ?.map { ensureNotNull(EnrichmentSource.fromKey(it)) { "Unknown source: $it. Use: ${sourceKeys()}." } }
        ?.toSet()
        ?: setOf(EnrichmentSource.CATALOG)
    return EnrichmentCommand.Enrich(
        database = database,
        options = EnrichmentOptions(
            filter = filter,
            sources = sources,
            stage = stage,
            apply = apply,
            limit = positive(values, "limit"),
            budget = positive(values, "daily-budget"),
            resumeRunId = values["resume"],
            sampleSize = positive(values, "sample-size") ?: EnrichmentOptions.DEFAULT_SAMPLE_SIZE,
        ),
        sampleDirectory = values["sample-dir"] ?: DEFAULT_SAMPLE_DIRECTORY,
    )
}

private fun sourceKeys() = EnrichmentSource.entries.joinToString { it.key }

private fun Raise<String>.fields(values: Map<String, String>, flag: String): Set<MissingField> =
    values[flag]?.split(",")
        ?.map { ensureNotNull(MissingField.fromKey(it)) { "Unknown field in --$flag: $it. Use: ${MissingField.entries.joinToString { f -> f.key }}." } }
        ?.toSet()
        .orEmpty()

private fun Raise<String>.positive(values: Map<String, String>, flag: String): Int? =
    values[flag]?.let { text -> ensureNotNull(text.toIntOrNull()?.takeIf { it > 0 }) { "--$flag must be a positive number." } }
