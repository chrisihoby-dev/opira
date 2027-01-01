package org.opira.mobile

import org.opira.user.domain.core.Email

/** The email [text] holds, for a test that knows it is not blank. */
internal fun email(text: String): Email = requireNotNull(Email.of(text)) { "'$text' is not an email" }
