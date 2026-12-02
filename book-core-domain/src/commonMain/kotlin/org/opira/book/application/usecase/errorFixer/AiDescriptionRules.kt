package org.opira.book.application.usecase.errorFixer

import org.opira.book.domain.model.book.model.AiDescriptionRejection
import org.opira.book.domain.model.book.model.AiDescriptionVerdict
import org.opira.book.domain.model.book.model.BookToFix
import org.opira.book.domain.model.book.model.toLanguageCodeOrNull

private const val MIN_LENGTH = 60
private const val MAX_LENGTH = 1000
private const val TITLE_SHARE_LIMIT = 0.5
private const val ENGLISH_SHARE_LIMIT = 0.2
private const val ENGLISH = "en"
private const val MARKDOWN_BOLD = "**"
private const val MARKDOWN_LINK = "]("

private val HTML_OR_HEADING = listOf(
    Regex("""<[A-Za-z/!][^>]*>"""),
    Regex("""^#{1,6}\s""", RegexOption.MULTILINE),
)
private val URL_OR_EMAIL = Regex("""https?://|www\.|\S+@\S+\.\S+""", RegexOption.IGNORE_CASE)
private val HEDGING = Regex(
    """\b(likely|probably|possibly|perhaps|presumably|apparently|appears? to|seems?|may be|might be|could be)\b""",
    RegexOption.IGNORE_CASE,
)
private val FIRST_PERSON = Regex(
    """\b(i'm|i am|i don't|i do not|i cannot|i can't|as an ai|language model)\b""",
    RegexOption.IGNORE_CASE,
)
private val FIRST_PERSON_VERB = Regex("""\bI (think|believe|know|have)\b""")
private val NUMBER = Regex("""\d{2,}""")
private val ENGLISH_WORDS = setOf(
    "the", "of", "and", "to", "in", "a", "is", "that", "it", "for", "as", "with", "was", "on", "are", "by", "this",
    "be", "from", "or", "an", "at", "which", "his", "her", "their", "has", "have", "not", "but", "they", "were",
)

/**
 * Checks an answer a language model gave for the description of this book. The rules are cheap and pure: they cannot
 * tell whether the text is *true*, only remove the shapes that false or useless answers usually take. A person reads
 * what passes (the pilot of the stage).
 */
fun BookToFix.checkAiDescription(answer: String): AiDescriptionVerdict {
    val text = answer.trim()
    val reasons = AiDescriptionRejection.entries.filter { it.isBrokenBy(this, text) }.toSet()
    return if (reasons.isEmpty()) AiDescriptionVerdict.Accepted(text) else AiDescriptionVerdict.Rejected(reasons)
}

private fun AiDescriptionRejection.isBrokenBy(book: BookToFix, text: String): Boolean = when (this) {
    AiDescriptionRejection.TOO_SHORT -> text.length < MIN_LENGTH
    AiDescriptionRejection.TOO_LONG -> text.length > MAX_LENGTH
    AiDescriptionRejection.MARKUP_OR_URL -> hasMarkup(text) || URL_OR_EMAIL.containsMatchIn(text)
    AiDescriptionRejection.HEDGED -> HEDGING.containsMatchIn(text)
    AiDescriptionRejection.FIRST_PERSON -> FIRST_PERSON.containsMatchIn(text) || FIRST_PERSON_VERB.containsMatchIn(text)
    AiDescriptionRejection.REPEATS_TITLE -> book.isMostlyTheTitle(text)
    AiDescriptionRejection.UNEXPLAINED_NUMBER -> book.hasNumberOutsideTitleAndAuthors(text)
    AiDescriptionRejection.WRONG_LANGUAGE -> book.isEnglishForAnotherLanguage(text)
}

private fun hasMarkup(text: String): Boolean =
    MARKDOWN_BOLD in text || MARKDOWN_LINK in text || HTML_OR_HEADING.any { it.containsMatchIn(text) }

private fun BookToFix.isMostlyTheTitle(text: String): Boolean {
    val own = title?.normalizedTitle().orEmpty()
    val said = text.normalizedTitle()
    if (own.isEmpty() || said.isEmpty()) return false
    return said == own || (said.contains(own) && own.length.toDouble() / said.length > TITLE_SHARE_LIMIT)
}

private fun BookToFix.hasNumberOutsideTitleAndAuthors(text: String): Boolean {
    val known = (title.orEmpty() + " " + authors.joinToString(" ")).normalizedTitle()
    return NUMBER.findAll(text).any { !known.contains(it.value) }
}

private fun BookToFix.isEnglishForAnotherLanguage(text: String): Boolean {
    val code = language.toLanguageCodeOrNull() ?: return false
    return code != ENGLISH && englishShare(text) > ENGLISH_SHARE_LIMIT
}

/** The share of the words that are very common English words. A crude test, enough to catch an English answer for a French book. */
private fun englishShare(text: String): Double {
    val words = text.lowercase().map { if (it.isLetter()) it else ' ' }.joinToString("").split(' ').filter { it.isNotEmpty() }
    return if (words.isEmpty()) 0.0 else words.count { it in ENGLISH_WORDS }.toDouble() / words.size
}
