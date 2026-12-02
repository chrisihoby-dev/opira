package org.opira.user.application.usecase.auth

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.opira.user.application.ports.outbound.auth.TokenHasher
import org.opira.user.application.ports.outbound.auth.TokenRevoker
import org.opira.user.domain.core.RevokeTokenCommand
import org.opira.user.domain.core.RevokeTokenError
import org.opira.user.domain.core.RevokeTokenSuccess

private const val TEST_TOKEN = "sample.jwt.token"
private const val TEST_USER_ID = "user-123"
private const val TEST_EXPIRATION = 1726763600L
private const val INVALID_EXPIRATION = 0L

class RevokeTokenUseCaseTest : BehaviorSpec({

    val fakeHasher = TokenHasher { "hashed-$it" }

    Given("a valid RevokeTokenCommand") {
        var revokedTokenHash: String? = null
        var revokedUserId: String? = null
        var revokedExp: Long? = null

        val fakeRevoker = TokenRevoker { hash, userId, exp ->
            revokedTokenHash = hash
            revokedUserId = userId
            revokedExp = exp
        }

        val command = RevokeTokenCommand(
            token = TEST_TOKEN,
            userId = TEST_USER_ID,
            expiresAtEpochSeconds = TEST_EXPIRATION
        )

        When("revokeToken is invoked") {
            val response = revokeToken(
                tokenRevoker = fakeRevoker,
                tokenHasher = fakeHasher,
                command = command
            )

            Then("it should return RevokeTokenSuccess") {
                response.shouldBeInstanceOf<RevokeTokenSuccess>()
                response.message shouldBe "Token revoked successfully"
            }

            Then("it should persist the hashed token and metadata") {
                revokedTokenHash shouldBe "hashed-$TEST_TOKEN"
                revokedUserId shouldBe TEST_USER_ID
                revokedExp shouldBe TEST_EXPIRATION
            }
        }
    }

    Given("a RevokeTokenCommand with a blank token") {
        var revokerCalled = false
        val fakeRevoker = TokenRevoker { _, _, _ -> revokerCalled = true }

        val command = RevokeTokenCommand(
            token = "   ",
            userId = TEST_USER_ID,
            expiresAtEpochSeconds = TEST_EXPIRATION
        )

        When("revokeToken is invoked") {
            val response = revokeToken(
                tokenRevoker = fakeRevoker,
                tokenHasher = fakeHasher,
                command = command
            )

            Then("it should return RevokeTokenError and not call the revoker") {
                response.shouldBeInstanceOf<RevokeTokenError>()
                response.errors shouldBe listOf("Token cannot be blank")
                revokerCalled shouldBe false
            }
        }
    }

    Given("a RevokeTokenCommand with a blank userId") {
        var revokerCalled = false
        val fakeRevoker = TokenRevoker { _, _, _ -> revokerCalled = true }

        val command = RevokeTokenCommand(
            token = TEST_TOKEN,
            userId = "",
            expiresAtEpochSeconds = TEST_EXPIRATION
        )

        When("revokeToken is invoked") {
            val response = revokeToken(
                tokenRevoker = fakeRevoker,
                tokenHasher = fakeHasher,
                command = command
            )

            Then("it should return RevokeTokenError and not call the revoker") {
                response.shouldBeInstanceOf<RevokeTokenError>()
                response.errors shouldBe listOf("User ID cannot be blank")
                revokerCalled shouldBe false
            }
        }
    }

    Given("a RevokeTokenCommand with an invalid expiration timestamp") {
        var revokerCalled = false
        val fakeRevoker = TokenRevoker { _, _, _ -> revokerCalled = true }

        val command = RevokeTokenCommand(
            token = TEST_TOKEN,
            userId = TEST_USER_ID,
            expiresAtEpochSeconds = INVALID_EXPIRATION
        )

        When("revokeToken is invoked") {
            val response = revokeToken(
                tokenRevoker = fakeRevoker,
                tokenHasher = fakeHasher,
                command = command
            )

            Then("it should return RevokeTokenError and not call the revoker") {
                response.shouldBeInstanceOf<RevokeTokenError>()
                response.errors shouldBe listOf("Invalid expiration timestamp")
                revokerCalled shouldBe false
            }
        }
    }
})
