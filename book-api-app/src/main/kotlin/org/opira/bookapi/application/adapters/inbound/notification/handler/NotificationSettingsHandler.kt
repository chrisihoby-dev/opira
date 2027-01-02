package org.opira.bookapi.application.adapters.inbound.notification.handler

import io.ktor.http.HttpStatusCode.Companion.BadRequest
import io.ktor.http.HttpStatusCode.Companion.Conflict
import io.ktor.http.HttpStatusCode.Companion.InternalServerError
import io.ktor.http.HttpStatusCode.Companion.NotFound
import io.ktor.http.HttpStatusCode.Companion.OK
import io.ktor.http.HttpStatusCode.Companion.Unauthorized
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import org.opira.common.adapters.outbound.user.dtos.UpdateNotificationSettingsPayload
import org.opira.common.adapters.outbound.user.dtos.toDto
import org.opira.common.routes.UserRoute.UpdateNotificationSettings
import org.opira.common.utils.KtorTypedRequestHandlerFn
import org.opira.user.application.ports.inbound.notification.SaveNotificationSettingsUseCase
import org.opira.user.domain.core.NotificationErrorSource.CONFLICT
import org.opira.user.domain.core.NotificationErrorSource.DATABASE
import org.opira.user.domain.core.NotificationErrorSource.GENERIC
import org.opira.user.domain.core.NotificationErrorSource.INVALID_TOKEN
import org.opira.user.domain.core.NotificationErrorSource.USER_NOT_FOUND
import org.opira.user.domain.core.NotificationSettingsError
import org.opira.user.domain.core.NotificationSettingsSuccess
import org.opira.user.domain.core.UserNotificationSettings
import org.slf4j.LoggerFactory

private val logger = LoggerFactory.getLogger("NotificationHandler")

fun handleUpdateNotificationSettings(useCase: SaveNotificationSettingsUseCase): KtorTypedRequestHandlerFn<UpdateNotificationSettings> = {
    val principal = call.principal<JWTPrincipal>()
    val userId = principal?.payload?.getClaim("sub")?.asString()

    if (userId == null) {
        call.respond(Unauthorized, "User ID not found in token")
    } else {
        val payload = call.receive<UpdateNotificationSettingsPayload>()
        val settings = UserNotificationSettings(
            userId = userId,
            fcmToken = payload.fcmToken,
            isPushEnabled = payload.isPushEnabled,
            platform = payload.platform,
            lastUpdated = System.currentTimeMillis(),
            clearToken = payload.clearToken
        )

        when (val response = useCase(settings)) {
            is NotificationSettingsSuccess -> {
                logger.info("Successfully updated notification settings for user $userId")
                call.respond(OK, response.settings.toDto())
            }

            is NotificationSettingsError -> {
                logger.error(
                    "Failed to update notification settings for user $userId. " +
                            "Source: ${response.source}, Reason: ${response.message}"
                )
                val status = when (response.source) {
                    DATABASE -> InternalServerError
                    CONFLICT -> Conflict
                    INVALID_TOKEN -> BadRequest
                    USER_NOT_FOUND -> NotFound
                    GENERIC -> InternalServerError
                }
                call.respond(status, response.message)
            }
        }
    }
}
