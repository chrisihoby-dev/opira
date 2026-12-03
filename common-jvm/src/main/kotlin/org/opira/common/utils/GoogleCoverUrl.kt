package org.opira.common.utils

/**
 * Google Books serves cover thumbnails over http, with a page-curl effect (`&edge=curl`). The clients only load https
 * images (the web app's content policy is `img-src 'self' https: ...`), so every cover link taken from Google goes
 * through this: https, without the effect. Used by the scraper's Google source and by the book fixer's lookup.
 */
fun secureGoogleCoverUrl(url: String): String =
    url.trim().replaceFirst("http://", "https://").replace("&edge=curl", "")
