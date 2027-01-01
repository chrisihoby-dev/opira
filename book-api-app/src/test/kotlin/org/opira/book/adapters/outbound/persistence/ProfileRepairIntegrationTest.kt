package org.opira.book.adapters.outbound.persistence

import com.mongodb.client.model.Filters.eq
import com.mongodb.client.model.Updates.set
import io.kotest.core.extensions.install
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.extensions.testcontainers.TestContainerProjectExtension
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.toList
import org.bson.Document
import org.opira.book.email
import org.opira.bookapi.application.adapters.outbound.persistence.MongoEmailConflictRepository
import org.opira.bookapi.application.adapters.outbound.persistence.MongoUserCommandRepository
import org.opira.bookapi.application.adapters.outbound.persistence.MongoUserFinder
import org.opira.bookapi.infrastructure.config.createMongoDatabase
import org.opira.user.application.ports.outbound.auth.AuthAccountsFetcher
import org.opira.user.application.ports.outbound.auth.EmailConflictsSaver
import org.opira.user.application.ports.outbound.auth.EmailVerificationMarker
import org.opira.user.application.ports.outbound.auth.SsoUserSyncer
import org.opira.user.application.ports.outbound.auth.StoredUsersFetcher
import org.opira.user.application.usecase.auth.repairProfiles
import org.opira.user.domain.core.AuthAccount
import org.opira.user.domain.core.EmailConflict
import org.opira.user.domain.core.ProfilesRepaired
import org.opira.user.domain.core.RepairProfilesResponse
import org.opira.user.domain.core.UserEntity
import org.testcontainers.containers.GenericContainer
import org.testcontainers.utility.DockerImageName

private const val MONGO_PORT = 27017
private const val INSTANCES = 4
private const val ROUNDS = 20
private val NOW = Instant.parse("2026-12-31T12:00:00Z")

private fun googleAccount(userId: String, email: String) =
    AuthAccount(userId = userId, email = email(email), fromProvider = true, emailVerified = true, updatedAt = NOW - 1.hours)

private fun repaired(count: Int) = ProfilesRepaired(repaired = count, failed = 0, conflicts = emptyList())

private fun RepairProfilesResponse.shouldBeRepaired(): ProfilesRepaired = shouldBeInstanceOf<ProfilesRepaired>()

class ProfileRepairIntegrationTest : BehaviorSpec() {
    init {
        val container = GenericContainer(DockerImageName.parse("mongo:latest")).withExposedPorts(MONGO_PORT)
        install(TestContainerProjectExtension(container))
        val database = createMongoDatabase("mongodb://${container.host}:${container.getMappedPort(MONGO_PORT)}", "profile-repair")
        val commands = MongoUserCommandRepository(database)
        val finder = MongoUserFinder(database)
        val conflicts = MongoEmailConflictRepository(database)
        val users = database.getCollection<Document>("users")

        suspend fun repair(vararg accounts: AuthAccount, now: Instant = NOW) = repairProfiles(
            fetchAccounts = AuthAccountsFetcher { accounts.toList() },
            fetchStoredUsers = StoredUsersFetcher(finder::findUsers),
            syncSsoUser = SsoUserSyncer(commands::syncSsoUser),
            markEmailVerified = EmailVerificationMarker(commands::markEmailVerified),
            saveConflicts = EmailConflictsSaver(conflicts::saveConflicts),
            now = now,
        )

        suspend fun storeEmailUser(userId: String, email: String, username: String) =
            commands.saveUser(UserEntity(userId = userId, email = email(email), username = username, roles = listOf("user")))

        afterEach {
            commands.deleteAll()
            conflicts.saveConflicts(emptyList())
        }

        Given("Google users whose events were lost") {
            storeEmailUser("reader-1", "alex@company.example", "alex")

            When("the profiles are repaired, then repaired again") {
                val accounts = arrayOf(googleAccount("11111111-aaaa", "alex@mail.example"), googleAccount("22222222-bbbb", "sam@mail.example"))
                val first = repair(*accounts)
                val stored = users.find().toList()
                val second = repair(*accounts)

                Then("each has a profile, even when their username is taken, and the second time nothing is written") {
                    first shouldBe repaired(2)
                    finder.findUserById("11111111-aaaa")?.username shouldBe "alex-11111111"
                    finder.findUserById("22222222-bbbb")?.username shouldBe "sam"
                    second shouldBe repaired(0)
                    users.find().toList() shouldBe stored
                }
            }
        }

        Given("a Google user who chose a username, and whose email has changed on the auth server") {
            repair(googleAccount("google-1", "alex@mail.example"))
            users.updateOne(eq("authUserId", "google-1"), set("username", "my-pick"))

            When("the profiles are repaired") {
                val response = repair(googleAccount("google-1", "alex@new.example"))

                Then("the email follows, and the username stays") {
                    response shouldBe repaired(1)
                    (val followed = email, val username) = finder.findUserById("google-1").shouldNotBeNull()
                    followed shouldBe email("alex@new.example")
                    username shouldBe "my-pick"
                }
            }
        }

        Given("several instances that repair at the same moment") {
            When("a user is missing, $ROUNDS times") {
                val responses = (1..ROUNDS).flatMap { round ->
                    coroutineScope {
                        List(INSTANCES) { async(Dispatchers.IO) { repair(googleAccount("google-$round", "alex$round@mail.example")) } }.awaitAll()
                    }
                }

                Then("no repair fails, and there is one user each time") {
                    responses.sumOf { it.shouldBeRepaired().failed } shouldBe 0
                    users.countDocuments() shouldBe ROUNDS.toLong()
                }
            }

            When("they find the same conflict") {
                storeEmailUser("reader-1", "alex@mail.example", "alex")
                repeat(ROUNDS) {
                    coroutineScope {
                        List(INSTANCES) { async(Dispatchers.IO) { repair(googleAccount("google-1", "alex@mail.example")) } }.awaitAll()
                    }
                }

                Then("it is stored once") {
                    conflicts.findConflicts().map { it.userId } shouldContainExactly listOf("google-1")
                }
            }
        }

        Given("a Google user whose email is on another user's profile") {
            val account = googleAccount("google-1", "alex@mail.example")
            val conflict = EmailConflict(
                userId = "google-1",
                email = email("alex@mail.example"),
                heldByUserId = "reader-1",
                heldByUsername = "alex",
                holderHasAccount = false,
                since = NOW,
            )

            When("the profiles are repaired twice") {
                storeEmailUser("reader-1", "alex@mail.example", "alex")
                val first = repair(account)
                val second = repair(account, now = NOW + 5.minutes)

                Then("the conflict is stored, with the date it was first seen") {
                    first shouldBe ProfilesRepaired(repaired = 0, failed = 0, conflicts = listOf(conflict))
                    second shouldBe first
                    conflicts.findConflicts() shouldContainExactly listOf(conflict)
                }
            }

            When("the other user gives the email up") {
                storeEmailUser("reader-1", "alex@mail.example", "alex")
                repair(account)
                storeEmailUser("reader-1", "alex@company.example", "alex")
                val response = repair(account)

                Then("the user is stored at the next repair, and the conflict is gone") {
                    response shouldBe repaired(1)
                    finder.findUserById("google-1")?.email shouldBe email("alex@mail.example")
                    conflicts.findConflicts() shouldBe emptyList()
                }
            }
        }

        Given("a user who confirmed their email while the event was lost") {
            storeEmailUser("reader-1", "reader@example.com", "reader")

            When("the profiles are repaired") {
                val account = AuthAccount(userId = "reader-1", email = email("reader@example.com"), fromProvider = false, emailVerified = true)
                val response = repair(account)

                Then("the confirmation is recorded") {
                    response shouldBe repaired(1)
                    finder.findUserById("reader-1")?.emailVerified shouldBe true
                }
            }
        }
    }
}
