package org.opira.book.domain.model.book.model

/**
 * Why a description written by a language model was refused. One answer can break several rules at once; the bulk job
 * counts each, so the report says which rule removes how many answers.
 */
enum class AiDescriptionRejection {
    /** Shorter than a sentence or two: not a description. */
    TOO_SHORT,

    /** Longer than a description should be. */
    TOO_LONG,

    /** Markup, a markdown form, a link or an email address. A description is plain text. */
    MARKUP_OR_URL,

    /** Hedging ("likely", "probably", "appears to"): the model is guessing. */
    HEDGED,

    /** First person or "as an AI": the model is talking to us, not describing the book. */
    FIRST_PERSON,

    /** Little more than the title said again. */
    REPEATS_TITLE,

    /** A number (a year, a page count) that is not in the title or the authors: invented specifics look like this. */
    UNEXPLAINED_NUMBER,

    /** English text for a book recorded in another language. */
    WRONG_LANGUAGE,
}

/** The verdict of the rules on one answer. [Accepted] carries the trimmed text. */
sealed interface AiDescriptionVerdict {
    data class Accepted(val text: String) : AiDescriptionVerdict

    data class Rejected(val reasons: Set<AiDescriptionRejection>) : AiDescriptionVerdict
}
