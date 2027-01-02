package org.opira.user.domain.core

import arrow.core.raise.accumulate
import arrow.core.raise.either
import arrow.core.raise.ExperimentalRaiseAccumulateApi
import io.kotest.assertions.arrow.core.shouldBeLeft
import io.kotest.assertions.arrow.core.shouldBeRight
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.shouldBe
import org.opira.user.domain.core.UserEntity.Companion.validate

private const val EXPECTED_VALIDATION_ERRORS_COUNT = 7

@OptIn(ExperimentalRaiseAccumulateApi::class)
class UserEntityTest : BehaviorSpec({
    Given("a UserEntity companion object") {
        When("validating StandardUpdateUserCommand with all fields filled correctly") {
            val data = StandardUpdateUserCommand(
                username = "johndoe",
                email = "john@example.com",
                userId = "123",
                lastName = "Doe",
                firstName = "John",
                phoneNumber = "123456789",
                address = "123 Main St"
            )
            val result = either {
                accumulate {
                    validate(data, UserValidationConfig())
                }
            }
            Then("it should return a valid UserEntity") {
                result.onRight {
                    it.username shouldBe "johndoe"
                    it.email shouldBe email("john@example.com")
                    it.userId shouldBe "123"
                    it.lastName shouldBe "Doe"
                    it.firstName shouldBe "John"
                    it.phoneNumber shouldBe "123456789"
                    it.address shouldBe "123 Main St"
                }
                result.shouldBeRight()
            }
        }

        When("validating StandardUpdateUserCommand with all fields missing and config enabled") {
            val data = StandardUpdateUserCommand(
                username = "",
                email = "invalid-email",
                userId = null,
                lastName = null,
                firstName = null,
                phoneNumber = null,
                address = null
            )
            val result = either {
                accumulate {
                    validate(data, UserValidationConfig())
                }
            }
            Then("it should return all validation errors") {
                result.shouldBeLeft()
                result.onLeft { errors ->
                    errors.size shouldBe EXPECTED_VALIDATION_ERRORS_COUNT
                }
            }
        }

        When("validating StandardUpdateUserCommand with fields missing but config disabled") {
            val data = StandardUpdateUserCommand(
                username = "",
                email = "invalid-email",
                userId = null,
                lastName = null,
                firstName = null,
                phoneNumber = null,
                address = null
            )
            val config = UserValidationConfig(
                validateUsername = false,
                validateEmail = false,
                validateUserId = false,
                validateLastName = false,
                validateFirstName = false,
                validatePhoneNumber = false,
                validateAddress = false
            )
            val result = either {
                accumulate {
                    validate(data, config)
                }
            }
            Then("it should return a UserEntity even with invalid fields") {
                result.shouldBeRight()
            }
        }

        When("validating StandardUpdateUserCommand without an email, while its form is not checked") {
            val result = either {
                accumulate {
                    validate(StandardUpdateUserCommand(email = " "), UserValidationConfig(validateEmail = false))
                }
            }
            Then("the email is still an error: there is no user without one") {
                result.shouldBeLeft().map { (val source) -> source } shouldContain UserFieldErrorSource.EMAIL
            }
        }

        When("validating StandardSignupCommand with valid email and username") {
            val data = StandardSignupCommand(
                username = "validuser",
                email = "valid@example.com",
                password = "secret"
            )
            val result = either {
                accumulate {
                    validate(data)
                }
            }
            Then("it should return a valid UserEntity") {
                result.shouldBeRight()
                result.onRight {
                    it.username shouldBe "validuser"
                    it.email shouldBe email("valid@example.com")
                }
            }
        }

        When("validating StandardSignupCommand with invalid email format") {
            val data = StandardSignupCommand(
                username = "validuser",
                email = "invalid-email",
                password = "secret"
            )
            val result = either {
                accumulate {
                    validate(data)
                }
            }
            Then("it should return a validation error") {
                result.shouldBeLeft()
            }
        }
    }
})
