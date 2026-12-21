package org.opira.common.utils

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm.HMAC256
import io.ktor.client.HttpClient
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.resources.Resources
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.config.MapApplicationConfig
import io.ktor.server.testing.ApplicationTestBuilder
import java.lang.System.getenv
import java.time.LocalDateTime.now
import java.time.ZoneOffset
import java.util.Date
import org.opira.common.config.apiJsonConfig
import org.opira.common.ktor.plugins.AppMetaData

fun ApplicationTestBuilder.createHttpClientForTesting(): HttpClient = createClient {
    install(ContentNegotiation) {
        json(apiJsonConfig)
    }
    install(Resources)
}

/** The webhook secret [createTestConfig] sets unless told otherwise; webhook requests in tests send it. */
const val TEST_WEBHOOK_SECRET = "test-webhook-secret"

fun createTestConfig(
    mongoConnectionString: String = "null",
    serviceRole: String,
    signingSecret: String,
    supabaseDomain: String = "test.supabase.co",
    // null leaves it unset, as in an app started without SUPABASE_WEBHOOK_SECRET.
    webhookSecret: String? = TEST_WEBHOOK_SECRET,
): MapApplicationConfig =
    MapApplicationConfig(
        "database.endpoint" to mongoConnectionString,
        "supabase.domain" to supabaseDomain,
        "supabase.auth.serviceRole" to serviceRole,
        "supabase.auth.signingSecret" to signingSecret,
        "supabase.auth.standardApiAudience" to "authenticated",
        "supabase.scraper.mail" to "scraper@opira.org",
        "supabase.scraper.password" to "scraper-password",
        "api.app-base-url" to "http://localhost:8080",
        "ai.openRouter.apiKey" to "some-api-key",
        "ai.openRouter.model" to "deepseek/deepseek-chat-v3-0324",
        "ai.openRouter.timeoutSeconds" to "60",
        "webApi.host" to "localhost",
        "webApi.port" to "8080",
        "api.app-base-url" to "http://localhost:8081",
        ).apply { webhookSecret?.let { put("supabase.webhookSecret", it) } }

val appMetadataObject = AppMetaData(
    provider = "someone", providers = listOf("someone"), roles = listOf("admin")
)

val claims = mapOf(
    "provider" to appMetadataObject.provider,
    "providers" to appMetadataObject.providers,
    "roles" to appMetadataObject.roles
)
val supabaseSigningSecret: String = getenv("SUPABASE_SIGNING_SECRET") ?: "default-test-secret-key-that-is-long-enough"
val supabaseServiceRole: String = getenv("SUPABASE_SERVICE_ROLE") ?: "default-service-role"
const val AUTH_DOMAIN = "test.supabase.co"
val secretKey = supabaseSigningSecret
const val AUTH_URL = "https://$AUTH_DOMAIN/auth/v1"
private const val DAYS_NUMBER = 10L

val accessToken: String? = JWT.create().withSubject("some-subject")
    .withAudience("authenticated")
    .withIssuer(AUTH_URL)
    .withClaim("app_metadata", claims)
    .withExpiresAt(Date.from(now().plusDays(DAYS_NUMBER).toInstant(ZoneOffset.UTC)))
    .sign(HMAC256(secretKey))
val expiredAccessToken: String? = JWT.create().withSubject("some-subject")
    .withAudience("authenticated")
    .withIssuer(AUTH_URL)
    .withClaim("app_metadata", claims)
    .withExpiresAt(Date.from(now().minusDays(DAYS_NUMBER).toInstant(ZoneOffset.UTC)))
    .sign(HMAC256(secretKey))

val regularUserClaims = mapOf(
    "provider" to "someone",
    "providers" to listOf("someone"),
    "roles" to listOf("user")
)

val regularUserAccessToken: String = JWT.create().withSubject("regular-user-subject")
    .withAudience("authenticated")
    .withIssuer(AUTH_URL)
    .withClaim("app_metadata", regularUserClaims)
    .withExpiresAt(Date.from(now().plusDays(DAYS_NUMBER).toInstant(ZoneOffset.UTC)))
    .sign(HMAC256(secretKey))

