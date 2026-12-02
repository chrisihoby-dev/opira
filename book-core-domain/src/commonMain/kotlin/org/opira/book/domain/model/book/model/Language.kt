package org.opira.book.domain.model.book.model

private const val TWO_LETTER_CODE_LENGTH = 2
private const val ISO_639_2_CODE_LENGTH = 3

/**
 * Stored languages come as ISO 639-1 (`en`), ISO 639-2 (`eng`, `ger`, `fre`: Open Library's form), or an English
 * name (`English`), sometimes with a qualifier (`Dutch; Flemish`, `Greek, Modern (1453-)`,
 * `pt-BR`). Catalogs answer with 639-1. Comparing the first two letters would call `ger` and `de` different, so
 * every form is mapped to 639-1 first.
 */
private val LANGUAGE_ROWS: List<List<String>> =
    // Each row: ISO 639-1, then the 639-2 codes (bibliographic and terminologic) and the English name.
    listOf(
        listOf("en", "eng", "english"),
        listOf("fr", "fre", "fra", "french"),
        listOf("de", "ger", "deu", "german"),
        listOf("es", "spa", "spanish"),
        listOf("it", "ita", "italian"),
        listOf("pt", "por", "portuguese"),
        listOf("nl", "dut", "nld", "dutch"),
        listOf("ru", "rus", "russian"),
        listOf("ja", "jpn", "japanese"),
        listOf("zh", "chi", "zho", "chinese"),
        listOf("ko", "kor", "korean"),
        listOf("ar", "ara", "arabic"),
        listOf("he", "heb", "hebrew"),
        listOf("pl", "pol", "polish"),
        listOf("sv", "swe", "swedish"),
        listOf("da", "dan", "danish"),
        listOf("no", "nor", "norwegian"),
        listOf("fi", "fin", "finnish"),
        listOf("cs", "cze", "ces", "czech"),
        listOf("hu", "hun", "hungarian"),
        listOf("el", "gre", "ell", "greek"),
        listOf("tr", "tur", "turkish"),
        listOf("id", "ind", "indonesian"),
        listOf("hi", "hin", "hindi"),
        listOf("la", "lat", "latin"),
        listOf("uk", "ukr", "ukrainian"),
        listOf("ro", "rum", "ron", "romanian"),
        listOf("ca", "cat", "catalan"),
        listOf("fa", "per", "fas", "persian"),
        listOf("cy", "wel", "cym", "welsh"),
        listOf("vi", "vie", "vietnamese"),
        listOf("yi", "yid", "yiddish"),
        listOf("lt", "lit", "lithuanian"),
        listOf("af", "afr", "afrikaans"),
        listOf("bn", "ben", "bengali"),
        listOf("hr", "hrv", "croatian"),
        listOf("ms", "may", "msa", "malay"),
        listOf("mi", "mao", "mri", "maori"),
        listOf("ka", "geo", "kat", "georgian"),
        listOf("ga", "gle", "irish"),
        listOf("gd", "gla"),
        listOf("sk", "slo", "slk", "slovak"),
        listOf("sl", "slv", "slovenian"),
        listOf("mr", "mar", "marathi"),
        listOf("gu", "guj", "gujarati"),
        listOf("eo", "epo", "esperanto"),
        listOf("tl", "tgl", "tagalog"),
        listOf("sr", "srp", "serbian"),
        listOf("bg", "bul", "bulgarian"),
        listOf("th", "tha", "thai"),
        listOf("is", "ice", "isl", "icelandic"),
        listOf("ur", "urd", "urdu"),
        listOf("ta", "tam", "tamil"),
        listOf("ml", "mal", "malayalam"),
    )

private val LANGUAGE_CODES: Map<String, String> = buildMap {
    LANGUAGE_ROWS.forEach { names -> names.forEach { put(it, names.first()) } }
}

/** The English name of each language that has one in its row: the last entry, longer than a three-letter code. */
private val LANGUAGE_NAMES: Map<String, String> = LANGUAGE_ROWS.mapNotNull { row ->
    row.last().takeIf { it.length > ISO_639_2_CODE_LENGTH }?.let { name -> row.first() to name.replaceFirstChar(Char::uppercase) }
}.toMap()

/**
 * The ISO 639-1 code for a stored or catalog language value, or `null` when it cannot be told: missing, undetermined
 * (`und`, `mul`), or a language this table does not know. A `null` never counts as a mismatch.
 */
fun String?.toLanguageCodeOrNull(): String? = this
    ?.lowercase()
    ?.substringBefore(';')?.substringBefore(',')?.substringBefore('(')?.substringBefore('-')?.substringBefore('_')
    ?.trim()
    ?.takeIf { it.isNotEmpty() }
    ?.let { LANGUAGE_CODES[it] ?: it.takeIf { code -> code.length == TWO_LETTER_CODE_LENGTH && code != "un" } }

/** False only when both languages are known and differ. */
fun languagesCompatible(own: String?, other: String?): Boolean {
    val a = own.toLanguageCodeOrNull()
    val b = other.toLanguageCodeOrNull()
    return a == null || b == null || a == b
}

/**
 * The English name of an ISO 639-1 code for a reader (`en` is `English`), or `null` when the table has no name for it.
 * A code is looked up as typed, in any case; a stored spelling (`eng`, `English`) is read with [toLanguageCodeOrNull] first.
 */
fun languageNameOf(code: String): String? = LANGUAGE_NAMES[code.trim().lowercase()]
