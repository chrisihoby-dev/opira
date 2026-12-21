package org.opira.architecture

import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.verify.assertTrue
import org.junit.jupiter.api.Test

class CodeHygieneTest {

    /**
     * Detekt's `UnusedImport` checks the same thing, context parameters included, and fails the build first. This rule
     * stays because a reader can break it without Detekt: the site's exercise 3 runs only the architecture tests and
     * expects it to fail. An import is used when its simple name (or alias) appears anywhere outside the import lines;
     * imports of operator-convention functions are skipped, since the compiler uses them implicitly (`by remember`
     * needs `getValue` and `setValue`).
     */
    @Test
    fun `no unused imports`() {
        val implicitlyUsedOperators = setOf(
            "getValue", "setValue", "provideDelegate", "invoke", "get", "set", "contains", "iterator", "next",
            "hasNext", "compareTo", "plus", "minus", "times", "div", "rem", "rangeTo", "rangeUntil", "unaryMinus",
            "unaryPlus", "not", "inc", "dec", "equals", "component1", "component2", "component3", "component4",
            "component5",
        )

        Konsist
            .scopeFromProject()
            .files
            .filterNot { it.path.replace('\\', '/').contains("/build/") }
            .assertTrue { file ->
                val body = file.text.lineSequence()
                    .filterNot { it.trimStart().startsWith("import ") }
                    .joinToString("\n")
                file.imports
                    .filterNot { it.isWildcard }
                    .map { it.alias?.name ?: it.name.substringAfterLast('.') }
                    .filterNot { it in implicitlyUsedOperators }
                    .all { name -> Regex("\\b${Regex.escape(name)}\\b").containsMatchIn(body) }
            }
    }
}
