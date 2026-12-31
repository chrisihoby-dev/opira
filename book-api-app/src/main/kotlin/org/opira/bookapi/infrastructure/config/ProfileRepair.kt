package org.opira.bookapi.infrastructure.config

import io.ktor.server.application.Application
import io.ktor.server.plugins.di.dependencies
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.opira.user.application.ports.inbound.auth.RepairProfilesUseCase

private val REPAIR_INTERVAL = 1.minutes

/**
 * Repairs the stored users from the accounts of the auth server, now and then every minute, so that a sign-in whose event was
 * lost (this API or its database was down) is made up for soon, and not at the user's next sign-in.
 *
 * Every instance does it: a repair that finds nothing to do only reads, and the same repair twice ends in the same state.
 * The job is a child of the [Application] scope: Ktor cancels it on shutdown. Must be called after [configureContext] has
 * registered the dependencies.
 */
fun Application.configureProfileRepair() {
    val repairProfiles: RepairProfilesUseCase by dependencies

    launch {
        while (isActive) {
            repairProfiles()
            delay(REPAIR_INTERVAL)
        }
    }
}
