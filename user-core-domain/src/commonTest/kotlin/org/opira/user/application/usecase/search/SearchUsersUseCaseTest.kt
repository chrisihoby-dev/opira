package org.opira.user.application.usecase.search

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.opira.user.application.ports.outbound.search.UserSearcher
import org.opira.user.domain.core.User
import org.opira.user.domain.core.UserSearchError
import org.opira.user.domain.core.UsersResult
import org.opira.user.domain.core.email

class SearchUsersUseCaseTest : BehaviorSpec({

    Given("a SearchUsersUseCase") {

        When("the searcher returns a successful UsersResult") {
            val expectedResult = UsersResult(
                users = listOf(User(username = "testuser", email = email("test@example.com"))),
                currentPage = 0,
                pageSize = 10,
                totalCount = 1,
                totalPages = 1,
                hasNext = false,
                hasPrevious = false
            )

            val mockSearcher = UserSearcher { _, _, _ -> expectedResult }
            val useCase = SearchUsersUseCase(mockSearcher)

            val result = useCase.execute("test")

            Then("it should return the UsersResult") {
                result.shouldBeInstanceOf<UsersResult>()
                result shouldBe expectedResult
            }
        }

        When("the searcher returns a UserSearchError") {
            val expectedError = UserSearchError("Infra error", "Connection refused")

            val mockSearcher = UserSearcher { _, _, _ -> expectedError }
            val useCase = SearchUsersUseCase(mockSearcher)

            val result = useCase.execute("error")

            Then("it should return the UserSearchError") {
                result.shouldBeInstanceOf<UserSearchError>()
                result shouldBe expectedError
            }
        }

        When("the searcher throws an Exception") {
            val mockSearcher = UserSearcher { _, _, _ -> error("Timed out on server mongo:27017") }
            val useCase = SearchUsersUseCase(mockSearcher)

            val result = useCase.execute("crash")

            Then("it should catch the exception and return a UserSearchError that does not repeat it") {
                result.shouldBeInstanceOf<UserSearchError>()
                result.message shouldBe "An unexpected error occurred while searching for users"
                result.cause shouldBe null
            }
        }

        When("called with default pagination parameters") {
            var capturedPage = -1
            var capturedPageSize = -1

            val mockSearcher = UserSearcher { _, page, pageSize ->
                capturedPage = page
                capturedPageSize = pageSize
                UsersResult(emptyList(), page, pageSize, 0, 0, false, false)
            }
            val useCase = SearchUsersUseCase(mockSearcher)

            useCase.execute("default")

            Then("it should pass page 0 and pageSize 10 to the searcher") {
                capturedPage shouldBe 0
                capturedPageSize shouldBe 10
            }
        }
    }
})
