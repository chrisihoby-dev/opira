package org.opira.book.domain.model.book.model

/**
 * The texts of the presence checks of the validation. They are stored with the failures, and the erroneous list
 * filters by them, so each one is written here once: the validation and the filter cannot drift apart.
 */
object ValidationMessages {
    const val ISBN_MISSING = "Isbn should be provided"
    const val TITLE_MISSING = "Title should be provided"
    const val COVER_MISSING = "Cover Image should be provided"
    const val DESCRIPTION_MISSING = "Description should be provided"
    const val AUTHORS_MISSING = "Authors should be provided and not empty"
}

/** The message the validation stores when this field is missing. */
val MissingField.validationMessage: String
    get() = when (this) {
        MissingField.TITLE -> ValidationMessages.TITLE_MISSING
        MissingField.COVER -> ValidationMessages.COVER_MISSING
        MissingField.DESCRIPTION -> ValidationMessages.DESCRIPTION_MISSING
        MissingField.ISBN -> ValidationMessages.ISBN_MISSING
        MissingField.AUTHORS -> ValidationMessages.AUTHORS_MISSING
    }

/** The fields that these stored messages report as missing. Other messages (an invalid link, a price) report none. */
fun missingFieldsOf(messages: Collection<String>): Set<MissingField> =
    MissingField.entries.filter { it.validationMessage in messages }.toSet()
