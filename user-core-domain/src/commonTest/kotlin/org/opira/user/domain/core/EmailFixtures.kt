package org.opira.user.domain.core

/** The email [text] holds, for a test that knows it is not blank. */
fun email(text: String): Email = requireNotNull(Email.of(text)) { "'$text' is not an email" }
