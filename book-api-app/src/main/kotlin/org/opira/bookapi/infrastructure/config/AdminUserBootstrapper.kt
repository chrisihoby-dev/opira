package org.opira.bookapi.infrastructure.config

import org.opira.user.application.ports.inbound.auth.BootstrapAdminUseCase
import org.opira.user.domain.core.BootstrapAdminAlreadyExists
import org.opira.user.domain.core.BootstrapAdminCommand
import org.opira.user.domain.core.BootstrapAdminCreated
import org.opira.user.domain.core.BootstrapAdminCreatedWithoutAuthAccount
import org.opira.user.domain.core.BootstrapAdminError
import org.opira.user.domain.core.BootstrapAdminExistsWithoutAuthAccount
import org.opira.user.domain.core.BootstrapAdminRefused
import org.opira.user.domain.core.BootstrapAdminResponse
import org.opira.user.domain.core.BootstrapAdminSkipped
import org.slf4j.LoggerFactory

/**
 * Startup bootstrapper responsible for dispatching an admin bootstrap command to the
 * inbound [BootstrapAdminUseCase] port and logging the outcome.
 */
object AdminUserBootstrapper {
    private val logger = LoggerFactory.getLogger(AdminUserBootstrapper::class.java)

    /**
     * Executes the bootstrap workflow through the pure inbound usecase port.
     */
    suspend fun bootstrap(
        config: AdminBootstrapConfig,
        bootstrapAdminUseCase: BootstrapAdminUseCase
    ): BootstrapAdminResponse {
        val command = BootstrapAdminCommand(
            email = config.email,
            password = config.password,
            username = config.username
        )

        val response = bootstrapAdminUseCase(command)
        when (response) {
            is BootstrapAdminCreated -> logger.info(
                "Admin user '{}' ({}) successfully bootstrapped with id '{}'.",
                response.username,
                response.email,
                response.userId
            )
            is BootstrapAdminCreatedWithoutAuthAccount -> logger.warn(
                "Admin user '{}' ({}) was stored with the local id '{}' but has NO auth account, so nobody can log in " +
                    "as it: the auth server said '{}'. Fix the auth server, delete this admin and restart.",
                response.username,
                response.email,
                response.userId,
                response.reason
            )
            is BootstrapAdminExistsWithoutAuthAccount -> logger.warn(
                "Admin user '{}' is in the database with id '{}', but the auth server has no account with that id, so " +
                    "nobody can log in as it. The two databases are out of step (for example a new auth database " +
                    "beside an older MongoDB). Delete this user from MongoDB and restart to create both again, or " +
                    "restore the auth database.",
                response.email,
                response.userId
            )
            is BootstrapAdminAlreadyExists -> logger.info(
                "Admin user '{}' already exists with admin role in database. Bootstrap complete.",
                response.email
            )
            is BootstrapAdminRefused -> logger.warn(
                "No admin was created: an account that is not an admin already has the email '{}' or the username '{}'. " +
                    "That account was not changed. Set another ADMIN_BOOTSTRAP_EMAIL and ADMIN_BOOTSTRAP_USERNAME and " +
                    "restart; the admin created then can give the admin role to that account from its user page.",
                response.email,
                response.username
            )
            is BootstrapAdminSkipped -> logger.info(
                "Admin bootstrap credentials not provided; skipping admin user provisioning."
            )
            is BootstrapAdminError -> logger.error(
                "Admin bootstrap failed: {}",
                response.message
            )
        }
        return response
    }
}
