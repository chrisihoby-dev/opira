package org.opira.common.utils

import kotlinx.serialization.KSerializer
import kotlinx.serialization.PolymorphicSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.jsonObject
import org.opira.common.adapters.outbound.user.dtos.ApiError
import org.opira.common.adapters.outbound.user.dtos.ApiFieldError
import org.opira.common.adapters.outbound.user.dtos.ApiSignupSuccess
import org.opira.common.adapters.outbound.user.dtos.ApiSingleResponse
import org.opira.common.adapters.outbound.user.dtos.ApiSuccess
import org.opira.common.adapters.outbound.user.dtos.UserDto

/**
 * Custom polymorphic serializer for the sealed transport type `ApiSingleResponse`.
 *
 * The backend returns one of these shapes for a user-related request:
 * - `ApiError` when an operation fails (contains `errorMessages` field)
 * - `ApiFieldError` when an operation fails with field-specific errors (contains `fieldErrors` field)
 * - `ApiSignupSuccess` when a sign-up is accepted (contains `emailConfirmationRequired` field)
 * - `ApiSuccess` when an operation succeeds with a message (contains `successMessage` field)
 * - `UserDto` when the payload is a concrete user
 *
 * This serializer inspects the JSON object and delegates deserialization to the
 * corresponding concrete serializer based on the presence of the fields above.
 */
object ApiSingleResponseSerializer : KSerializer<ApiSingleResponse> {
    override val descriptor: SerialDescriptor =
        PolymorphicSerializer(ApiSingleResponse::class).descriptor

    override fun deserialize(decoder: Decoder): ApiSingleResponse {
        val jsonDecoder =
            decoder as? JsonDecoder ?: throw SerializationException("This class can be loaded only by Json")
        val jsonObject = jsonDecoder.decodeJsonElement().jsonObject
        return jsonObject["fieldErrors"]?.let {
            jsonDecoder.json.decodeFromString(ApiFieldError.serializer(), jsonObject.toString())
        } ?: jsonObject["errorMessages"]?.let {
            jsonDecoder.json.decodeFromString(ApiError.serializer(), jsonObject.toString())
        } ?: jsonObject["emailConfirmationRequired"]?.let {
            jsonDecoder.json.decodeFromString(ApiSignupSuccess.serializer(), jsonObject.toString())
        } ?: run {
            jsonObject["successMessage"]?.let {
                jsonDecoder.json.decodeFromString(ApiSuccess.serializer(), jsonObject.toString())
            } ?: jsonDecoder.json.decodeFromString(UserDto.serializer(), jsonObject.toString())
        }
    }

    override fun serialize(encoder: Encoder, value: ApiSingleResponse) {
        when (value) {
            is ApiError -> encoder.encodeSerializableValue(ApiError.serializer(), value)
            is ApiFieldError -> encoder.encodeSerializableValue(ApiFieldError.serializer(), value)
            is UserDto -> encoder.encodeSerializableValue(UserDto.serializer(), value)
            is ApiSignupSuccess -> encoder.encodeSerializableValue(ApiSignupSuccess.serializer(), value)
            is ApiSuccess -> encoder.encodeSerializableValue(ApiSuccess.serializer(), value)
        }
    }
}
