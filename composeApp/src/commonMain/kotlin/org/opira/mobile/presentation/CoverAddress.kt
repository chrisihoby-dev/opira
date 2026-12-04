package org.opira.mobile.presentation

import org.opira.book.domain.model.book.entity.isValidHttpUrl
import org.opira.book.domain.model.book.model.isStoredCoverPath

/**
 * Where to load a book's cover from, or `null` when there is nothing safe to load.
 *
 * - An http(s) link is loaded as it is.
 * - The path of a cover stored on the stack's own storage (`/storage/v1/object/public/...`, exactly the shape the
 *   domain accepts on save) is loaded from [stackUrl], the address the app reaches the stack's auth and storage at.
 * - Anything else (a `data:` URL, another scheme or path, a blank text) is not loaded, and neither is a stored path
 *   when [stackUrl] is not an http(s) address: the cover then shows its placeholder.
 */
fun coverAddress(cover: String?, stackUrl: String): String? {
    val text = cover?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val base = stackUrl.trim().trimEnd('/')
    return when {
        text.isValidHttpUrl() -> text
        text.isStoredCoverPath() && base.isValidHttpUrl() -> base + text
        else -> null
    }
}

/**
 * Where to load a book's cover from, in order: [cover] as [coverAddress] gives it, then [originalCover] (the source's
 * own link, kept when [cover] is a copy on the stack's storage), tried when the first cannot be loaded. The original is
 * used only when it is an http(s) link, and never twice. Empty when there is nothing safe to load.
 */
fun coverAddresses(cover: String?, originalCover: String?, stackUrl: String): List<String> {
    val original = originalCover?.trim()?.takeIf { it.isValidHttpUrl() }
    return listOfNotNull(coverAddress(cover, stackUrl), original).distinct()
}
