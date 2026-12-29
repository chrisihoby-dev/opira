package org.opira.architecture

import com.lemonappdev.konsist.api.Konsist
import kotlin.test.assertEquals
import org.junit.jupiter.api.Test

class PortNeedsTest {

    @Test
    fun `domain functions receive only the ports they need`() {
        // A signature says what a use case can do. When it receives a whole repository, or a group that is too big, it
        // can do more than its job, and a reader cannot tell which part it uses. Declare the ports it needs, or a group
        // that holds exactly those.
        val surpluses = listOf("book-core-domain", "user-core-domain")
            .flatMap { module -> PortNeeds(Konsist.scopeFromProduction(module)).surpluses() }

        assertEquals("", surpluses.joinToString("\n"), "Functions that receive too much")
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
