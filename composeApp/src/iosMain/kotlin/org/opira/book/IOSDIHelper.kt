package org.opira.book

import org.opira.common.module.AppConfig
import org.opira.mobile.di.initKoin

/**
 * Clean initialization hook for the iOS target to initialize Koin from Swift
 * with dynamically supplied configuration parameters.
 */
@Suppress("unused")
fun initKoinIos(
    url: String,
    key: String,
    apiHost: String = "localhost",
    apiPort: Int = 8083
) {
    initKoin(
        appConfig = AppConfig(
            supabaseUrl = url,
            supabaseKey = key,
            apiHost = apiHost,
            apiPort = apiPort
        )
    )
}
