package org.opira.common.adapters.outbound.user.dtos

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.opira.common.module.searchApiJsonConfig
import org.opira.common.email
import org.opira.user.domain.core.UserNotificationSettings

private val FULL_USER = UserDto(
    createdAt = "2026-01-01",
    email = "alice@example.org",
    emailVerified = true,
    firstName = "Alice",
    lastIp = "10.0.0.1",
    lastLogin = "2026-03-01",
    name = "Liddell",
    username = "alice",
    picture = "https://img/a.png",
    updatedAt = "2026-03-02",
    userId = "u1",
    roles = listOf("admin"),
    phoneNumber = "+33123456789",
    address = "1 Rue X",
)

private fun roundTrip(value: ApiSingleResponse): ApiSingleResponse {
    val json = searchApiJsonConfig.encodeToString(ApiSingleResponse.serializer(), value)
    return searchApiJsonConfig.decodeFromString(ApiSingleResponse.serializer(), json)
}

class UserDtoMappersTest : BehaviorSpec({

    Given("a full user DTO") {
        When("it is turned into a public profile") {
            val profile = FULL_USER.toSafePublicProfile()

            Then("private fields are removed and the public ones are kept") {
                profile.email shouldBe null
                profile.phoneNumber shouldBe null
                profile.address shouldBe null
                profile.lastIp shouldBe null
                profile.roles shouldBe emptyList()
                profile.username shouldBe "alice"
                profile.userId shouldBe "u1"
                profile.name shouldBe "Liddell"
                profile.picture shouldBe "https://img/a.png"
            }
        }

        When("it is turned into a domain user") {
            val user = FULL_USER.toUser()

            Then("every field is carried over") {
                user.createdAt shouldBe "2026-01-01"
                user.email shouldBe email("alice@example.org")
                user.emailVerified shouldBe true
                user.firstName shouldBe "Alice"
                user.lastIp shouldBe "10.0.0.1"
                user.lastLogin shouldBe "2026-03-01"
                user.name shouldBe "Liddell"
                user.updatedAt shouldBe "2026-03-02"
                user.roles shouldBe listOf("admin")
            }
        }

        When("a user is turned into a domain entity") {
            val entity = FULL_USER.toUserEntity().shouldNotBeNull()

            Then("the last name comes from the name") {
                entity.email shouldBe email("alice@example.org")
                entity.lastName shouldBe "Liddell"
                entity.roles shouldBe listOf("admin")
                entity.picture shouldBe "https://img/a.png"
            }
        }

        When("a user without an e-mail is turned into a domain entity") {
            Then("there is none: an entity always has an e-mail") {
                FULL_USER.copy(email = null).toUserEntity().shouldBeNull()
            }
        }
    }

    Given("notification settings") {
        val settings = UserNotificationSettings(
            userId = "u1", fcmToken = "tok", isPushEnabled = false, platform = "ios", lastUpdated = 7L, clearToken = true,
        )

        When("they go to the transport DTO and back") {
            val back = settings.toDto().toDomain()

            Then("nothing is lost") {
                back shouldBe settings
            }
        }
    }

    Given("every shape the backend can answer with") {
        When("each one is written and read back through the polymorphic serializer") {
            val error = roundTrip(ApiError(400, listOf("bad")))
            val fieldError = roundTrip(ApiFieldError(422, listOf("invalid"), mapOf("email" to listOf("format"))))
            val success = roundTrip(ApiSuccess("done"))
            val signup = roundTrip(ApiSignupSuccess("created", emailConfirmationRequired = false))
            val user = roundTrip(FULL_USER)

            Then("the same variant comes back with its content") {
                error shouldBe ApiError(400, listOf("bad"))
                fieldError shouldBe ApiFieldError(422, listOf("invalid"), mapOf("email" to listOf("format")))
                success shouldBe ApiSuccess("done")
                signup shouldBe ApiSignupSuccess("created", emailConfirmationRequired = false)
                user.shouldBeInstanceOf<UserDto>().userId shouldBe "u1"
            }
        }
    }
})
