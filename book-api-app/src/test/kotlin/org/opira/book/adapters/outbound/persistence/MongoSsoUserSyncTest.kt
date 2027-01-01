package org.opira.book.adapters.outbound.persistence

import com.mongodb.MongoException
import com.mongodb.MongoWriteException
import com.mongodb.client.model.Filters.and
import com.mongodb.client.model.Filters.eq
import com.mongodb.client.model.Filters.regex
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import org.bson.Document
import org.opira.book.email
import org.opira.bookapi.application.adapters.outbound.persistence.MongoUserCommandRepository
import org.opira.bookapi.infrastructure.config.createMongoDatabase
import org.opira.bookapi.infrastructure.db.migrations.USER_AUTH_ID_INDEX
import org.opira.user.domain.core.SsoUserSync
import org.testcontainers.containers.GenericContainer
import org.testcontainers.utility.DockerImageName

private const val MONGO_PORT = 27017
private const val ROUNDS = 20

// With one attempt less, about one sign-in in six loses an event, so that this many always shows it.
private const val TAKEN_NAME_ROUNDS = 60

// One Google sign-in sends about 8 events at once; the auth server confirms the email in its sixth write
// (supabase/auth v2.198.0), so the first five events still say "not confirmed".
private const val EVENTS_PER_SIGN_IN = 8
private const val FIRST_CONFIRMED_EVENT = 5

private fun googleSync(userId: String, emailVerified: Boolean, email: String = "$userId@example.com") = SsoUserSync(
    userId = userId,
    email = email(email),
    emailVerified = emailVerified,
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

        /** All the events of one new sign-in, sent at the same moment as the auth server's trigger does. */
        suspend fun signIn(userId: String, email: String = "$userId@example.com") = coroutineScope {
            List(EVENTS_PER_SIGN_IN) { event ->
                async(Dispatchers.IO) {
                    repository.syncSsoUser(googleSync(userId, emailVerified = event >= FIRST_CONFIRMED_EVENT, email = email))
                }
            }.awaitAll()
        }

        suspend fun usernameOf(userId: String) = users.find(eq("authUserId", userId)).first().getString("username")

        afterEach { repository.deleteAll() }

        Given("the events of one new Google sign-in, synced all at once") {
            When("that happens $ROUNDS times, for a new user each time") {
                repeat(ROUNDS) { round -> signIn("auth-$round") }

                Then("every sync succeeds, and each sign-in leaves one user, verified, named after the email") {
                    users.countDocuments() shouldBe ROUNDS.toLong()
                    users.countDocuments(eq("emailVerified", true)) shouldBe ROUNDS.toLong()
                    users.find().toList().forEach { it.getString("username") shouldBe it.getString("authUserId") }
                }
            }
        }

        Given("new Google users whose username is already another user's") {
            When("the events of each sign-in are synced all at once, $TAKEN_NAME_ROUNDS times") {
                repeat(TAKEN_NAME_ROUNDS) { round ->
                    repository.syncSsoUser(googleSync("first-$round", emailVerified = true, email = "alex$round@company.example"))
                    signIn("%04d-second".format(round), email = "alex$round@mail.example")
                }

                Then("no event is lost: each has a profile, verified, whose username ends with the start of their id") {
                    users.countDocuments(regex("authUserId", "second")) shouldBe TAKEN_NAME_ROUNDS.toLong()
                    repeat(TAKEN_NAME_ROUNDS) { round ->
                        usernameOf("%04d-second".format(round)) shouldBe "alex$round-%04d-sec".format(round)
                        usernameOf("first-$round") shouldBe "alex$round"
                    }
                    users.countDocuments(eq("emailVerified", true)) shouldBe 2L * TAKEN_NAME_ROUNDS
                }
            }
        }

        Given("a user stored under the second username, once the plain one is free again") {
            repository.syncSsoUser(googleSync("first", emailVerified = true, email = "alex@company.example"))
            repository.syncSsoUser(googleSync("second", emailVerified = true, email = "alex@mail.example"))
            users.deleteOne(eq("authUserId", "first"))

            When("they sign in again") {
                signIn("second", email = "alex@mail.example")

                Then("their username does not change") {
                    usernameOf("second") shouldBe "alex-second"
                }
            }
        }

        Given("a new Google user whose email is already another user's") {
            repository.syncSsoUser(googleSync("first", emailVerified = true, email = "alex@company.example"))
            val before = users.find().toList()

            When("an event is synced") {
                val failure = shouldThrow<MongoException> {
                    repository.syncSsoUser(googleSync("second", emailVerified = true, email = "alex@company.example"))
                }

                Then("it is refused, and nothing changes") {
                    failure.message shouldContain "email_1"
                    users.find().toList() shouldBe before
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
