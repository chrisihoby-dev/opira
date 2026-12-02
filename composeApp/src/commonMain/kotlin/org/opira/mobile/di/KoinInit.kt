package org.opira.mobile.di

import org.koin.core.context.startKoin
import org.koin.dsl.KoinAppDeclaration
import org.koin.dsl.module
import org.opira.common.module.AppConfig


/**
 * Initializes Koin with the common appModule and binds the platform-specific
 * runtime [AppConfig] dynamically.
 */
fun initKoin(
    appConfig: AppConfig,
    appDeclaration: KoinAppDeclaration = {}
) {
    startKoin {
        appDeclaration()
        modules(
            appModule,
            module {
                single { appConfig }
            }
        )
    }
}

