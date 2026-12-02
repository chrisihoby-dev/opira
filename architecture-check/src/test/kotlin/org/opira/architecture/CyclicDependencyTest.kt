package org.opira.architecture

import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.architecture.KoArchitectureCreator.assertArchitecture
import com.lemonappdev.konsist.api.architecture.Layer
import org.junit.jupiter.api.Test

class CyclicDependencyTest {

    // The two domain modules are independent: books and users never depend on each other, so each can change
    // alone. The layer checks live in HexagonalArchitectureTest.

    @Test
    fun `no cyclic dependencies at module level - domain modules do not depend on each other`() {
        val domainScope = Konsist.scopeFromProduction("book-core-domain") +
                Konsist.scopeFromProduction("user-core-domain")

        domainScope.assertArchitecture {
            val bookDomain = Layer("Book Domain", "org.opira.book..")
            val userDomain = Layer("User Domain", "org.opira.user..")

            bookDomain.doesNotDependOn(userDomain)
            userDomain.doesNotDependOn(bookDomain)
        }
    }
}
