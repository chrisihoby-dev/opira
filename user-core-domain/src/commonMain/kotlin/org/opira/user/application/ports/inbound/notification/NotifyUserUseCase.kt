package org.opira.user.application.ports.inbound.notification

import org.opira.user.domain.core.NotificationDeliveryResult
import org.opira.user.domain.core.NotificationType

/**
 * Inbound port for requesting a notification to be sent to a user.
 */
fun interface NotifyUserUseCase {
    /**
     * Executes the notification use case for a given user.
     *
     * @param userId The unique identifier of the recipient user.
     * @param message The content text of the notification.
     * @param type Severity and category of the notification.
     * @param route Optional navigation route for deep-linking in client apps.
     * @param targetId Optional target entity ID associated with the route.
     * @return The structured [NotificationDeliveryResult] outcome.
     */
    suspend operator fun invoke(
        userId: String,
        message: String,
        type: NotificationType,
        route: String?,
        targetId: String?
    ): NotificationDeliveryResult
}

/**
 * Ergonomic operator extension with default argument values.
 */
suspend inline operator fun NotifyUserUseCase.invoke(
    userId: String,
    message: String,
    type: NotificationType = NotificationType.INFO,
    route: String? = null,
    targetId: String? = null
): NotificationDeliveryResult = invoke(userId, message, type, route, targetId)
