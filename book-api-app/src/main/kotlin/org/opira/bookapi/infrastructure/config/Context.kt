package org.opira.bookapi.infrastructure.config

import io.ktor.server.application.Application
import io.ktor.server.plugins.di.dependencies
import kotlinx.coroutines.launch
import org.opira.book.application.ports.inbound.book.BooksValidationStorageUseCase
import org.opira.bookapi.application.adapters.inbound.auth.router.configureAccountRequestLimit
import org.opira.bookapi.application.adapters.outbound.persistence.MongoCatalogSeedMarker
import org.opira.bookapi.infrastructure.seed.CatalogSeedBootstrapper
import org.opira.bookapi.infrastructure.seed.IsCatalogSeeded
import org.opira.bookapi.infrastructure.seed.MarkCatalogSeeded
import org.opira.common.infrastructure.observability.configureObservability
import org.opira.common.ktor.closeWhenStopped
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
    configureAccountRequestLimit(config.accountRateLimitPerMinute, config.trustedProxy)

    dependencies {
        infrastructureModule(config, this@configureContext::closeWhenStopped)
        userModule(config.autoConfirmEmail, signupHandler, userSearcher)
        bookModule(config, this@configureContext::closeWhenStopped)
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
        isTokenRevoked = { rawToken -> dependencies.resolve<TokenRevocationChecker>().refuses(rawToken) }
    )
    configureFrameworks(config)
}

/**
 * Whether [rawToken] must be refused as revoked. Only a definite "not revoked" lets it through: when the check cannot
 * tell, the token is refused, so an unreachable store never re-opens a logged-out session.
 */
internal suspend fun TokenRevocationChecker.refuses(rawToken: String): Boolean = this(sha256Hex(rawToken)) != false
