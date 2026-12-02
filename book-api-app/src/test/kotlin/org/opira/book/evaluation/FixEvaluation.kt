package org.opira.book.evaluation

import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpRedirect
import io.ktor.client.request.get
import io.ktor.client.request.head
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTimedValue
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.Serializable
import org.opira.book.application.ports.outbound.errorFixer.BookMetadataLookup
import org.opira.book.application.ports.outbound.errorFixer.FillerResponse
import org.opira.book.application.ports.outbound.errorFixer.MissingFieldsFiller
import org.opira.book.application.usecase.errorFixer.proposeBookFix
import org.opira.book.domain.model.book.model.BookFixResponse
import org.opira.book.domain.model.book.model.LookupQuery
import org.opira.book.domain.model.book.model.LookupResult
import org.opira.book.domain.model.book.model.MissingField
import org.opira.bookapi.application.adapters.outbound.errorFixer.AiFixerSettings
import org.opira.bookapi.application.adapters.outbound.errorFixer.ModelUsage
import org.opira.bookapi.application.adapters.outbound.errorFixer.buildKoogBookErrorFixer
import org.opira.bookapi.application.adapters.outbound.lookup.LookupSettings
import org.opira.bookapi.application.adapters.outbound.lookup.buildBookMetadataLookup
import org.opira.common.utils.loadDotEnvIfPresent

private const val DEFAULT_MODELS = "deepseek/deepseek-chat-v3-0324"
private const val OPENROUTER_MODELS_URL = "https://openrouter.ai/api/v1/models"
private const val GOOGLE_BOOKS_URL = "https://www.googleapis.com/books/v1/volumes"
private const val OPEN_LIBRARY_URL = "https://openlibrary.org"
private const val BASELINE = "lookup-only"
private const val MODEL_CONCURRENCY = 4
private const val MODEL_TIMEOUT_SECONDS = 60
private const val LOOKUP_TIMEOUT_SECONDS = 15
private const val PERCENT = 100.0
private const val SLOWEST_PERCENTILE = 0.95
private const val SNIPPET_LENGTH = 240
private const val LOOKUP_ATTEMPTS = 3
private const val RETRY_DELAY_SECONDS = 3

/**
 * Manual evaluation of the book fixer: runs the real pipeline (real Google Books and Open Library, the real Koog
 * fixer) over the golden set for each model and reports accuracy, wrong answers, model failures, latency and cost.
 * It spends API quota and money, so it is not part of the gate. Run it with:
 *
 *     ./gradlew :book-api-app:evaluateBookFixer -Pmodels=deepseek/deepseek-chat-v3-0324,openai/gpt-4o-mini
 *
 * Needs `OPENROUTER_API_KEY` and `GOOGLE_BOOKS_API_KEY` (from the environment or the repository `.env`). The first
 * pass, `lookup-only`, runs the same pipeline with a model that answers nothing, so every other pass shows what its
 * model adds on top of the catalogs. The catalog lookup of our own database is switched off: the masked books are in it.
 */
fun main(args: Array<String>) = runBlocking {
    loadDotEnvIfPresent()
    val options = args.associate { arg -> arg.removePrefix("--").substringBefore('=') to arg.substringAfter('=', "") }
    val models = (options["models"] ?: DEFAULT_MODELS).split(',').map { it.trim() }.filter { it.isNotEmpty() }
    val outDir = File(options["out"] ?: "build/evaluation").also { it.mkdirs() }
    val limit = options["limit"]?.toIntOrNull()
    val openRouterKey = env("OPENROUTER_API_KEY")
    val googleKey = env("GOOGLE_BOOKS_API_KEY")

    val entries = loadGoldenSet().entries.let { all -> if (limit != null) all.take(limit) else all }
    println("Golden set: ${entries.size} books (${entries.count { it.set == "masked" }} masked, ${entries.count { it.set == "real" }} real)")

    val lookup = MemoizedLookup(
        buildBookMetadataLookup(
            LookupSettings(GOOGLE_BOOKS_URL, googleKey, OPEN_LIBRARY_URL, LOOKUP_TIMEOUT_SECONDS.seconds),
            findBookByIsbn = { null },
        ),
    )
    val httpClient = HttpClient(CIO) { followRedirects = true; install(HttpRedirect) }
    val covers = CoverChecker(httpClient)
    val prices = fetchPrices(httpClient)

    val reports = mutableListOf<ConfigReport>()
    reports += runConfig(BASELINE, entries, lookup, MissingFieldsFiller { _, _ -> FillerResponse.Suggestion() }, covers, Usage(), null)
    if (lookup.warnings > 0) println("WARNING: ${lookup.warnings} lookup warnings remained after retries; some sources were unavailable for part of the run.")
    for (model in models) {
        val usage = Usage()
        val fixer = buildKoogBookErrorFixer(AiFixerSettings(openRouterKey, model, MODEL_TIMEOUT_SECONDS.seconds), onUsage = usage::add)
        fixer.use { reports += runConfig(model, entries, lookup, it, covers, usage, prices[model]) }
    }

    outDir.resolve("report.json").writeText(evaluationJson.encodeToString(ReportFile.serializer(), ReportFile(reports)))
    reports.forEach { writeReview(outDir, it) }
    reports.forEach { printSummary(it, entries) }
    println("\nFull results: ${outDir.absolutePath}")
    httpClient.close()
}

private fun env(name: String): String =
    (System.getenv(name) ?: System.getProperty(name))?.takeIf { it.isNotBlank() } ?: error("$name is not set (environment or .env)")

/** Lookup results do not depend on the model, so they are fetched once and shared by every pass. */
private class MemoizedLookup(private val delegate: BookMetadataLookup) : BookMetadataLookup {
    private val cache = ConcurrentHashMap<LookupQuery, LookupResult>()
    var warnings = 0
        private set

    override suspend fun invoke(query: LookupQuery): LookupResult {
        cache[query]?.let { return it }
        // A source that was briefly unavailable must not skew every pass: retry before the result is shared.
        var result = delegate(query)
        var attempt = 1
        while (result.warnings.isNotEmpty() && attempt < LOOKUP_ATTEMPTS) {
            delay((RETRY_DELAY_SECONDS * attempt).seconds)
            result = delegate(query)
            attempt++
        }
        warnings += result.warnings.size
        cache[query] = result
        return result
    }
}

/** Token counts of a pass, summed over its model calls. */
private class Usage {
    val calls = AtomicLong()
    val tokensIn = AtomicLong()
    val tokensOut = AtomicLong()

    fun add(usage: ModelUsage) {
        calls.incrementAndGet()
        tokensIn.addAndGet((usage.tokensIn ?: 0).toLong())
        tokensOut.addAndGet((usage.tokensOut ?: 0).toLong())
    }
}

@Serializable
private data class Price(val perMillionIn: Double, val perMillionOut: Double)

@Serializable
private data class ModelsListing(val data: List<ListedModel>)

@Serializable
private data class ListedModel(val id: String, val pricing: ListedPricing)

@Serializable
private data class ListedPricing(val prompt: String, val completion: String)

private suspend fun fetchPrices(client: HttpClient): Map<String, Price> = runCatching {
    val listing = evaluationJson.decodeFromString(ModelsListing.serializer(), client.get(OPENROUTER_MODELS_URL).bodyAsText())
    listing.data.associate { it.id to Price(it.pricing.prompt.toDouble() * 1e6, it.pricing.completion.toDouble() * 1e6) }
}.getOrElse { emptyMap() }

/** Checks that a proposed cover URL serves an image. Cached, because the same URL recurs across passes. */
private class CoverChecker(private val client: HttpClient) {
    private val cache = ConcurrentHashMap<String, Boolean>()

    suspend fun serves(url: String): Boolean = cache[url] ?: probe(url).also { cache[url] = it }

    private suspend fun probe(url: String): Boolean = runCatching {
        val response = client.head(url)
        response.status.value in 200..299 && response.headers[HttpHeaders.ContentType].orEmpty().startsWith("image/")
    }.getOrDefault(false)
}

@Serializable
data class ConfigReport(
    val name: String,
    val outcomes: List<EntryOutcome>,
    val calls: Long,
    val tokensIn: Long,
    val tokensOut: Long,
    val costUsd: Double?,
)

@Serializable
private data class ReportFile(val configs: List<ConfigReport>)

private suspend fun runConfig(
    name: String,
    entries: List<GoldenEntry>,
    lookup: BookMetadataLookup,
    filler: MissingFieldsFiller,
    covers: CoverChecker,
    usage: Usage,
    price: Price?,
): ConfigReport {
    println("\n== $name: ${entries.size} books")
    val gate = Semaphore(MODEL_CONCURRENCY)
    val outcomes = kotlinx.coroutines.coroutineScope {
        entries.mapIndexed { index, entry ->
            async { gate.withPermit { evaluate(index, entry, lookup, filler, covers) } }
        }.awaitAll()
    }
    val cost = price?.let { usage.tokensIn.get() * it.perMillionIn / 1e6 + usage.tokensOut.get() * it.perMillionOut / 1e6 }
    return ConfigReport(name, outcomes, usage.calls.get(), usage.tokensIn.get(), usage.tokensOut.get(), cost)
}

private suspend fun evaluate(
    index: Int,
    entry: GoldenEntry,
    lookup: BookMetadataLookup,
    filler: MissingFieldsFiller,
    covers: CoverChecker,
): EntryOutcome {
    val (response, elapsed) = measureTimedValue {
        proposeBookFix(book = entry.stored.toBookToFix(), lookup = lookup, fill = filler)
    }
    val base = EntryOutcome(index, entry.set, entry.scenario, entry.stored.title, response.kindName(), latencyMs = elapsed.inWholeMilliseconds)
    return when (response) {
        is BookFixResponse.Success -> {
            val fields = response.proposal.filled.entries.sortedBy { it.key.ordinal }.map { (field, provenance) ->
                val value = fieldValue(field, response.proposal.book)
                val verdict = if (field == MissingField.COVER) {
                    if (covers.serves(value)) Verdict.COVER_OK else Verdict.COVER_BROKEN
                } else {
                    judge(field, response.proposal.book, entry.truth)
                }
                FieldOutcome(field.name, provenance.origin.name, provenance.source, value, verdict)
            }
            base.copy(
                fields = fields,
                stillMissing = response.proposal.stillMissing.map { it.name },
                warnings = response.proposal.warnings,
            )
        }
        is BookFixResponse.NoProposal ->
            base.copy(reason = response.reason.name, stillMissing = response.stillMissing.map { it.name }, warnings = response.warnings)
        is BookFixResponse.ExternalFailure -> base.copy(message = "${response.failureType}: ${response.failureMessage.take(SNIPPET_LENGTH)}")
        is BookFixResponse.QuotaExceeded -> base.copy(message = "quota")
    }
}

// region Reporting

private fun pct(part: Int, whole: Int) = if (whole == 0) "-" else "%.0f%%".format(PERCENT * part / whole)

private fun printSummary(report: ConfigReport, entries: List<GoldenEntry>) {
    println("\n================ ${report.name} ================")
    val kinds = report.outcomes.groupingBy { it.kind }.eachCount()
    println("outcomes: $kinds")
    report.outcomes.filter { it.kind == "external-failure" }.mapNotNull { it.message }.distinct().take(3)
        .forEach { println("  failure sample: $it") }

    println("-- masked books (truth known)")
    val masked = report.outcomes.filter { it.set == "masked" }
    for (field in listOf("ISBN", "TITLE", "AUTHORS", "DESCRIPTION", "COVER")) {
        val asked = masked.count { outcome -> maskedFields(entries[outcome.index]).contains(field) }
        if (asked == 0) continue
        val got = masked.mapNotNull { outcome ->
            outcome.fields.firstOrNull { it.field == field }?.takeIf { maskedFields(entries[outcome.index]).contains(field) }
        }
        val correct = got.count { it.verdict == Verdict.CORRECT || it.verdict == Verdict.COVER_OK }
        val wrong = got.count { it.verdict == Verdict.DIFFERENT || it.verdict == Verdict.COVER_BROKEN }
        val unchecked = got.count { it.verdict == Verdict.UNCHECKED }
        val byLookup = got.count { it.origin == "LOOKUP" }
        println(
            "  %-12s asked %2d  filled %2d (%s)  correct %2d  wrong %2d  to-review %2d  [lookup %d, ai %d]".format(
                field, asked, got.size, pct(got.size, asked), correct, wrong, unchecked, byLookup, got.size - byLookup,
            ),
        )
    }

    println("-- real failures (no truth)")
    val real = report.outcomes.filter { it.set == "real" }
    val proposals = real.filter { it.kind == "proposal" }
    val fully = proposals.count { it.stillMissing.isEmpty() }
    println("  proposals ${proposals.size}/${real.size} (${pct(proposals.size, real.size)}), fully fixed $fully, partial ${proposals.size - fully}")
    println("  no proposal: ${real.filter { it.kind == "no-proposal" }.groupingBy { it.reason }.eachCount()}")
    val filled = proposals.flatMap { it.fields }
    println("  filled fields: ${filled.groupingBy { "${it.field}/${it.origin}" }.eachCount().toSortedMap()}")

    val latencies = report.outcomes.map { it.latencyMs }.sorted()
    val p95 = latencies.getOrNull(((latencies.size - 1) * SLOWEST_PERCENTILE).toInt())
    println("-- cost and speed: ${report.calls} model calls, ${report.tokensIn} tokens in, ${report.tokensOut} out, " +
        "cost ${report.costUsd?.let { "USD %.4f".format(it) } ?: "n/a"}, latency avg ${latencies.average().toLong()} ms, p95 $p95 ms")
}

private fun maskedFields(entry: GoldenEntry): Set<String> {
    val parts = entry.scenario.split('+').map { it.uppercase() }
    return parts.toSet()
}

/** Everything a person has to read to judge descriptions and AI-written values: nothing here can be graded by a program. */
private fun writeReview(outDir: File, report: ConfigReport) {
    val safe = report.name.replace(Regex("""[^A-Za-z0-9._-]"""), "_")
    val text = buildString {
        report.outcomes.forEach { outcome ->
            val reviewable = outcome.fields.filter { it.field == "DESCRIPTION" || it.origin == "AI" }
            if (reviewable.isEmpty()) return@forEach
            appendLine("#${outcome.index} [${outcome.set}/${outcome.scenario}] ${outcome.title}")
            reviewable.forEach { appendLine("   ${it.field} (${it.origin}${it.source?.let { s -> ", $s" }.orEmpty()}, ${it.verdict}): ${it.value.take(SNIPPET_LENGTH)}") }
        }
    }
    outDir.resolve("review-$safe.txt").writeText(text)
}

// endregion
