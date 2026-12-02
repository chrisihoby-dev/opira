package org.opira.mobile.presentation

/** How a downloaded book is saved and opened: the MIME type Android opens it with, and the file extension. */
data class DownloadFileType(val mimeType: String, val extension: String)

private val EPUB = DownloadFileType("application/epub+zip", "epub")
private val KINDLE = DownloadFileType("application/x-mobipocket-ebook", "mobi")
private val PDF = DownloadFileType("application/pdf", "pdf")
private val HTML = DownloadFileType("text/html", "html")
private val PLAIN_TEXT = DownloadFileType("text/plain", "txt")
private val UNKNOWN = DownloadFileType("application/octet-stream", "book")

/** The order download formats are offered in: e-books first, then documents, then plain text; unknown ones last. */
private val DISPLAY_ORDER = listOf(EPUB, KINDLE, PDF, HTML, PLAIN_TEXT, UNKNOWN)

/**
 * The file type of a download format as the book API names it ("EPUB", "Kindle", "HTML", "Plain text", "PDF"...), in
 * any letter case. A format this app does not know is saved as a generic `.book` file.
 */
fun downloadFileTypeOf(formatName: String): DownloadFileType = when {
    formatName.contains("epub", ignoreCase = true) -> EPUB
    formatName.contains("mobi", ignoreCase = true) || formatName.contains("kindle", ignoreCase = true) -> KINDLE
    formatName.contains("pdf", ignoreCase = true) -> PDF
    formatName.contains("html", ignoreCase = true) -> HTML
    formatName.contains("text", ignoreCase = true) || formatName.contains("txt", ignoreCase = true) -> PLAIN_TEXT
    else -> UNKNOWN
}

/**
 * [this] (format name to address) in the order users expect (EPUB, Kindle, PDF, HTML, Plain text, then the others in
 * the order given). The book API does not keep the order its formats were stored in.
 */
fun Map<String, String>.inDisplayOrder(): Map<String, String> =
    entries.sortedBy { (formatName, _) -> DISPLAY_ORDER.indexOf(downloadFileTypeOf(formatName)) }
        .associate { (formatName, url) -> formatName to url }
