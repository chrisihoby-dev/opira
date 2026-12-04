package org.opira.mobile.components.cards

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * The address the app reaches the stack's auth and storage at (`AppConfig.supabaseUrl`), which a stored cover's path
 * is loaded from (see `coverAddress`). `App` provides it once; it is empty elsewhere (previews), so a stored path
 * then shows the placeholder rather than a wrong address.
 */
val LocalStackUrl = staticCompositionLocalOf { "" }
