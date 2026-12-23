package org.opira.bookapi.application.adapters.inbound.auth.dtos

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
data class SupabaseWebhookPayload(
    val type: String,
    val table: String,
    val schema: String,
    val record: SupabaseAuthRecord? = null,
    @SerialName("old_record")
    val oldRecord: SupabaseAuthRecord? = null
)

@Serializable
data class SupabaseAuthRecord(
    val id: String,
    val email: String? = null,
    /** When the auth server confirmed the email; null until it has. */
    @SerialName("email_confirmed_at")
    val emailConfirmedAt: String? = null,
    /** When the auth server last mailed a confirmation link; null when it never asked the owner to confirm. */
    @SerialName("confirmation_sent_at")
    val confirmationSentAt: String? = null,
    @SerialName("raw_user_meta_data")
    val rawUserMetaData: Map<String, JsonElement>? = null,
    @SerialName("raw_app_meta_data")
    val rawAppMetaData: Map<String, JsonElement>? = null,
    val role: String? = null,
    @SerialName("created_at")
    val createdAt: String? = null,
    @SerialName("updated_at")
    val updatedAt: String? = null
)
