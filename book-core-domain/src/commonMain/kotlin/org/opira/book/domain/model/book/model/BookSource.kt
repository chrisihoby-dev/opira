package org.opira.book.domain.model.book.model

sealed interface BookSource {
    data object Scrap : BookSource
    data object Api : BookSource
}
