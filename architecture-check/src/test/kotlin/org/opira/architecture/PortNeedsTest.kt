package org.opira.architecture

import com.lemonappdev.konsist.api.Konsist
import kotlin.test.assertEquals
import org.junit.jupiter.api.Test

class PortNeedsTest {

    /**
     * Known cases, fixed step by step: the two collection engines, the profile update and the notifications. Remove a
     * function from this list with the change that fixes it.
     */
    private val stillToFix = setOf(
        "ApiIntegrationQueueProcessor.processApiIntegrationQueue", "ApiIntegrationQueueProcessor.processNextApiBatch",
        "ApiIntegrationQueueProcessor.completeSession", "ApiIntegrationQueueProcessor.pauseIfStillPausable",
        "ApiIntegrationQueueProcessor.executeApiBatchIntegration", "ApiIntegrationQueueProcessor.queueNextPagesAndMark",
        "ApiIntegrationQueueProcessor.fetchSinglePage",
        "StatefulApiIntegrationEngine.startStatefulApiIntegration", "StatefulApiIntegrationEngine.resumeStatefulApiIntegration",
        "StatefulApiIntegrationEngine.takeUpPausedSession", "StatefulApiIntegrationEngine.runApiWorker",
        "ScrapingHarvester.executeHarvesting",
        "ScrapingQueueProcessor.processScrapingQueue", "ScrapingQueueProcessor.processNextBatch",
        "ScrapingQueueProcessor.handleEmptyQueue", "ScrapingQueueProcessor.handleBatchScraping",
        "ScrapingQueueProcessor.pauseAndStop", "ScrapingQueueProcessor.executeScrapingAndIntegration",
        "ScrapingQueueProcessor.scrapeSingleUrl",
        "StatefulScrapingEngine.startStatefulScraping", "StatefulScrapingEngine.resumeStatefulScraping",
        "StatefulScrapingEngine.takeUpPausedSession", "StatefulScrapingEngine.runScrapingWorker",
        "StatefulScrapingEngine.harvestAndProcessQueue", "StatefulScrapingEngine.returnInFlightItemsToQueue",
        "SessionWorker.runLeasedSession",
        "UpdateUser.standardUpdateUser", "UpdateUser.updateUser",
        "UpdateUser.fetchOldUser",
        "NotifyUser.persistNotification", "NotifyUser.deliverNotification",
        "NotifyUser.tryRealtimeDelivery", "NotifyUser.tryPushDelivery",
    )

    @Test
    fun `domain functions receive only the ports they need`() {
        // A signature says what a use case can do. When it receives a whole repository, or a group that is too big, it
        // can do more than its job, and a reader cannot tell which part it uses. Declare the ports it needs, or a group
        // that holds exactly those.
        val surpluses = listOf("book-core-domain", "user-core-domain")
            .flatMap { module -> PortNeeds(Konsist.scopeFromProduction(module)).surpluses() }

        assertEquals("", surpluses.filterNot { it.receiver in stillToFix }.joinToString("\n"), "Functions that receive too much")
        assertEquals(emptySet(), stillToFix - surpluses.map { it.receiver }.toSet(), "Fixed: remove them from the known cases")
    }

    @Test
    fun `the check on ports finds every kind of surplus`() {
        // The rule above reads the calls in the text of the code. The samples hold one fault of each kind, and the
        // correct forms next to them.
        val samples = Konsist.scopeFromDirectory("architecture-check/src/test/kotlin/org/opira/architecture/samples")

        val found = PortNeeds(samples).surpluses().associate { it.receiver.substringAfter('.') to it.neverNeeded }

        assertEquals(
            mapOf(
                "declaresAPortItNeverUses" to setOf("WritePort"),
                "usesPartOfAnInheritingGroup" to setOf("ReadPort"),
                "usesPartOfAHoldingGroup" to setOf("ReadPort"),
                "usesOneFunctionOfTwo" to setOf("FindPort.byName"),
                "passesOnOnlyOnePort" to setOf("RemovePort"),
                "passesOnOneOfTwoUnnamedPorts" to setOf("RemovePort"),
                "receivesAnOptionalPortItNeverUses" to setOf("WritePort"),
                "ReceivesAPortItNeverUses" to setOf("WritePort"),
            ),
            found,
        )
    }
}
