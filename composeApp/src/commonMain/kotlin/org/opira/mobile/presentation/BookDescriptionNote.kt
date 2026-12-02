package org.opira.mobile.presentation

import org.opira.book.domain.model.book.model.BookItem
import org.opira.book.domain.model.book.model.FieldOrigin
import org.opira.book.domain.model.book.model.MissingField

/** The words that label a synopsis written by a language model. The web app shows the same words. */
const val AI_DESCRIPTION_NOTE = "Summary written by AI, not verified"

/**
 * The note to show under the synopsis, or `null` when there is nothing to say: only a description that a model wrote,
 * and that is really shown, is labelled.
 */
fun BookItem.descriptionNote(): String? =
    AI_DESCRIPTION_NOTE.takeIf {
        provenance[MissingField.DESCRIPTION]?.origin == FieldOrigin.AI && !description.isNullOrBlank()
    }
