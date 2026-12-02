package org.opira.common.ai

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable


@Serializable
data class KoogError(
    @SerialName("error")
    val error: Error = Error(),
) {
    @Serializable
    data class Error(
        @SerialName("code")
        val code: Int = 0,
        @SerialName("message")
        val message: String = "",
    )
}
