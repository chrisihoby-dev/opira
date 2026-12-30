package org.opira.mobile.presentation

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.opira.common.notifications.NotificationRepository

@OptIn(ExperimentalCoroutinesApi::class)
class NotificationsViewModelTest : BehaviorSpec({
    val dispatcher = StandardTestDispatcher()

    beforeSpec { Dispatchers.setMain(dispatcher) }
    afterSpec { Dispatchers.resetMain() }

    /** A repository whose history requests are answered by hand, with whether the history came. */
    fun repositoryAnswering(answers: List<CompletableDeferred<Boolean>>): NotificationRepository {
        val waiting = answers.iterator()
        return mockk<NotificationRepository>(relaxed = true).also { repository ->
            every { repository.notifications } returns MutableStateFlow(emptyList())
            coEvery { repository.fetchHistory() } coAnswers { waiting.next().await() }
        }
    }

    Given("a notification list that has just been opened") {
        val first = CompletableDeferred<Boolean>()
        val second = CompletableDeferred<Boolean>()
        val repository = repositoryAnswering(listOf(first, second))
        val viewModel = NotificationsViewModel(repository)
        dispatcher.scheduler.advanceUntilIdle()

        Then("it is loading, so an empty list is not called empty yet") {
            viewModel.uiState.value shouldBe NotificationsUiState(isLoading = true)
        }

        When("a refresh is asked meanwhile") {
            viewModel.onIntent(NotificationsIntent.RefreshHistory)
            dispatcher.scheduler.advanceUntilIdle()

            Then("the request on its way is enough") {
                coVerify(exactly = 1) { repository.fetchHistory() }
            }
        }

        When("the history does not come") {
            first.complete(false)
            dispatcher.scheduler.advanceUntilIdle()

            Then("the state says so") {
                viewModel.uiState.value shouldBe NotificationsUiState(failed = true)
            }
        }

        When("the reader tries again and it comes") {
            viewModel.onIntent(NotificationsIntent.RefreshHistory)
            val meanwhile = viewModel.uiState.value
            second.complete(true)
            dispatcher.scheduler.advanceUntilIdle()

            Then("the failure is gone from the first moment") {
                meanwhile shouldBe NotificationsUiState(isLoading = true)
                viewModel.uiState.value shouldBe NotificationsUiState()
            }
        }
    }
})
