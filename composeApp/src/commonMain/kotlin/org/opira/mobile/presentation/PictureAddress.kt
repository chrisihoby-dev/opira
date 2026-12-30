package org.opira.mobile.presentation

import org.opira.book.domain.model.book.entity.isValidHttpUrl

/**
 * A profile picture uploaded by one of the two apps. Each app saves the whole address it reaches the storage at, and
 * that address only works from there: `127.0.0.1` in a browser, `10.0.2.2` in the Android emulator.
 */
private val storedPicture = Regex(
    "https?://[^/?#]+(/storage/v1/object/public/images/profiles/[A-Za-z0-9_-]+\\.(?:jpg|png|webp|gif)(?:\\?[tv]=[0-9]+)?)",
)

/**
 * Where to load a user's picture from, or `null` when there is nothing safe to load.
 *
 * - A picture uploaded to the stack's storage is loaded from [stackUrl], the address this app reaches it at, whichever
 *   app uploaded it.
 * - Any other http(s) link (Google's, for example) is loaded as it is.
 */
fun pictureAddress(picture: String?, stackUrl: String): String? {
    val link = picture?.trim()?.takeIf { it.isValidHttpUrl() } ?: return null
    val base = stackUrl.trim().trimEnd('/').takeIf { it.isValidHttpUrl() }
    val storedPath = storedPicture.matchEntire(link)?.groupValues?.last()
    return if (base != null && storedPath != null) base + storedPath else link
}
