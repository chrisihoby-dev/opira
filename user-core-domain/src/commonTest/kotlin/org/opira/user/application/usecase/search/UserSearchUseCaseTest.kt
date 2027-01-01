package org.opira.user.application.usecase.search

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.io.IOException
import org.opira.user.application.ports.outbound.search.UserFinder
import org.opira.user.domain.core.Email
import org.opira.user.domain.core.EmailFound
import org.opira.user.domain.core.EmailNotFound
import org.opira.user.domain.core.IdNotFound
import org.opira.user.domain.core.SearchInfraError
import org.opira.user.domain.core.User
import org.opira.user.domain.core.UsernameFound
import org.opira.user.domain.core.UsernameNotFound
import org.opira.user.domain.core.email

class UserSearchUseCaseTest : BehaviorSpec({
    lateinit var userSearchUseCase: UserSearchUseCase
    lateinit var userFinder: FakeUserFinder

    beforeTest {
        userFinder = FakeUserFinder()
        userSearchUseCase = UserSearchUseCase(userFinder)
    }

    Given("user id") {
        val userId = "12345"
        When("searching ") {
            Then("it should return a value of type user with the same id") {
                userFinder.findUserByIdResult = { User(userId = userId) }
                val response = userSearchUseCase.findUserById(userId)
                response.shouldBeInstanceOf<User> {
                    it.userId shouldBe userId
                }
            }

        }
        When("user id doesn't exist ") {
            Then("it should return a search error") {
                userFinder.findUserByIdResult = { null }
                val response = userSearchUseCase.findUserById(userId)
                response.shouldBeInstanceOf<IdNotFound>()
            }

        }

        When("infra error occured") {
            Then("it should return a search error") {
                userFinder.findUserByIdResult = { throw IOException("infra error") }
                val response = userSearchUseCase.findUserById(userId)
                response.shouldBeInstanceOf<SearchInfraError> {
                    it.error shouldBe "The user search failed. Try again later."
                }
            }

        }


    }

    Given("user email") {
        val typed = "User@Mail"
        When("searching ") {
            Then("it should return a value of type user with the same email") {
                userFinder.findUserByEmailResult = { User(email = it) }
                val response = userSearchUseCase.findUserByEmail(typed)
                response.shouldBeInstanceOf<User> {
                    it.email shouldBe email("user@mail")
                }
            }
            And("email exists") {
                Then("it should return search success") {
                    userFinder.doesEmailExistResult = { true }
                    val response = userSearchUseCase.doesEmailExist(typed)
                    response.shouldBeInstanceOf<EmailFound>()
                }
            }

        }
        When("user email doesn't exist ") {
            Then("it should return a search error") {
                userFinder.findUserByEmailResult = { null }
                val response = userSearchUseCase.findUserByEmail(typed)
                response.shouldBeInstanceOf<EmailNotFound>()
            }
            And("email doesn't exist") {
                Then("it should return true") {
                    userFinder.doesEmailExistResult = { false }
                    val response = userSearchUseCase.doesEmailExist(typed)
                    response.shouldBeInstanceOf<EmailNotFound>()
                }
            }

        }

        When("infra error occured") {
            Then("it should return a search error") {
                userFinder.findUserByEmailResult = { throw IOException("infra error") }
                val response = userSearchUseCase.findUserByEmail(typed)
                response.shouldBeInstanceOf<SearchInfraError> {
                    it.error shouldBe "The user search failed. Try again later."
                }
            }
            And("email doesn't exist") {
                Then("it should return search error") {
                    userFinder.doesEmailExistResult = { throw IOException("infra error") }
                    val response = userSearchUseCase.doesEmailExist(typed)
                    response.shouldBeInstanceOf<SearchInfraError> {
                        it.error shouldBe "The user search failed. Try again later."
                    }
                }
            }

        }


    }

    Given("username") {
        val username = "usexxx"
        When("searching ") {
            Then("it should return a value of type user with the same username") {
                userFinder.findUserByUsernameResult = { User(username = username) }
                val response = userSearchUseCase.findUserByUsername(username)
                response.shouldBeInstanceOf<User> {
                    it.username shouldBe username
                }
            }
            And("username exists") {
                Then("it should return search success") {
                    userFinder.doesUsernameExistResult = { true }
                    val response = userSearchUseCase.doesUsernameExist(username)
                    response.shouldBeInstanceOf<UsernameFound>()
                }
            }

        }
        When("username doesn't exist ") {
            Then("it should return a search error") {
                userFinder.findUserByUsernameResult = { null }
                val response = userSearchUseCase.findUserByUsername(username)
                response.shouldBeInstanceOf<UsernameNotFound>()
            }
            And("username doesn't exist") {
                Then("it should return search error") {
                    userFinder.doesUsernameExistResult = { false }
                    val response = userSearchUseCase.doesUsernameExist(username)
                    response.shouldBeInstanceOf<UsernameNotFound>()
                }
            }

        }

        When("infra error occured") {
            Then("it should return a search error") {
                userFinder.findUserByUsernameResult = { throw IOException("infra error") }
                val response = userSearchUseCase.findUserByUsername(username)
                response.shouldBeInstanceOf<SearchInfraError> {
                    it.error shouldBe "The user search failed. Try again later."
                }
            }
            And("username doesn't exist") {
                Then("it should return search error") {
                    userFinder.doesUsernameExistResult = { throw IOException("infra error") }
                    val response = userSearchUseCase.doesUsernameExist(username)
                    response.shouldBeInstanceOf<SearchInfraError> {
                        it.error shouldBe "The user search failed. Try again later."
                    }
                }
            }

        }


    }


})

class FakeUserFinder : UserFinder {
    var findUserByIdResult: suspend (String) -> User? = { null }
    var findUserByUsernameResult: suspend (String) -> User? = { null }
    var findUserByEmailResult: suspend (Email) -> User? = { null }
    var doesEmailExistResult: suspend (Email) -> Boolean = { false }
    var doesUsernameExistResult: suspend (String) -> Boolean = { false }

    override suspend fun findUserById(id: String): User? = findUserByIdResult(id)
    override suspend fun findUserByUsername(username: String): User? = findUserByUsernameResult(username)
    override suspend fun findUserByEmail(email: Email): User? = findUserByEmailResult(email)
    override suspend fun doesEmailExist(email: Email): Boolean = doesEmailExistResult(email)
    override suspend fun doesUsernameExist(username: String): Boolean = doesUsernameExistResult(username)
}
