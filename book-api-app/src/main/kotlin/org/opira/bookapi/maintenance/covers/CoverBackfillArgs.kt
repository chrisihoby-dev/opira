package org.opira.bookapi.maintenance.covers

import arrow.core.Either
import arrow.core.raise.either
import arrow.core.raise.ensure
import arrow.core.raise.ensureNotNull
import org.opira.book.domain.model.book.model.CoverSource

private const val DEFAULT_DATABASE = "books-db"
private const val APPLY_SWITCH = "--apply"
private const val FLAG_PREFIX = "--"

/** How many books one invocation looks at when `--limit` is not given: small, so a first run stays polite. */
internal const val DEFAULT_COVER_LIMIT = 100

private val KNOWN_FLAGS = setOf("source", "limit", "resume", "undo", "database")

/** What the command line asks for. */
internal sealed interface CoverBackfillCommand {
    val database: String

    /**
     * Copy the covers of [source] (null when [resumeRunId] continues a run, which keeps its own source), looking at
     * most at [limit] books. Nothing is written unless [apply].
     */
    data class Copy(
        override val database: String,
        val source: CoverSource?,
        val limit: Int,
        val apply: Boolean,
        val resumeRunId: String?,
    ) : CoverBackfillCommand

    /** Put back the covers a run changed. */
    data class Undo(override val database: String, val runId: String) : CoverBackfillCommand
}

/**
 * Reads the command line. The switch is `--apply`; every other option is `--name=value`: `--source=NAME` (a setting
 * name of `COVER_COPY_SOURCES`, such as `gutenberg`), `--limit=N`, `--resume=RUN_ID`, `--undo=RUN_ID`,
 * `--database=NAME`.
 *
 * An option that is not understood is an error and never ignored: a typo must not turn into a wider run.
 */
internal fun parseCoverBackfillArgs(args: Array<String>): Either<String, CoverBackfillCommand> = either {
    val flags = args.filter { it != APPLY_SWITCH }.map { it.removePrefix(FLAG_PREFIX).split("=", limit = 2) }
    flags.forEach { parts ->
        ensure(parts[0] in KNOWN_FLAGS) { "Unknown option: $FLAG_PREFIX${parts[0]}" }
        ensure(parts.size == 2 && parts[1].isNotBlank()) {
            "Option $FLAG_PREFIX${parts[0]} needs a value: $FLAG_PREFIX${parts[0]}=VALUE"
        }
    }
    val values = flags.associate { parts -> parts[0] to parts[1] }
    val apply = APPLY_SWITCH in args
    val database = values["database"] ?: DEFAULT_DATABASE
    val undo = values["undo"]
    val resume = values["resume"]
    if (undo != null) {
        ensure(values.keys - "database" == setOf("undo") && !apply) { "--undo takes no other option than --database." }
        return@either CoverBackfillCommand.Undo(database, undo)
    }
    ensure(resume == null || apply) { "--resume needs --apply." }
    ensure(resume == null || "source" !in values) { "--resume continues the run's own source: leave --source out." }
    val source = values["source"]?.let { name ->
        ensureNotNull(CoverSource.entries.firstOrNull { it.settingName == name.trim().lowercase() }) {
            "Unknown --source: $name. Use one of: ${CoverSource.entries.joinToString { it.settingName }}."
        }
    }
    ensure(source != null || resume != null) { "Name the source to copy: --source=NAME." }
    val limit = values["limit"]?.let { text ->
        ensureNotNull(text.toIntOrNull()?.takeIf { it > 0 }) { "--limit must be a positive number." }
    } ?: DEFAULT_COVER_LIMIT
    CoverBackfillCommand.Copy(database, source, limit, apply, resume)
}
