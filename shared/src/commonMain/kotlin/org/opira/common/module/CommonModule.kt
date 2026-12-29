package org.opira.common.module

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.storage.Storage
import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.defaultRequest
import io.ktor.http.URLProtocol
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.Json
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.polymorphic
import kotlinx.serialization.modules.subclass
import org.koin.core.module.dsl.onClose
import org.koin.core.module.dsl.singleOf
import org.koin.core.module.dsl.withOptions
import org.koin.core.qualifier.named
import org.koin.dsl.module
import org.opira.common.adapters.outbound.book.BookSearchRepository
import org.opira.common.adapters.outbound.book.dtos.BookSearchErrorDto
import org.opira.common.adapters.outbound.book.dtos.BookSearchResponse
import org.opira.common.adapters.outbound.book.dtos.SearchResponse
import org.opira.common.adapters.outbound.user.AuthenticationRepository
import org.opira.common.adapters.outbound.user.StackSettingsRepository
import org.opira.common.adapters.outbound.user.UserRepository
import org.opira.common.adapters.outbound.user.createSignupHandler
import org.opira.common.extensions.getCurrentBearerToken
import org.opira.common.services.SessionManager
import org.opira.common.services.signInThroughAppLink
import org.opira.common.types.BearerTokenBuilder
import org.opira.common.types.MailCatcherFinder
import org.opira.common.notifier.GlobalNotifier
import org.opira.common.notifications.NotificationClient
import org.opira.common.notifications.NotificationRepository
import org.opira.common.notifications.PushTokenManager
import org.opira.user.application.ports.outbound.auth.LoginHandler
import org.opira.user.application.ports.outbound.auth.SignupHandler
import org.opira.user.application.ports.outbound.auth.SsoHandler
import org.opira.user.application.ports.inbound.auth.UserLoginUseCase
import org.opira.user.domain.core.StandardLoginCommand
import org.opira.user.domain.core.SsoLoginCommand
import org.opira.user.application.usecase.auth.standardLogin
import org.opira.user.application.usecase.auth.ssoLogin

/**
 * Shared JSON configuration for client-side serialization that complements server `apiJsonConfig`.
 *
 * Registers polymorphic subclasses for the sealed transport interface used by book search APIs.
 */
val searchApiJsonConfig = Json {
    ignoreUnknownKeys = true
    prettyPrint = true
    isLenient = true
    serializersModule = SerializersModule {
        polymorphic(SearchResponse::class) {
            subclass(BookSearchResponse::class)
            subclass(BookSearchErrorDto::class)
        }
    }
    classDiscriminator = "type"
}

/**
 * Expect declaration that must provide a platform-specific [HttpClient].
 *
 * @param needAuth when true, the client should be configured to include bearer tokens
 * @param bearerTokenBuilder suspending provider for [org.opira.common.types.BearerTokenBuilder]
 */
expect fun provideHttpClient(
    needAuth: Boolean,
    apiHost: String,
    apiPort: Int,
    apiHttps: Boolean,
    bearerTokenBuilder: BearerTokenBuilder,
): HttpClient

/** Sends every request that names no host of its own to the book API. */
internal fun HttpClientConfig<*>.sendToApi(apiHost: String, apiPort: Int, apiHttps: Boolean) = defaultRequest {
    host = apiHost
    port = apiPort
    url { protocol = if (apiHttps) URLProtocol.HTTPS else URLProtocol.HTTP }
}

/**
 * Expect declaration that provides a platform-specific [HttpClientEngine].
 */
expect fun provideHttpEngine(): HttpClientEngine

/**
 * Koin module exposing authentication-related dependencies:
 * - Supabase client with `Auth` installed
 * - Two HTTP clients: a standard one and an auth-enabled one (named qualifiers)
 * - Repositories for authentication and registration
 * - Book search repository using the standard HTTP client
 */

data class AppConfig(
    val supabaseUrl: String,
    val supabaseKey: String,
    val apiHost: String,
    val apiPort: Int,
    /** Whether the book API is reached over HTTPS and WSS. The local stack is plain HTTP; an Android release build refuses it. */
    val apiHttps: Boolean = false,
    /** Whether login and sign-up offer Google: off when the auth server has no Google provider (the button would fail). */
    val googleSignInEnabled: Boolean = true,
    /** Opira's version as the app was built with it (the Android app passes its `versionName`); blank when unknown. */
    val appVersion: String = "",
)

val authModule = module {
    single {
        val config = get<AppConfig>()
        createSupabaseClient(
            supabaseUrl = config.supabaseUrl,
            supabaseKey = config.supabaseKey,
        ) {
            httpEngine = provideHttpEngine()
            install(Auth) {
                signInThroughAppLink()
            }
            install(Storage) {}
        }
    }

    single(named("standardClientHttp")) {
        val config = get<AppConfig>()
        provideHttpClient(
            needAuth = false,
            apiHost = config.apiHost,
            apiPort = config.apiPort,
            apiHttps = config.apiHttps,
            bearerTokenBuilder = { null }
        )
    }
    single(named("authClientHttp")) {
        val config = get<AppConfig>()
        provideHttpClient(
            needAuth = true,
            apiHost = config.apiHost,
            apiPort = config.apiPort,
            apiHttps = config.apiHttps,
            bearerTokenBuilder = {
                get<SupabaseClient>().getCurrentBearerToken()
            }
        )
    }
    singleOf(::AuthenticationRepository)
    single {
        UserRepository(
            get(named("standardClientHttp")),
            get(named("authClientHttp"))
        )
    }
    single { BookSearchRepository(get(named("standardClientHttp"))) }
    single { StackSettingsRepository(get(named("standardClientHttp")), get<AppConfig>().supabaseUrl) }
    single { MailCatcherFinder(get<StackSettingsRepository>()::findMailCatcher) }

}

/**
 * Koin module exposing application services and domain use cases.
 *
 * - [SessionManager] observing the auth status
 * - [LoginHandler] wired to [AuthenticationRepository]
 * - [SignupHandler] delegating to [UserRepository.signUpUser] (full signup handled server-side)
 */
val servicesModule = module {
    single<CoroutineScope>(named("appScope")) {
        CoroutineScope(SupervisorJob() + Dispatchers.Main)
    } withOptions {
        onClose { scope: CoroutineScope? ->
            scope?.cancel()
        }
    }

    single { SessionManager(get(), get(), get(), get(named("appScope")), get()) }
    single<UserLoginUseCase> {
        val authRepo = get<AuthenticationRepository>()
        val standardHandler = LoginHandler(authRepo::login)
        val ssoHandler = SsoHandler(authRepo::ssoLogin)

        UserLoginUseCase { command ->
            when (command) {
                is StandardLoginCommand -> standardLogin(loginHandler = standardHandler, command = command)
                is SsoLoginCommand -> ssoLogin(ssoHandler = ssoHandler, command = command)
            }
        }
    }
    single<SignupHandler> { createSignupHandler(get<UserRepository>()) }
    singleOf(::GlobalNotifier)
    single { NotificationRepository(get(named("authClientHttp"))) }
    single {
        NotificationClient(
            httpClient = get(named("authClientHttp")),
            notificationRepository = get(),
            appScope = get(named("appScope")),
            secure = get<AppConfig>().apiHttps,
        )
    }
    single { PushTokenManager(get(), get(), get(named("appScope"))) }
    }
