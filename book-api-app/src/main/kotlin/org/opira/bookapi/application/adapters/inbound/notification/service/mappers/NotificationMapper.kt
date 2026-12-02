package org.opira.bookapi.application.adapters.inbound.notification.service.mappers

import org.opira.common.notifications.Notification
import org.opira.common.notifier.MessageType
import org.opira.user.domain.core.UserNotification

/**
 * Maps a domain [UserNotification] to the transport [Notification]. The two type enums declare the
 * same names, so the mapping is by name; the owner id is not part of the transport model.
 */
fun UserNotification.toNotification() = Notification(
    id = id,
    text = text,
    type = MessageType.valueOf(type.name),
    timestamp = timestamp,
    isRead = isRead,
    route = route,
    targetId = targetId
)
