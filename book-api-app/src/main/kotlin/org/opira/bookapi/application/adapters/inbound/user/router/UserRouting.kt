package org.opira.bookapi.application.adapters.inbound.user.router

import io.github.smiley4.ktoropenapi.config.RouteConfig
import io.github.smiley4.ktoropenapi.resources.get
import io.github.smiley4.ktoropenapi.resources.post
import io.github.smiley4.ktoropenapi.resources.put
import io.ktor.server.auth.authenticate
import io.ktor.server.routing.Route
import org.opira.bookapi.application.adapters.inbound.routers.openapidocs.adminUserUpdateDoc
import org.opira.bookapi.application.adapters.inbound.routers.openapidocs.emailConflictsDoc
import org.opira.bookapi.application.adapters.inbound.routers.openapidocs.getNotificationsDoc
import org.opira.bookapi.application.adapters.inbound.routers.openapidocs.markAllNotificationsAsReadDoc
import org.opira.bookapi.application.adapters.inbound.routers.openapidocs.markNotificationAsReadDoc
import org.opira.bookapi.application.adapters.inbound.routers.openapidocs.repairProfilesDoc
import org.opira.bookapi.application.adapters.inbound.routers.openapidocs.searchUsersDoc
import org.opira.bookapi.application.adapters.inbound.routers.openapidocs.updateNotificationSettingsDoc
import org.opira.bookapi.application.adapters.inbound.routers.openapidocs.userByIdDoc
import org.opira.bookapi.application.adapters.inbound.routers.openapidocs.userByMailDoc
import org.opira.bookapi.application.adapters.inbound.routers.openapidocs.userByUsernameDoc
import org.opira.bookapi.application.adapters.inbound.routers.openapidocs.userUpdateDoc
import org.opira.bookapi.application.adapters.inbound.notification.handler.handleGetNotifications
import org.opira.bookapi.application.adapters.inbound.notification.handler.handleMarkAllNotificationsAsRead
import org.opira.bookapi.application.adapters.inbound.notification.handler.handleMarkNotificationAsRead
import org.opira.bookapi.application.adapters.inbound.notification.handler.handleUpdateNotificationSettings
import org.opira.bookapi.application.adapters.inbound.user.handler.handleAdminUpdateUser
import org.opira.bookapi.application.adapters.inbound.user.handler.handleEmailConflicts
import org.opira.bookapi.application.adapters.inbound.user.handler.handleRepairProfiles
import org.opira.bookapi.application.adapters.inbound.user.handler.handleSearchUsers
import org.opira.bookapi.application.adapters.inbound.user.handler.handleUpdateUser
import org.opira.bookapi.application.adapters.inbound.user.handler.handleUserByEmail
import org.opira.bookapi.application.adapters.inbound.user.handler.handleUserById
import org.opira.bookapi.application.adapters.inbound.user.handler.handleUserByUsername
import org.opira.bookapi.application.adapters.inbound.notification.service.NotificationHistoryService
import org.opira.bookapi.application.adapters.inbound.user.service.ProfileRepairService
import org.opira.bookapi.application.adapters.inbound.user.service.UserService
import org.opira.common.ktor.plugins.withRoles
import org.opira.common.routes.AdminRoute
import org.opira.common.routes.UserRoute.GetNotifications
import org.opira.common.routes.UserRoute.GetUserByEmail
import org.opira.common.routes.UserRoute.GetUserById
import org.opira.common.routes.UserRoute.GetUserByUsername
import org.opira.common.routes.UserRoute.MarkAllNotificationsAsRead
import org.opira.common.routes.UserRoute.MarkNotificationAsRead
import org.opira.common.routes.UserRoute.SearchUsers
import org.opira.common.routes.UserRoute.UpdateNotificationSettings
import org.opira.common.routes.UserRoute.UpdateUser
import org.opira.user.application.ports.inbound.notification.SaveNotificationSettingsUseCase

/**
 * Registers authenticated user query and profile management endpoints.
 */
fun Route.userRouting(
    userService: UserService,
    profileRepairService: ProfileRepairService,
    notificationSettingsUseCase: SaveNotificationSettingsUseCase,
    notificationHistoryService: NotificationHistoryService
) {
    authenticate("auth-jwt") {
        get<GetUserById>(RouteConfig::userByIdDoc, handleUserById(userService))
        get<GetUserByUsername>(RouteConfig::userByUsernameDoc, handleUserByUsername(userService))
        get<GetUserByEmail>(RouteConfig::userByMailDoc, handleUserByEmail(userService))
        put<UpdateUser>(RouteConfig::userUpdateDoc, handleUpdateUser(userService))
        put<UpdateNotificationSettings>(
            RouteConfig::updateNotificationSettingsDoc,
            handleUpdateNotificationSettings(notificationSettingsUseCase)
        )
        get<GetNotifications>(RouteConfig::getNotificationsDoc, handleGetNotifications(notificationHistoryService))
        put<MarkNotificationAsRead>(
            RouteConfig::markNotificationAsReadDoc,
            handleMarkNotificationAsRead(notificationHistoryService)
        )
        put<MarkAllNotificationsAsRead>(
            RouteConfig::markAllNotificationsAsReadDoc,
            handleMarkAllNotificationsAsRead(notificationHistoryService)
        )

        withRoles("admin") {
            put<AdminRoute.UpdateUser>(RouteConfig::adminUserUpdateDoc, handleAdminUpdateUser(userService))
            get<SearchUsers>(RouteConfig::searchUsersDoc, handleSearchUsers(userService))
            post<AdminRoute.RepairProfiles>(RouteConfig::repairProfilesDoc, handleRepairProfiles(profileRepairService))
            get<AdminRoute.EmailConflicts>(RouteConfig::emailConflictsDoc, handleEmailConflicts(profileRepairService))
        }
    }
}
