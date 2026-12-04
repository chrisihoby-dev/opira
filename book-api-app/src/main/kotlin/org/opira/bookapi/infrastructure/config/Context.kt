package org.opira.bookapi.infrastructure.config

import io.ktor.server.application.Application
import io.ktor.server.plugins.di.dependencies
import io.ktor.server.plugins.di.resolve
import kotlinx.coroutines.launch
import org.opira.book.application.ports.inbound.book.BooksValidationStorageUseCase
import org.opira.bookapi.application.adapters.outbound.persistence.MongoCatalogSeedMarker
import org.opira.bookapi.infrastructure.seed.CatalogSeedBootstrapper
import org.opira.bookapi.infrastructure.seed.IsCatalogSeeded
import org.opira.bookapi.infrastructure.seed.MarkCatalogSeeded
import org.opira.common.infrastructure.observability.configureObservability
import org.opira.common.ktor.configureAuth
import org.opira.common.ktor.configureHTTPConf
import org.opira.common.utils.sha256Hex
import org.opira.user.application.ports.outbound.auth.SignupHandler
import org.opira.user.application.ports.outbound.auth.TokenRevocationChecker
import org.opira.user.application.ports.outbound.search.UserSearcher

fun Application.configureContext(
    signupHandler: SignupHandler? = null,
    userSearcher: UserSearcher? = null,
) {
    val config = AppConfig.load(environment.config)
    logCoverCopySources(config.coverCopySources)

    FirebaseInitializer.initialize(config.firebaseServiceAccountPath)

    configureObservability()
    configureHTTPConf()

    dependencies {
        infrastructureModule(config)
        userModule(signupHandler, userSearcher)
        bookModule(config)
    }

    launch {
        AdminUserBootstrapper.bootstrap(
            config = config.adminBootstrap,
            bootstrapAdminUseCase = dependencies.resolve()
        )
    }

    if (config.seedCatalogEnabled) {
        launch {
            val seedMarker = dependencies.resolve<MongoCatalogSeedMarker>()
            CatalogSeedBootstrapper.bootstrap(
                isSeeded = IsCatalogSeeded(seedMarker::isApplied),
                markSeeded = MarkCatalogSeeded(seedMarker::markApplied),
                saveBooks = dependencies.resolve<BooksValidationStorageUseCase>(QUALIFIER_VALIDATE_AND_SAVE_BOOK),
            )
        }
    }

    configureAuth(
        isTokenRevoked = { rawToken ->
            val tokenChecker = runCatching { dependencies.resolve<TokenRevocationChecker>() }.getOrNull()
            tokenChecker?.invoke(sha256Hex(rawToken)) == true
        }
    )
    configureFrameworks(config)
}

