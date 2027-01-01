package org.opira.user.domain.core

import kotlin.jvm.JvmInline

/**
 * The email of a user, as Opira stores and compares it: in lower case, with no space around it, never blank. The same
 * address typed with other capitals is the same person, and the auth server keeps it in lower case too.
 *
 * Its form is not promised: [isValidEmail] checks it where someone types an address. A provider such as Google vouches for
 * addresses that this check refuses, `o'brien@example.com` for one.
 */
@JvmInline
value class Email private constructor(val value: String) {
    /** The address alone, as messages and logs show it. */
    override fun toString(): String = value

    companion object {
        /** The email this [text] holds, or `null` when it is blank. */
        fun of(text: String?): Email? = text?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }?.let(::Email)
    }
}
