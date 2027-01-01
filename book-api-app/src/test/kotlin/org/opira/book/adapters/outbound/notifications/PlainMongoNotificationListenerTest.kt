package org.opira.book.adapters.outbound.notifications

import io.kotest.assertions.throwables.shouldNotThrowAny
import io.kotest.core.extensions.install
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.extensions.testcontainers.TestContainerProjectExtension
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.withTimeout
import org.opira.bookapi.application.adapters.outbound.notifications.MongoNotificationChangeStreamListener
import org.opira.bookapi.infrastructure.config.createMongoDatabase
import org.opira.user.application.ports.outbound.notification.RealtimeNotificationSender
import org.testcontainers.containers.GenericContainer
import org.testcontainers.utility.DockerImageName

private const val MONGO_PORT = 27017

/** Less than two attempts need, so a listener that tries again is seen. */
private val GIVES_UP_WITHIN = 5.seconds

class PlainMongoNotificationListenerTest : BehaviorSpec({

    val container = GenericContainer(DockerImageName.parse("mongo:latest")).withExposedPorts(MONGO_PORT)
    install(TestContainerProjectExtension(container))
    val database = createMongoDatabase(
        "mongodb://${container.host}:${container.getMappedPort(MONGO_PORT)}", "plain-mongo", runMigrations = false
    )

    Given("a MongoDB that is not a replica set, so it has no stream to listen to") {
        val listener = MongoNotificationChangeStreamListener(database, "this-instance", RealtimeNotificationSender { true })

        When("the book API starts listening") {
            Then("it gives up at once, instead of trying again for ever") {
                shouldNotThrowAny { withTimeout(GIVES_UP_WITHIN) { listener.startListening() } }
            }
        }
    }
})
