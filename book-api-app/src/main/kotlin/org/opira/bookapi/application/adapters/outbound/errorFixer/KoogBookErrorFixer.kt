package org.opira.bookapi.application.adapters.outbound.errorFixer

import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openrouter.OpenRouterClientSettings
import ai.koog.prompt.executor.clients.openrouter.OpenRouterLLMClient
import ai.koog.prompt.executor.clients.openrouter.OpenRouterModels
import ai.koog.prompt.executor.llms.MultiLLMPromptExecutor
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.executor.model.executeStructured
import ai.koog.prompt.llm.LLModel
import kotlin.time.Duration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import org.opira.book.application.ports.outbound.errorFixer.FillerResponse
import org.opira.book.application.ports.outbound.errorFixer.MissingFieldsFiller
import org.opira.book.domain.model.book.model.BookToFix
import org.opira.book.domain.model.book.model.MissingField
import org.slf4j.LoggerFactory

private const val BOOK_ERROR_FIXER = "book-error-fixer"
private val logger = LoggerFactory.getLogger(KoogBookErrorFixer::class.java)

/**
 * Connection settings of the book fixer's language model.
 *
 * @property model OpenRouter model id, for example `deepseek/deepseek-chat-v3-0324`.
 * @property timeout Hard limit for one model call; the call is cancelled when it elapses.
 * @property baseUrl Overrides the OpenRouter host (tests point it at a fake server); `null` means the real one.
 */
data class AiFixerSettings(
    val apiKey: String,
    val model: String,
    val timeout: Duration,
    val baseUrl: String? = null,
)

/** Token counts of one model call, as the provider reported them. */
data class ModelUsage(val model: String, val tokensIn: Int?, val tokensOut: Int?, val tokensTotal: Int?)

/** Default listener: one log line with counts only, because the prompt and the answer hold book text. */
private fun logUsage(usage: ModelUsage) = logger.info(
    "book-fix model call model={} tokensIn={} tokensOut={} tokensTotal={}",
    usage.model, usage.tokensIn, usage.tokensOut, usage.tokensTotal,
)

/**
 * [MissingFieldsFiller] that asks one OpenRouter model for the missing fields of a book.
 *
 * It owns a single executor (one HTTP client with its connection pool) for the whole application, so it must be
 * [close]d on shutdown. Everything Koog-specific stays in this adapter package (this class, and the failure mapping
 * in `BookFixerSupport.kt`). Its answer is unverified: the domain checks every value.
 */
class KoogBookErrorFixer internal constructor(
    private val executor: PromptExecutor,
    private val model: LLModel,
    private val timeout: Duration,
    private val onUsage: (ModelUsage) -> Unit = ::logUsage,
    private val buildPrompt: (BookToFix, Set<MissingField>) -> String = ::buildFixerPrompt,
) : MissingFieldsFiller, AutoCloseable {

    override suspend fun invoke(book: BookToFix, missing: Set<MissingField>): FillerResponse =
        fillWith(book, missing) { target, fields -> askModel(target, fields) }

    /** Returns the model's proposal, or `null` when the call exceeded [timeout]. */
    private suspend fun askModel(book: BookToFix, missing: Set<MissingField>): BookFixProposal? =
        withTimeoutOrNull(timeout) {
            val answer = executor.executeStructured<BookFixProposal>(
                prompt = prompt(BOOK_ERROR_FIXER) { user(buildPrompt(book, missing)) },
                model = model,
            ).getOrElse { failure ->
                // A cancelled call can surface as a failed Result: never report it as a model error.
                currentCoroutineContext().ensureActive()
                throw failure
            }
            val usage = answer.message.metaInfo
            onUsage(ModelUsage(model.id, usage.inputTokensCount, usage.outputTokensCount, usage.totalTokensCount))
            answer.data
        }

    override fun close() = executor.close()
}

/**
 * Builds the application-wide fixer: one OpenRouter client, one model, one timeout. [onUsage] receives the token
 * counts of every call (the default logs them); the evaluation harness uses it to price a run.
 */
fun buildKoogBookErrorFixer(settings: AiFixerSettings, onUsage: (ModelUsage) -> Unit = ::logUsage): KoogBookErrorFixer =
    buildKoog(settings, onUsage, ::buildFixerPrompt)

/**
 * The application-wide filler: the language model when [AiFixerSettings.apiKey] is set, otherwise one that proposes
 * nothing. Without a key the catalog lookups (Open Library, Google Books) still make their proposals, and no request
 * is sent to OpenRouter with a blank key: a visitor who has none gets a working app and one clear log line.
 */
fun buildBookFiller(settings: AiFixerSettings): MissingFieldsFiller =
    if (settings.apiKey.isBlank()) {
        logger.warn(
            "OPENROUTER_API_KEY is not set: the AI step of the book fixer is off. " +
                "Catalog lookups (Open Library, Google Books) still propose fixes.",
        )
        MissingFieldsFiller { _, _ -> FillerResponse.Suggestion() }
    } else {
        buildKoogBookErrorFixer(settings)
    }

/**
 * Builds the writer of the bulk AI description stage: the same client, model and timeout as the fixer, with the
 * grounded prompt that answers `null` unless the model knows the specific work. The caller must close it.
 */
fun buildKoogDescriptionWriter(settings: AiFixerSettings, onUsage: (ModelUsage) -> Unit = ::logUsage): KoogBookErrorFixer =
    buildKoog(settings, onUsage, ::buildGroundedDescriptionPrompt)

private fun buildKoog(
    settings: AiFixerSettings,
    onUsage: (ModelUsage) -> Unit,
    buildPrompt: (BookToFix, Set<MissingField>) -> String,
): KoogBookErrorFixer {
    val clientSettings = settings.baseUrl?.let { OpenRouterClientSettings(baseUrl = it) } ?: OpenRouterClientSettings()
    return KoogBookErrorFixer(
        executor = MultiLLMPromptExecutor(OpenRouterLLMClient(settings.apiKey, clientSettings)),
        // Reuses the capabilities of the model this was built for; a model without structured output fails loudly.
        model = OpenRouterModels.DeepSeekV30324.copy(id = settings.model),
        timeout = settings.timeout,
        onUsage = onUsage,
        buildPrompt = buildPrompt,
    )
}

/**
 * Runs one attempt through [askModel]: skips the call when nothing is asked, rethrows cancellation,
 * and turns a timeout or any other failure into a [FillerResponse.Failure] instead of letting it escape the adapter.
 */
internal suspend fun fillWith(
    book: BookToFix,
    missing: Set<MissingField>,
    askModel: suspend (BookToFix, Set<MissingField>) -> BookFixProposal?,
): FillerResponse {
    if (missing.isEmpty()) return FillerResponse.Suggestion()
    return try {
        askModel(book, missing)?.toSuggestion()
            ?: FillerResponse.Failure(failureCode = HTTP_GATEWAY_TIMEOUT, error = "AI call timed out")
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        e.toFillerFailure()
    }
}

/**
 * What the model may return. Every property is optional (`null` = "I do not know") and typed, so the response
 * schema sent to the model matches what the domain accepts. There is no cover: a cover never comes from the model.
 */
@Serializable
@LLMDescription("Book metadata. Use null for anything you cannot state with confidence.")
internal data class BookFixProposal(
    @property:LLMDescription("The book's title.")
    val title: String? = null,
    @property:LLMDescription("A short factual description of the book.")
    val description: String? = null,
    @property:LLMDescription("ISBN-10 or ISBN-13 of the book. Only an ISBN you are certain of.")
    val isbn: String? = null,
    @property:LLMDescription("Author names, one per list item.")
    val authors: List<String>? = null,
)
