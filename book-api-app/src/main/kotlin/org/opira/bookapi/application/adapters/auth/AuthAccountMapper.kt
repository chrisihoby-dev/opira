package org.opira.bookapi.application.adapters.auth

import kotlin.time.Instant
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import org.opira.user.domain.core.AuthAccount
import org.opira.user.domain.core.Email

private const val EMAIL_PROVIDER = "email"
private const val PROVIDER_KEY = "provider"
private const val PROVIDERS_KEY = "providers"
private const val ROLES_KEY = "roles"
private const val FULL_NAME_KEY = "full_name"
private const val AVATAR_URL_KEY = "avatar_url"

private val WHITESPACE = "\\s+".toRegex()

/**
 * Reads an account of the auth server. The webhook gets it as a database row and the repair of the profiles as an answer of
 * the admin API: the fields around the metadata differ, but what they mean must not, so it is decided here for both.
 *
 * A provider vouches for the email it gives. An address typed at sign-up is its user's only if a link was mailed to it
 * ([confirmationMailed]): auto-confirm confirms addresses nobody checked.
 */
internal fun authAccountOf(
    userId: String,
    email: Email,
    emailConfirmed: Boolean,
    confirmationMailed: Boolean,
    appMetadata: Map<String, JsonElement>?,
    userMetadata: Map<String, JsonElement>?,
    updatedAt: Instant? = null,
): AuthAccount {
    val fromProvider = !isEmailOnly(appMetadata)
    val names = userMetadata.text(FULL_NAME_KEY).orEmpty().trim().split(WHITESPACE)

    return AuthAccount(
        userId = userId,
        email = email,
        fromProvider = fromProvider,
        emailVerified = emailConfirmed && (fromProvider || confirmationMailed),
        firstName = names.first(),
        lastName = names.drop(1).joinToString(" ").ifEmpty { null },
        picture = userMetadata.text(AVATAR_URL_KEY),
        roles = appMetadata?.get(ROLES_KEY)?.jsonArray?.map { it.jsonPrimitive.content },
        updatedAt = updatedAt,
    )
}

private fun isEmailOnly(appMetadata: Map<String, JsonElement>?): Boolean {
    val providers = appMetadata?.get(PROVIDERS_KEY)?.jsonArray?.map { it.jsonPrimitive.content }
    return if (providers.isNullOrEmpty()) {
        appMetadata.text(PROVIDER_KEY) == EMAIL_PROVIDER
    } else {
        providers.all { it == EMAIL_PROVIDER }
    }
}

private fun Map<String, JsonElement>?.text(key: String): String? = this?.get(key)?.jsonPrimitive?.contentOrNull
