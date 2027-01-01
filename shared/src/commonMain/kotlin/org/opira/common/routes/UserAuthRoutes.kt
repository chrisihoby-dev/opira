package org.opira.common.routes

import io.ktor.resources.Resource

/**
 * Type-safe Ktor resources for authentication and user-related endpoints.
 *
 * Base path: `/auth`
 */
@Resource("/auth")
class AuthRoute {
    /**
     * Checks if an email is already registered.
     *
     * GET `/auth/mail-check/{email}`
     */
    @Resource("mail-check/{email}")
    @Suppress("unused")
    class MailCheck(val parent: AuthRoute = AuthRoute(), val email: String)

    /**
     * Checks if a username is already taken.
     *
     * GET `/auth/username-check/{username}`
     */
    @Resource("username-check/{username}")
    @Suppress("unused")
    class UsernameCheck(val parent: AuthRoute = AuthRoute(), val username: String)

    /**
     * Registers a new user.
     *
     * POST `/auth/signup`
     */
    @Resource("signup")
    @Suppress("unused")
    class UserSignup(val parent: AuthRoute = AuthRoute())

    /**
     * Revokes an active authentication token.
     *
     * POST `/auth/logout`
     */
    @Resource("logout")
    @Suppress("unused")
    class Logout(val parent: AuthRoute = AuthRoute())
}


/**
 * Type-safe Ktor resources for user query endpoints.
 *
 * Base path: `/users`
 */
@Resource("/users")
class UserRoute {
    /**
     * Retrieves a user by unique identifier.
     *
     * GET `/users/by-id/{userId}`
     */
    @Resource("by-id/{userId}")
    @Suppress("unused")
    class GetUserById(val parent: UserRoute = UserRoute(), val userId: String)

    /**
     * Retrieves a user by username.
     *
     * GET `/users/by-username/{username}`
     */
    @Resource("by-username/{username}")
    @Suppress("unused")
    class GetUserByUsername(val parent: UserRoute = UserRoute(), val username: String)

    /**
     * Retrieves a user by email address.
     *
     * GET `/users/by-email/{email}`
     */
    @Resource("by-email/{email}")
    @Suppress("unused")
    class GetUserByEmail(val parent: UserRoute = UserRoute(), val email: String)

    /**
     * Updates the authenticated user's profile.
     *
     * PUT `/users/update`
     */
    @Resource("update")
    @Suppress("unused")
    class UpdateUser(val parent: UserRoute = UserRoute())

    /**
     * Searches for users with optional pagination.
     *
     * GET `/users/search?term={term}&page={page}&size={size}`
     */
    @Resource("search")
    @Suppress("unused")
    class SearchUsers(
        val parent: UserRoute = UserRoute(),
        val term: String = "",
        val page: Int = 0,
        val size: Int = 10
    )

    /**
     * Updates the authenticated user's notification settings (FCM token, push enabled).
     *
     * PUT `/users/notifications/settings`
     */
    @Resource("notifications/settings")
    @Suppress("unused")
    class UpdateNotificationSettings(val parent: UserRoute = UserRoute())

    /**
     * Retrieves the authenticated user's notification history.
     *
     * GET `/users/notifications?page={page}&size={size}`
     */
    @Resource("notifications")
    @Suppress("unused")
    class GetNotifications(
        val parent: UserRoute = UserRoute(),
        val page: Int = 0,
        val size: Int = 10
    )

    /**
     * Marks a specific notification as read.
     *
     * PUT `/users/notifications/{notificationId}/read`
     */
    @Resource("notifications/{notificationId}/read")
    @Suppress("unused")
    class MarkNotificationAsRead(
        val parent: UserRoute = UserRoute(),
        val notificationId: String
    )

    /**
     * Marks all notifications of the user as read.
     *
     * PUT `/users/notifications/read-all`
     */
    @Resource("notifications/read-all")
    @Suppress("unused")
    class MarkAllNotificationsAsRead(val parent: UserRoute = UserRoute())
}

/**
 * Type-safe Ktor resources for admin-only operations.
 *
 * Base path: `/admin`
 */
@Resource("/admin")
class AdminRoute {
    /**
     * Updates an existing user's details, including administrative fields like roles.
     *
     * PUT `/admin/users/{userId}`
     */
    @Resource("users/{userId}")
    @Suppress("unused")
    class UpdateUser(val parent: AdminRoute = AdminRoute(), val userId: String)

    /**
     * Repairs the stored users from the accounts of the auth server, without waiting for the repair of the next minute.
     *
     * POST `/admin/users/repair`
     */
    @Resource("users/repair")
    @Suppress("unused")
    class RepairProfiles(val parent: AdminRoute = AdminRoute())

    /**
     * The users no repair can store, because another user's profile has the email of their account.
     *
     * GET `/admin/users/conflicts`
     */
    @Resource("users/conflicts")
    @Suppress("unused")
    class EmailConflicts(val parent: AdminRoute = AdminRoute())
}
