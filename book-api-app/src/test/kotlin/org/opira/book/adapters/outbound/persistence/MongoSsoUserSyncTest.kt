package org.opira.book.adapters.outbound.persistence

import com.mongodb.MongoWriteException
import com.mongodb.client.model.Filters.and
import com.mongodb.client.model.Filters.eq
import com.mongodb.client.model.Updates.combine
import com.mongodb.client.model.Updates.set
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.extensions.install
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.extensions.testcontainers.TestContainerProjectExtension
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.bson.Document
import org.opira.bookapi.application.adapters.outbound.persistence.MongoUserCommandRepository
import org.opira.bookapi.infrastructure.config.createMongoDatabase
import org.opira.bookapi.infrastructure.db.migrations.USER_AUTH_ID_INDEX
import org.opira.user.domain.core.SsoUserSync
import org.testcontainers.containers.GenericContainer
import org.testcontainers.utility.DockerImageName

private const val MONGO_PORT = 27017
private const val ROUNDS = 20

// One Google sign-in sends about 8 events at once; the auth server confirms the email in its sixth write
// (supabase/auth v2.198.0), so the first five events still say "not confirmed".
private const val EVENTS_PER_SIGN_IN = 8
private const val FIRST_CONFIRMED_EVENT = 5

private fun googleSync(userId: String, emailVerified: Boolean) = SsoUserSync(
    userId = userId,
    email = "$userId@example.com",
    emailVerified = emailVerified,
    usernameIfNew = userId,
    firstNameIfNone = "Jane",
    lastNameIfNone = "Doe",
    pictureIfNone = "https://example.com/$userId.png",
)

class MongoSsoUserSyncTest : BehaviorSpec() {
    init {
        val container = GenericContainer(DockerImageName.parse("mongo:latest")).withExposedPorts(MONGO_PORT)
        install(TestContainerProjectExtension(container))
        val database = createMongoDatabase("mongodb://${container.host}:${container.getMappedPort(MONGO_PORT)}", "sso-user-sync")
        val repository = MongoUserCommandRepository(database)
        val users = database.getCollection<Document>("users")

        afterEach { repository.deleteAll() }

        Given("the events of one new Google sign-in, synced all at once") {
            When("that happens $ROUNDS times, for a new user each time") {
                repeat(ROUNDS) { round ->
                    coroutineScope {
                        List(EVENTS_PER_SIGN_IN) { event ->
                            async(Dispatchers.IO) {
                                repository.syncSsoUser(googleSync("auth-$round", emailVerified = event >= FIRST_CONFIRMED_EVENT))
                            }
                        }.awaitAll()
                    }
                }

                Then("every sync succeeds, and each sign-in leaves one user, verified") {
                    users.countDocuments() shouldBe ROUNDS.toLong()
                    users.countDocuments(eq("emailVerified", true)) shouldBe ROUNDS.toLong()
                }
            }
        }

        Given("a user stored with a name, a picture, a username, a phone and an address of their own") {
            repository.syncSsoUser(googleSync("auth-own", emailVerified = true))
            users.updateOne(
                eq("authUserId", "auth-own"),
                combine(
                    set("firstName", "Janet"), set("lastName", "Smith"), set("profilePicture", "https://example.com/own.png"),
                    set("username", "janes-pick"), set("phoneNumber", "123"), set("address", "1 Main St"),
                ),
            )

            When("a later event, older and not confirmed, brings the provider's name and picture again") {
                val stored = repository.syncSsoUser(googleSync("auth-own", emailVerified = false))

                Then("everything the user chose stays, verified included") {
                    stored.firstName shouldBe "Janet"
                    stored.lastName shouldBe "Smith"
                    stored.picture shouldBe "https://example.com/own.png"
                    stored.username shouldBe "janes-pick"
                    stored.phoneNumber shouldBe "123"
                    stored.address shouldBe "1 Main St"
                    users.countDocuments(and(eq("authUserId", "auth-own"), eq("emailVerified", true))) shouldBe 1L
                }
            }
        }

        Given("a user stored without a name or a picture") {
            repository.syncSsoUser(
                googleSync("auth-bare", emailVerified = true).copy(firstNameIfNone = null, lastNameIfNone = null, pictureIfNone = null),
            )

            When("an event brings the provider's") {
                val stored = repository.syncSsoUser(googleSync("auth-bare", emailVerified = true))

                Then("they fill the gap") {
                    stored.firstName shouldBe "Jane"
                    stored.lastName shouldBe "Doe"
                    stored.picture shouldBe "https://example.com/auth-bare.png"
                }
            }
        }

        Given("a user who has only a first name") {
            repository.syncSsoUser(googleSync("auth-first", emailVerified = true).copy(firstNameIfNone = "Prince", lastNameIfNone = null))

            When("an event brings the provider's first and last names") {
                val stored = repository.syncSsoUser(googleSync("auth-first", emailVerified = true))

                Then("the two names are not mixed") {
                    stored.firstName shouldBe "Prince"
                    stored.lastName shouldBe null
                }
            }
        }

        Given("a provider's name that starts with a dollar, like a MongoDB field path") {
            When("it is stored for a new user") {
                val stored = repository.syncSsoUser(googleSync("auth-dollar", emailVerified = true).copy(firstNameIfNone = "\$email"))

                Then("it is kept as it is, not replaced by the field it names") {
                    stored.firstName shouldBe "\$email"
                }
            }
        }

        Given("a user stored for an auth account") {
            repository.syncSsoUser(googleSync("auth-taken", emailVerified = false))

            When("another document is stored for the same account, with another email and username") {
                val failure = shouldThrow<MongoWriteException> {
                    users.insertOne(
                        Document("authUserId", "auth-taken").append("email", "other@example.com").append("username", "other"),
                    )
                }

                Then("the unique index on the auth id refuses it") {
                    failure.message shouldContain USER_AUTH_ID_INDEX
                }
            }
        }
    }
}
