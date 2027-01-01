package org.opira.user.application.usecase.auth

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import org.opira.user.application.ports.outbound.auth.AuthAccountsFetcher
import org.opira.user.application.ports.outbound.auth.EmailConflictsSaver
import org.opira.user.application.ports.outbound.auth.EmailVerificationMarker
import org.opira.user.application.ports.outbound.auth.SsoUserSyncer
import org.opira.user.application.ports.outbound.auth.StoredUsersFetcher
import org.opira.user.domain.core.AuthAccount
import org.opira.user.domain.core.EmailConflict
import org.opira.user.domain.core.ProfilesRepaired
import org.opira.user.domain.core.RepairProfilesError
import org.opira.user.domain.core.RepairProfilesResponse
import org.opira.user.domain.core.SsoUserSync
import org.opira.user.domain.core.User
import org.opira.user.domain.core.email
import org.opira.user.domain.core.toUserEntity

private val NOW = Instant.parse("2026-12-31T12:00:00Z")

private val googleAccount = AuthAccount(
    userId = "google-1",
    email = email("alex@mail.example"),
    fromProvider = true,
    emailVerified = true,
    firstName = "Alex",
    updatedAt = NOW - 1.hours,
)
private val googleUser = User(
    userId = "google-1", email = email("alex@mail.example"), emailVerified = true, username = "alex", roles = listOf("user"),
)
private val emailAccount = AuthAccount(
    userId = "email-1", email = email("reader@example.com"), fromProvider = false, emailVerified = true, updatedAt = NOW - 1.hours,
)

private val googleEntity = requireNotNull(googleUser.toUserEntity())

/** The stored users and conflicts, in memory, with what a repair writes to them. */
private class Store(private val users: List<User>, private val syncFails: Boolean = false) {
    val synced = mutableListOf<SsoUserSync>()
    val confirmed = mutableListOf<String>()
    var conflicts = emptyList<EmailConflict>()

    suspend fun repair(vararg accounts: AuthAccount, fetchAccounts: AuthAccountsFetcher = AuthAccountsFetcher { accounts.toList() }) =
        repairProfiles(
            fetchAccounts = fetchAccounts,
            fetchStoredUsers = StoredUsersFetcher { ids, emails -> users.filter { (val userId, val email) -> userId in ids || email in emails } },
            syncSsoUser = SsoUserSyncer { sync ->
                if (syncFails) error("database unreachable")
                synced += sync
                googleEntity
            },
            markEmailVerified = EmailVerificationMarker { userId ->
                confirmed += userId
                googleEntity
            },
            saveConflicts = EmailConflictsSaver { found ->
                conflicts = found
                found
            },
            now = NOW,
        )
}

private fun repaired(count: Int): RepairProfilesResponse = ProfilesRepaired(repaired = count, failed = 0, conflicts = emptyList())

class RepairProfilesTest : BehaviorSpec({
    Given("a Google account whose user is not stored") {
        val store = Store(users = emptyList())

        When("the profiles are repaired") {
            val response = store.repair(googleAccount)

            Then("the user is stored, from what the account holds") {
                response shouldBe repaired(1)
                store.synced shouldContainExactly listOf(
                    SsoUserSync(userId = "google-1", email = email("alex@mail.example"), emailVerified = true, firstNameIfNone = "Alex"),
                )
            }
        }
    }

    Given("a Google user who is stored, but not in step with their account") {
        mapOf(
            "the email" to (googleAccount to googleUser.copy(email = email("before@mail.example"))),
            "the confirmation of the email" to (googleAccount to googleUser.copy(emailVerified = false)),
            "the roles" to (googleAccount.copy(roles = listOf("user", "admin")) to googleUser),
        ).forEach { (what, pair) ->
            val (account, user) = pair

            When("$what differs") {
                val store = Store(listOf(user))
                val response = store.repair(account)

                Then("the user is brought up to date") {
                    response shouldBe repaired(1)
                    store.synced.map { it.userId } shouldContainExactly listOf("google-1")
                }
            }
        }
    }

    Given("a user who is in step with their account") {
        mapOf(
            "nothing differs" to (googleAccount to googleUser),
            "the roles are in another order" to
                (googleAccount.copy(roles = listOf("admin", "user")) to googleUser.copy(roles = listOf("user", "admin"))),
            "the user is verified here, and not on the auth server" to (googleAccount.copy(emailVerified = false) to googleUser),
            "the user chose another name and username" to (googleAccount to googleUser.copy(firstName = "Sacha", username = "my-pick")),
            "the account was made by email, and its confirmation is recorded" to
                (emailAccount to User(userId = "email-1", email = email("reader@example.com"), emailVerified = true)),
            "the account was made by email, and is not confirmed" to
                (emailAccount.copy(emailVerified = false) to User(userId = "email-1", email = email("reader@example.com"))),
        ).forEach { (case, pair) ->
            val (account, user) = pair

            When(case) {
                val store = Store(listOf(user))
                val response = store.repair(account)

                Then("nothing is written") {
                    (val synced, val confirmed) = store
                    response shouldBe repaired(0)
                    synced.shouldBeEmpty()
                    confirmed.shouldBeEmpty()
                }
            }
        }
    }

    Given("accounts made by email") {
        When("the confirmation of one is not recorded") {
            val store = Store(listOf(User(userId = "email-1", email = email("reader@example.com"), emailVerified = false)))
            val response = store.repair(emailAccount)

            Then("it is recorded, and nothing else changes") {
                (val synced, val confirmed) = store
                response shouldBe repaired(1)
                confirmed shouldContainExactly listOf("email-1")
                synced.shouldBeEmpty()
            }
        }

        When("one has no stored user, such as the scraper's") {
            val store = Store(users = emptyList())
            val response = store.repair(emailAccount)

            Then("it is left alone") {
                (val synced, val confirmed) = store
                response shouldBe repaired(0)
                confirmed.shouldBeEmpty()
                synced.shouldBeEmpty()
            }
        }
    }

    Given("a Google account that has just changed") {
        When("its user is not stored yet") {
            val store = Store(users = emptyList())
            val response = store.repair(googleAccount.copy(updatedAt = NOW - 30.seconds))

            Then("it is left to its own event until the next repair") {
                response shouldBe repaired(0)
                store.synced.shouldBeEmpty()
            }
        }
    }

    Given("a Google account whose email is on the profile of another user") {
        val holder = User(userId = "other-1", email = email("alex@mail.example"), emailVerified = true, username = "alex")
        val conflict = EmailConflict(
            userId = "google-1",
            email = email("alex@mail.example"),
            heldByUserId = "other-1",
            heldByUsername = "alex",
            holderHasAccount = false,
            since = NOW,
        )

        listOf("an hour ago" to NOW - 1.hours, "just now" to NOW).forEach { (moment, changedAt) ->
            When("the account changed $moment") {
                val store = Store(listOf(holder))
                val response = store.repair(googleAccount.copy(updatedAt = changedAt))

                Then("nothing is repaired, and the conflict is stored for a person to decide") {
                    (val synced, val conflicts) = store
                    response shouldBe ProfilesRepaired(repaired = 0, failed = 0, conflicts = listOf(conflict))
                    conflicts shouldContainExactly listOf(conflict)
                    synced.shouldBeEmpty()
                }
            }
        }

        When("the user is stored too, because the two emails once differed by their capitals") {
            listOf(listOf(googleUser, holder), listOf(holder, googleUser)).forEach { users ->
                val response = Store(users).repair(googleAccount)

                Then("the conflict is found with ${users.first().userId} read first") {
                    response shouldBe ProfilesRepaired(repaired = 0, failed = 0, conflicts = listOf(conflict))
                }
            }
        }

        When("that other user still has an account") {
            val otherAccount = emailAccount.copy(userId = "other-1", email = email("sam@mail.example"))
            val response = Store(listOf(holder)).repair(googleAccount, otherAccount)

            Then("the conflict says so") {
                response shouldBe ProfilesRepaired(repaired = 0, failed = 0, conflicts = listOf(conflict.copy(holderHasAccount = true)))
            }
        }
    }

    Given("a repair that meets a failure") {
        When("a user cannot be saved") {
            val response = Store(users = emptyList(), syncFails = true).repair(googleAccount)

            Then("it is counted, to be tried again") {
                response shouldBe ProfilesRepaired(repaired = 0, failed = 1, conflicts = emptyList())
            }
        }

        When("the auth server does not answer") {
            val store = Store(listOf(googleUser))
            val response = store.repair(fetchAccounts = { error("http://auth.internal is unreachable") })

            Then("it says so, without the cause, and writes nothing") {
                response.shouldBeInstanceOf<RepairProfilesError>()
                response.message shouldBe "The profiles could not be compared with the accounts. Try again later."
                store.synced.shouldBeEmpty()
            }
        }

        When("the application stops") {
            Then("the cancellation goes through") {
                shouldThrow<CancellationException> {
                    Store(users = emptyList()).repair(fetchAccounts = { throw CancellationException("stopping") })
                }
            }
        }
    }
})
