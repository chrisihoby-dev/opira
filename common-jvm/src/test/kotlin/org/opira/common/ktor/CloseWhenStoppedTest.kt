package org.opira.common.ktor

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.ktor.server.testing.testApplication
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val LAST_WRITE_MS = 100L

class CloseWhenStoppedTest : BehaviorSpec({

    Given("an application with a resource, and a worker that writes to it a last time when it is cancelled") {
        val events = CopyOnWriteArrayList<String>()

        When("the application stops") {
            testApplication {
                application {
                    closeWhenStopped { events += "closed" }
                    launch(start = CoroutineStart.UNDISPATCHED) {
                        try {
                            awaitCancellation()
                        } finally {
                            withContext(NonCancellable) { delay(LAST_WRITE_MS) }
                            events += "last write"
                        }
                    }
                }
                startApplication()
                events += "running"
            }

            Then("the resource is closed once, after the worker has ended") {
                events shouldContainExactly listOf("running", "last write", "closed")
            }
        }
    }
})
