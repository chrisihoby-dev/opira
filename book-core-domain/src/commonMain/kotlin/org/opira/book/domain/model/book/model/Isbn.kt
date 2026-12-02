package org.opira.book.domain.model.book.model

private const val ISBN_10_LENGTH = 10
private const val ISBN_13_LENGTH = 13
private const val ISBN_10_MODULUS = 11
private const val ISBN_13_MODULUS = 10
private const val ISBN_13_ODD_WEIGHT = 1
private const val ISBN_13_EVEN_WEIGHT = 3
private const val ISBN_10_CHECK_VALUE_X = 10
private val ISBN_13_PREFIXES = listOf("978", "979")
private val ISBN_LABEL = Regex("""^isbn(-1[03])?:?""", RegexOption.IGNORE_CASE)

/**
 * Returns the canonical form of this ISBN (no hyphens or spaces, an upper-case `X` check digit),
 * or `null` when it is not a checksum-valid ISBN-10 or ISBN-13.
 *
 * Presence checks elsewhere accept any text as an ISBN: Project Gutenberg records, for example, store
 * their ebook number (1 to 5 digits) in the ISBN field. This function is the strict test, and it rejects those.
 */
fun String.toValidIsbnOrNull(): String? {
    val compact = trim().replace(ISBN_LABEL, "").filterNot { it == '-' || it.isWhitespace() }.uppercase()
    val valid = when (compact.length) {
        ISBN_10_LENGTH -> compact.hasValidIsbn10Checksum()
        ISBN_13_LENGTH -> ISBN_13_PREFIXES.any(compact::startsWith) && compact.hasValidIsbn13Checksum()
        else -> false
    }
    return compact.takeIf { valid }
}

/**
 * The ISBN-13 form of this ISBN (an ISBN-10 gets the `978` prefix and a recomputed check digit), or `null` when it is
 * not a valid ISBN. Two ISBNs name the same edition when their ISBN-13 forms are equal.
 */
fun String.toIsbn13OrNull(): String? {
    val canonical = toValidIsbnOrNull() ?: return null
    if (canonical.length == ISBN_13_LENGTH) return canonical
    val body = "978" + canonical.take(ISBN_10_LENGTH - 1)
    val sum = body.withIndex().sumOf { (index, char) ->
        char.digitToInt() * if (index % 2 == 0) ISBN_13_ODD_WEIGHT else ISBN_13_EVEN_WEIGHT
    }
    return body + (ISBN_13_MODULUS - sum % ISBN_13_MODULUS) % ISBN_13_MODULUS
}

/**
 * The ISBN-10 form of this ISBN (an ISBN-13 starting with `978` loses its prefix and gets a recomputed check digit),
 * or `null` when it is not a valid ISBN or has no ISBN-10 (an ISBN-13 starting with `979`).
 */
fun String.toIsbn10OrNull(): String? {
    val canonical = toValidIsbnOrNull() ?: return null
    return when {
        canonical.length == ISBN_10_LENGTH -> canonical
        canonical.startsWith(ISBN_13_PREFIXES.first()) -> {
            val body = canonical.substring(ISBN_13_PREFIXES.first().length).take(ISBN_10_LENGTH - 1)
            val sum = body.withIndex().sumOf { (index, char) -> (ISBN_10_LENGTH - index) * char.digitToInt() }
            val check = (ISBN_10_MODULUS - sum % ISBN_10_MODULUS) % ISBN_10_MODULUS
            body + if (check == ISBN_10_CHECK_VALUE_X) "X" else check.toString()
        }
        else -> null
    }
}

/**
 * Every spelling under which this ISBN may be stored: the text as given (trimmed), its canonical form, and its
 * ISBN-13 and ISBN-10 forms, so an edition matches whichever of the two forms a record or a book uses. The text as
 * given matters because presence checks accept any text as an ISBN (Gutenberg stores its ebook number). A blank or
 * missing ISBN has no spelling.
 */
fun String?.isbnSpellings(): Set<String> {
    val text = this?.trim().orEmpty()
    return if (text.isEmpty()) {
        emptySet()
    } else {
        setOfNotNull(text, text.toValidIsbnOrNull(), text.toIsbn13OrNull(), text.toIsbn10OrNull())
    }
}

private fun String.hasValidIsbn10Checksum(): Boolean {
    val values = mapIndexed { index, char ->
        when {
            char.isDigit() -> char.digitToInt()
            char == 'X' && index == ISBN_10_LENGTH - 1 -> ISBN_10_CHECK_VALUE_X
            else -> return false
        }
    }
    return values.withIndex().sumOf { (index, value) -> (ISBN_10_LENGTH - index) * value } % ISBN_10_MODULUS == 0
}

private fun String.hasValidIsbn13Checksum(): Boolean {
    if (!all(Char::isDigit)) return false
    val sum = withIndex().sumOf { (index, char) ->
        char.digitToInt() * if (index % 2 == 0) ISBN_13_ODD_WEIGHT else ISBN_13_EVEN_WEIGHT
    }
    return sum % ISBN_13_MODULUS == 0
}
