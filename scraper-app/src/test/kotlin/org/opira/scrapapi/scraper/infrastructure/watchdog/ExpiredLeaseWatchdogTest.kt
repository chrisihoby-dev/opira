package org.opira.scrapapi.scraper.infrastructure.watchdog

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.opira.book.application.ports.inbound.collection.ReconcileOrphanedSessionsUseCase
import org.opira.book.application.ports.inbound.collection.ReconciliationSummary

private const val TEST_WATCHDOG_INTERVAL_MS = 25L
private const val EXPECTED_INVOCATIONS_AFTER_RECOVERY = 2

class ExpiredLeaseWatchdogTest : BehaviorSpec({

    Given("a configured ExpiredLeaseWatchdog") {
        When("the watchdog runs periodically") {
            val scope = CoroutineScope(Dispatchers.Default)
            val invokedWithReasons = mutableListOf<String>()
            val callSignaled = CompletableDeferred<Unit>()

            val fakeUseCase = ReconcileOrphanedSessionsUseCase { reason ->
                invokedWithReasons.add(reason)
                callSignaled.complete(Unit)
                ReconciliationSummary(totalReconciled = 1, pausedCount = 1, failedCount = 0)
            }

            val job = scope.launchExpiredLeaseWatchdog(
                reconcileUseCase = fakeUseCase,
                interval = TEST_WATCHDOG_INTERVAL_MS.milliseconds
            )

            callSignaled.await()
            scope.cancel()
            job.join()

            Then("it invokes the reconciliation use case with the heartbeat timeout reason") {
                invokedWithReasons.firstOrNull() shouldBe
                    ReconcileOrphanedSessionsUseCase.HEARTBEAT_TIMEOUT_PAUSE_REASON
                job.isCancelled shouldBe true
            }
        }

        When("reconciliation throws a transient error") {
            val scope = CoroutineScope(Dispatchers.Default)
            var invocationCount = 0
            val secondCallSignaled = CompletableDeferred<Unit>()

            val throwingUseCase = ReconcileOrphanedSessionsUseCase { _ ->
                invocationCount++
                if (invocationCount == 1) {
                    error("Transient database glitch")
                } else {
                    secondCallSignaled.complete(Unit)
                    ReconciliationSummary.EMPTY
                }
            }

            val job = scope.launchExpiredLeaseWatchdog(
                reconcileUseCase = throwingUseCase,
                interval = TEST_WATCHDOG_INTERVAL_MS.milliseconds
            )

            secondCallSignaled.await()
            scope.cancel()
            job.join()

            Then("the watchdog recovers and continues running for subsequent intervals") {
                invocationCount shouldBe EXPECTED_INVOCATIONS_AFTER_RECOVERY
                job.isCancelled shouldBe true
            }
        }
    }
})
