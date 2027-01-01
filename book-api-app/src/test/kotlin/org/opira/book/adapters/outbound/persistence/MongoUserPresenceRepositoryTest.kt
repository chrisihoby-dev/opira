package org.opira.book.adapters.outbound.persistence

import io.kotest.matchers.shouldBe
import io.kotest.core.extensions.install
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.extensions.testcontainers.TestContainerProjectExtension
import com.mongodb.client.model.Filters.eq
import io.kotest.matchers.nulls.shouldNotBeNull
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.firstOrNull
import org.opira.bookapi.application.adapters.outbound.persistence.model.MongoUserPresence
import org.opira.bookapi.application.adapters.outbound.persistence.MongoUserPresenceRepository
import org.opira.bookapi.infrastructure.config.createMongoDatabase
import org.testcontainers.containers.GenericContainer
import org.testcontainers.utility.DockerImageName

class MongoUserPresenceRepositoryTest : BehaviorSpec({

    val mongoDBContainer = GenericContainer(DockerImageName.parse("mongo:latest"))
        .withExposedPorts(27017)

    install(TestContainerProjectExtension(mongoDBContainer))

    val mongoHost = mongoDBContainer.host
    val mongoPort = mongoDBContainer.getMappedPort(27017)
    val mongoConnectionString = "mongodb://$mongoHost:$mongoPort"
    val mongoDatabase = createMongoDatabase(mongoConnectionString, "presence-test-db")
    val presenceRepository = MongoUserPresenceRepository(mongoDatabase)

    afterEach {
        mongoDatabase.getCollection<Any>("user_presence").drop()
    }

    Given("a MongoUserPresenceRepository") {

        When("a user has no active connections") {
            val isOnline = presenceRepository.invoke("user-offline")

            Then("isOnline should return false") {
                isOnline shouldBe false
            }
        }

        When("marking a user online with a connectionId") {
            val markResult = presenceRepository.markOnline("user-online", "conn-1")
            val isOnline = presenceRepository.invoke("user-online")

            Then("it should return true and report the user online") {
                markResult shouldBe true
                isOnline shouldBe true
            }
        }

        When("marking one of multiple connections offline") {
            presenceRepository.markOnline("user-multi", "conn-1")
            presenceRepository.markOnline("user-multi", "conn-2")

            presenceRepository.markOffline("user-multi", "conn-1")
            val isStillOnline = presenceRepository.invoke("user-multi")

            Then("the user should still be online because conn-2 is active") {
                isStillOnline shouldBe true
            }

            presenceRepository.markOffline("user-multi", "conn-2")
            val isNowOffline = presenceRepository.invoke("user-multi")

            Then("the user should now be offline after all connections closed") {
                isNowOffline shouldBe false
            }
        }

        listOf(40.seconds to true, 50.seconds to false).forEach { (silence, online) ->
            When("the last sign of life of a connection is $silence old") {
                mongoDatabase.getCollection<MongoUserPresence>("user_presence").insertOne(
                    MongoUserPresence(userId = "user-silent", connectionId = "conn-s", lastHeartbeat = Clock.System.now() - silence)
                )
                val isOnline = presenceRepository.invoke("user-silent")

                Then("the user is ${if (online) "still online" else "no longer online: their instance was probably killed"}") {
                    isOnline shouldBe online
                }
            }
        }

        When("updating heartbeat for an active connection") {
            presenceRepository.markOnline("user-heartbeat", "conn-h1")
            delay(50.milliseconds)
            val heartbeatResult = presenceRepository.updateHeartbeat("user-heartbeat", "conn-h1")
            val isOnline = presenceRepository.invoke("user-heartbeat")
            val doc = mongoDatabase.getCollection<MongoUserPresence>("user_presence").find(eq("userId", "user-heartbeat")).firstOrNull()

            Then("heartbeat update should return true and lastHeartbeat should be newer than connectedAt") {
                heartbeatResult shouldBe true
                isOnline shouldBe true
                doc.shouldNotBeNull()
                (doc.lastHeartbeat > doc.connectedAt) shouldBe true
            }
        }
    }
})
