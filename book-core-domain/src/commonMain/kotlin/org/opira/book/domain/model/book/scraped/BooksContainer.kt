package org.opira.book.domain.model.book.scraped


sealed interface CollectedBookInfos {
    data class CollectedBook(val bookInfo: BookInfo) : CollectedBookInfos

    data class BookPageError(val error: String, val pageUrl: String) : CollectedBookInfos
    data class CollectionProcessError(val error: String) : CollectedBookInfos
    data class AccessRefusedError(val error: String, val pageUrl: String? = null) : CollectedBookInfos
}

