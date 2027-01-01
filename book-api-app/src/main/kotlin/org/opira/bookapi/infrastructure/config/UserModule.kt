package org.opira.bookapi.infrastructure.config

import arrow.core.raise.catch
import io.ktor.server.plugins.di.DependencyRegistry
import io.ktor.server.plugins.di.resolve
import org.opira.bookapi.application.adapters.inbound.auth.service.AuthenticationService
import org.opira.bookapi.application.adapters.inbound.notification.service.NotificationHistoryService
import org.opira.bookapi.application.adapters.inbound.user.service.UserService
import org.opira.bookapi.application.adapters.outbound.auth.SupabaseAuthRepository
import org.opira.bookapi.application.adapters.outbound.notifications.FirebasePushNotificationAdapter
import org.opira.bookapi.application.adapters.outbound.notifications.MongoNotificationChangeStreamListener
import org.opira.bookapi.application.adapters.outbound.notifications.WebSocketRealtimeNotificationAdapter
import org.opira.bookapi.application.adapters.outbound.persistence.MongoNotificationRepository
import org.opira.bookapi.application.adapters.outbound.persistence.MongoNotificationSettingsRepository
import org.opira.bookapi.application.adapters.outbound.persistence.MongoTokenRevocationRepository
import org.opira.bookapi.application.adapters.inbound.user.service.ProfileRepairService
import org.opira.bookapi.application.adapters.outbound.persistence.MongoEmailConflictRepository
import org.opira.bookapi.application.adapters.outbound.persistence.MongoUserCommandRepository
import org.opira.bookapi.application.adapters.outbound.persistence.MongoUserFinder
import org.opira.bookapi.application.adapters.outbound.persistence.MongoUserPresenceRepository
import org.opira.bookapi.application.adapters.websocket.NotificationSessionRegisterer
import org.opira.bookapi.application.adapters.websocket.NotificationSessionRegistry
import org.opira.bookapi.application.adapters.websocket.NotificationSessionUnregisterer
import org.opira.bookapi.application.adapters.websocket.WebSocketNotificationSender
import org.opira.common.utils.sha256Hex
import org.opira.user.application.ports.inbound.auth.BootstrapAdminUseCase
import org.opira.user.application.ports.inbound.auth.RevokeTokenUseCase
import org.opira.user.application.ports.inbound.auth.UserSignupUseCase
import org.opira.user.application.ports.inbound.auth.UserUpdateUseCase
import org.opira.user.application.ports.outbound.auth.TokenHasher
import org.opira.user.application.ports.outbound.auth.TokenRevocationChecker
import org.opira.user.application.ports.outbound.auth.TokenRevoker
import org.opira.user.application.ports.outbound.auth.UserByEmailFinder
import org.opira.user.application.ports.outbound.auth.UserByIdFinder
import org.opira.user.application.ports.outbound.auth.UserByUsernameFinder
import org.opira.user.application.usecase.auth.bootstrapAdmin
import org.opira.user.application.usecase.auth.revokeToken
import org.opira.user.application.ports.inbound.notification.NotifyUserUseCase
import org.opira.user.application.ports.inbound.notification.SaveNotificationSettingsUseCase
import org.opira.user.application.ports.outbound.auth.AuthAccountChecker
import org.opira.user.application.ports.outbound.auth.AuthRegistrationPorts
import org.opira.user.application.ports.outbound.auth.EmailUniquenessChecker
import org.opira.user.application.ports.outbound.auth.EmailVerificationMarker
import org.opira.user.application.ports.outbound.auth.SignupCanceler
import org.opira.user.application.ports.outbound.auth.SignupHandler
import org.opira.user.application.ports.outbound.auth.SsoUserSyncer
import org.opira.user.application.ports.outbound.auth.UserAuthSyncer
import org.opira.user.application.ports.outbound.auth.UserSaver
import org.opira.user.application.ports.outbound.auth.UserUniquenessPorts
import org.opira.user.application.ports.outbound.auth.UsernameUniquenessChecker
import org.opira.user.application.ports.outbound.notification.UserNotificationsFetcher
import org.opira.user.application.ports.outbound.notification.NotificationSettingsFetcher
import org.opira.user.application.ports.outbound.notification.AllNotificationsReadMarker
import org.opira.user.application.ports.outbound.notification.NotificationReadMarker
import org.opira.user.application.ports.outbound.notification.NotificationDeliveryPorts
import org.opira.user.application.ports.outbound.notification.NotificationIdGenerator
import org.opira.user.application.ports.outbound.notification.NotificationStoragePorts
import org.opira.user.application.ports.outbound.notification.PushNotificationSender
import org.opira.user.application.ports.outbound.notification.RealtimeNotificationSender
import org.opira.user.application.ports.outbound.notification.PushTokenReleaser
import org.opira.user.application.ports.outbound.notification.NotificationSaver
import org.opira.user.application.ports.inbound.auth.RepairProfilesUseCase
import org.opira.user.application.ports.outbound.auth.AuthAccountsFetcher
import org.opira.user.application.ports.outbound.auth.EmailConflictsFetcher
import org.opira.user.application.ports.outbound.auth.EmailConflictsSaver
import org.opira.user.application.ports.outbound.auth.StoredUsersFetcher
import org.opira.user.application.ports.outbound.notification.NotificationSettingsSaver
import org.opira.user.application.ports.outbound.notification.UserPresenceChecker
import org.opira.user.application.ports.outbound.notification.UserPresenceTracker
import org.opira.user.application.ports.outbound.search.UserFinder
import org.opira.user.application.ports.outbound.search.UserSearcher
import org.opira.user.application.usecase.notification.generateDefaultNotificationId
import org.opira.user.application.usecase.notification.notifyUser
import org.opira.user.application.usecase.notification.saveNotificationSettings
import org.opira.user.application.usecase.search.SearchUsersUseCase
import org.opira.user.application.usecase.search.UserSearchUseCase
import org.opira.user.application.usecase.auth.standardSignUp
import org.opira.user.application.usecase.auth.ssoSignUp
import org.opira.user.application.usecase.auth.standardUpdateUser
import org.opira.user.application.usecase.auth.confirmEmail
import org.opira.user.application.usecase.auth.repairProfiles
import org.opira.user.application.usecase.auth.ssoUpdateUser
import org.opira.user.domain.core.ConfirmEmailCommand
import org.opira.user.domain.core.SignupSuccess
import org.opira.user.domain.core.SsoSignupCommand
import org.opira.user.domain.core.StandardSignupCommand
import org.opira.user.domain.core.StandardUpdateUserCommand
import org.opira.user.domain.core.SsoUpdateUserCommand
import org.opira.user.domain.core.UniquenessCheckError
import org.opira.user.domain.core.UniquenessCheckResult
import org.slf4j.LoggerFactory
import kotlin.time.Clock

private val uniquenessLogger = LoggerFactory.getLogger("UniquenessCheck")

private fun mongoBackedEmailChecker(userFinder: UserFinder) = EmailUniquenessChecker { email ->
    catch({ UniquenessCheckResult(userFinder.doesEmailExist(email)) }) {
        uniquenessLogger.error("Email uniqueness check failed", it)
        UniquenessCheckError("Failed to verify email uniqueness")
    }
}

private fun mongoBackedUsernameChecker(userFinder: UserFinder) = UsernameUniquenessChecker { username ->
    catch({ UniquenessCheckResult(userFinder.doesUsernameExist(username)) }) {
        uniquenessLogger.error("Username uniqueness check failed", it)
        UniquenessCheckError("Failed to verify username uniqueness")
    }
}

private const val TEST_EMAIL_SUFFIX = "@opira.test"
private const val MOCK_USER_ID_PREFIX = "mock-"

fun DependencyRegistry.userModule(
    autoConfirmEmail: Boolean,
    signupHandler: SignupHandler? = null,
    userSearcher: UserSearcher? = null
) {
    provide { MongoUserCommandRepository(resolve()) }
    provide { MongoUserFinder(resolve()) }
    provide<UserFinder> { resolve<MongoUserFinder>() }
    provide<UserSearcher> { resolve<MongoUserFinder>() }
    provide { SupabaseAuthRepository(resolve(), autoConfirmEmail) }
    provide { MongoTokenRevocationRepository(resolve()) }
    provide<TokenRevoker> { resolve<MongoTokenRevocationRepository>() }
    provide<TokenRevocationChecker> { resolve<MongoTokenRevocationRepository>() }
    provide<TokenHasher> { TokenHasher(::sha256Hex) }
    provide<RevokeTokenUseCase> {
        val tokenRevoker = resolve<TokenRevoker>()
        val tokenHasher = resolve<TokenHasher>()
        RevokeTokenUseCase { command ->
            revokeToken(
                tokenRevoker = tokenRevoker,
                tokenHasher = tokenHasher,
                command = command
            )
        }
    }
    provide<BootstrapAdminUseCase> {
        val userFinder = resolve<UserFinder>()
        val mongoUserCommandRepository = resolve<MongoUserCommandRepository>()
        val supabaseAuthRepository = resolve<SupabaseAuthRepository>()

        val effectiveSignupHandler = signupHandler ?: SignupHandler { email, username, password, roles ->
            if (email.value.endsWith(TEST_EMAIL_SUFFIX)) {
                SignupSuccess(userId = "$MOCK_USER_ID_PREFIX$email", email = email)
            } else {
                supabaseAuthRepository.createConfirmedAccount(email, username, password, roles)
            }
        }

        // Test users carry a mock id and have no account on a real auth server.
        val authAccountChecker = AuthAccountChecker { userId ->
            if (userId.startsWith(MOCK_USER_ID_PREFIX)) true else supabaseAuthRepository.authAccountExists(userId)
        }

        BootstrapAdminUseCase { command ->
            bootstrapAdmin(
                findUserByEmail = UserByEmailFinder(userFinder::findUserByEmail),
                findUserByUsername = UserByUsernameFinder(userFinder::findUserByUsername),
                saveUser = UserSaver(mongoUserCommandRepository::saveUser),
                signUpAuth = effectiveSignupHandler,
                authAccountExists = authAccountChecker,
                command = command
            )
        }
    }
    provide {
        val userFinder = resolve<UserFinder>()
        val mongoUserCommandRepository = resolve<MongoUserCommandRepository>()
        val supabaseAuthRepository = resolve<SupabaseAuthRepository>()

        val defaultSignupHandler = SignupHandler { email, username, password, roles ->
            if (email.value.endsWith(TEST_EMAIL_SUFFIX)) {
                SignupSuccess(userId = "$MOCK_USER_ID_PREFIX$email", email = email)
            } else {
                supabaseAuthRepository.signUp(email, username, password, roles)
            }
        }
        val defaultSignupCanceler = SignupCanceler(supabaseAuthRepository::deleteUserById)

        val uniquenessPorts = object : UserUniquenessPorts {
            override val emailChecker = mongoBackedEmailChecker(userFinder)
            override val usernameChecker = mongoBackedUsernameChecker(userFinder)
        }
        val authPorts = object : AuthRegistrationPorts {
            override val handler = signupHandler ?: defaultSignupHandler
            override val canceler = defaultSignupCanceler
        }

        UserSignupUseCase { command ->
            when (command) {
                is StandardSignupCommand -> standardSignUp(
                    uniqueness = uniquenessPorts,
                    saveUser = UserSaver(mongoUserCommandRepository::saveUser),
                    auth = authPorts,
                    command = command
                )
                is SsoSignupCommand -> ssoSignUp(
                    syncSsoUser = SsoUserSyncer(mongoUserCommandRepository::syncSsoUser),
                    command = command
                )
            }
        }
    }

    provide {
        AuthenticationService(
            userSignupUseCase = resolve(),
            userUpdateUseCase = resolve(),
            revokeTokenUseCase = resolve()
        )
    }

    provide {
        val userFinder = resolve<UserFinder>()
        val mongoUserCommandRepository = resolve<MongoUserCommandRepository>()
        val supabaseAuthRepository = resolve<SupabaseAuthRepository>()

        val authSyncer = UserAuthSyncer { user ->
            if (user.email.value.endsWith(TEST_EMAIL_SUFFIX)) {
                user
            } else {
                supabaseAuthRepository.saveUser(user)
            }
        }

        UserUpdateUseCase { command ->
            when (command) {
                is StandardUpdateUserCommand -> standardUpdateUser(
                    findUserById = UserByIdFinder(userFinder::findUserById),
                    persistUser = UserSaver(mongoUserCommandRepository::saveUser),
                    syncUserAuth = authSyncer,
                    emailUniquenessChecker = mongoBackedEmailChecker(userFinder),
                    usernameUniquenessChecker = mongoBackedUsernameChecker(userFinder),
                    command = command
                )
                is SsoUpdateUserCommand -> ssoUpdateUser(
                    syncSsoUser = SsoUserSyncer(mongoUserCommandRepository::syncSsoUser),
                    command = command
                )
                is ConfirmEmailCommand -> confirmEmail(
                    markEmailVerified = EmailVerificationMarker(mongoUserCommandRepository::markEmailVerified),
                    command = command
                )
            }
        }
    }
    provide { MongoEmailConflictRepository(resolve()) }
    provide<EmailConflictsFetcher> { EmailConflictsFetcher(resolve<MongoEmailConflictRepository>()::findConflicts) }
    provide { ProfileRepairService(repairProfiles = resolve(), fetchConflicts = resolve()) }
    provide<RepairProfilesUseCase> {
        val userFinder = resolve<MongoUserFinder>()
        val mongoUserCommandRepository = resolve<MongoUserCommandRepository>()
        val supabaseAuthRepository = resolve<SupabaseAuthRepository>()
        val conflictRepository = resolve<MongoEmailConflictRepository>()

        RepairProfilesUseCase {
            repairProfiles(
                fetchAccounts = AuthAccountsFetcher(supabaseAuthRepository::fetchAccounts),
                fetchStoredUsers = StoredUsersFetcher(userFinder::findUsers),
                syncSsoUser = SsoUserSyncer(mongoUserCommandRepository::syncSsoUser),
                markEmailVerified = EmailVerificationMarker(mongoUserCommandRepository::markEmailVerified),
                saveConflicts = EmailConflictsSaver(conflictRepository::saveConflicts),
                now = Clock.System.now(),
            )
        }
    }
    provide { UserSearchUseCase(resolve()) }
    provide { SearchUsersUseCase(userSearcher ?: resolve<UserSearcher>()) }

    // Notifications
    provide<MongoNotificationSettingsRepository> { MongoNotificationSettingsRepository(resolve()) }
    provide<SaveNotificationSettingsUseCase> {
        val settingsRepository = resolve<MongoNotificationSettingsRepository>()
        SaveNotificationSettingsUseCase { settings ->
            saveNotificationSettings(
                saveSettings = NotificationSettingsSaver(settingsRepository::saveSettings),
                releasePushToken = PushTokenReleaser(settingsRepository::releasePushToken),
                settings = settings
            )
        }
    }
    provide<NotificationSettingsFetcher> {
        NotificationSettingsFetcher(resolve<MongoNotificationSettingsRepository>()::getSettings)
    }
    provide<MongoNotificationRepository> { MongoNotificationRepository(resolve()) }
    provide<NotificationSaver> { resolve<MongoNotificationRepository>() }
    provide {
        val notificationRepository = resolve<MongoNotificationRepository>()
        NotificationHistoryService(
            fetchNotifications = UserNotificationsFetcher(notificationRepository::getNotifications),
            markNotificationRead = NotificationReadMarker(notificationRepository::markAsRead),
            markAllNotificationsRead = AllNotificationsReadMarker(notificationRepository::markAllAsRead)
        )
    }
    provide { MongoUserPresenceRepository(resolve()) }
    provide<UserPresenceChecker> { resolve<MongoUserPresenceRepository>() }
    provide<UserPresenceTracker> { resolve<MongoUserPresenceRepository>() }

    provide { NotificationSessionRegistry() }
    provide<NotificationSessionRegisterer> { resolve<NotificationSessionRegistry>() }
    provide<NotificationSessionUnregisterer> { resolve<NotificationSessionRegistry>() }
    provide<WebSocketNotificationSender> { resolve<NotificationSessionRegistry>() }

    provide<RealtimeNotificationSender> { WebSocketRealtimeNotificationAdapter(resolve<WebSocketNotificationSender>()) }
    provide<PushNotificationSender> { FirebasePushNotificationAdapter() }
    provide<NotificationIdGenerator> { NotificationIdGenerator(::generateDefaultNotificationId) }

    provide {
        MongoNotificationChangeStreamListener(
            database = resolve(),
            notificationSender = resolve<WebSocketNotificationSender>()
        )
    }

    provide<NotificationDeliveryPorts> {
        val userPresence = resolve<UserPresenceChecker>()
        val realtimePort = resolve<RealtimeNotificationSender>()
        val pushPort = resolve<PushNotificationSender>()
        object : NotificationDeliveryPorts {
            override val presence = userPresence
            override val realtime = realtimePort
            override val push = pushPort
        }
    }

    provide<NotificationStoragePorts> {
        val savePort = resolve<NotificationSaver>()
        val settingsPort = resolve<NotificationSettingsFetcher>()
        val idGen = resolve<NotificationIdGenerator>()
        object : NotificationStoragePorts {
            override val save = savePort
            override val settings = settingsPort
            override val idGenerator = idGen
        }
    }

    provide<NotifyUserUseCase> {
        val delivery = resolve<NotificationDeliveryPorts>()
        val storage = resolve<NotificationStoragePorts>()

        NotifyUserUseCase { userId, message, type, route, targetId ->
            notifyUser(
                delivery = delivery,
                storage = storage,
                userId = userId,
                message = message,
                type = type,
                route = route,
                targetId = targetId
            )
        }
    }
    provide {
        UserService(
            userSearchUseCase = resolve(),
            searchUsersUseCase = resolve(),
            userUpdateUseCase = resolve(),
            notifyUserUseCase = resolve()
        )
    }
}


