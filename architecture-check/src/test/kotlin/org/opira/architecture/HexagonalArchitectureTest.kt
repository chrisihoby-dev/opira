package org.opira.architecture

import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.architecture.KoArchitectureCreator.assertArchitecture
import com.lemonappdev.konsist.api.architecture.Layer
import com.lemonappdev.konsist.api.ext.list.withPackage
import com.lemonappdev.konsist.api.verify.assertFalse
import com.lemonappdev.konsist.api.verify.assertTrue
import org.junit.jupiter.api.Test

class HexagonalArchitectureTest {

    // ------------------------------------------------------------------
    // book-core-domain: hexagonal layers must not leak
    // ------------------------------------------------------------------

    @Test
    fun `book-core-domain - domain layer does not depend on application layer`() {
        // Inside a domain module the model is the innermost layer: the use cases and ports may use it, never
        // the reverse.
        Konsist
            .scopeFromProduction("book-core-domain")
            .assertArchitecture {
                val domain = Layer("Domain", "org.opira.book.domain..")
                val application = Layer("Application", "org.opira.book.application..")

                domain.doesNotDependOn(application)
                application.dependsOn(domain)
            }
    }

    // ------------------------------------------------------------------
    // user-core-domain: hexagonal layers must not leak
    // ------------------------------------------------------------------

    @Test
    fun `user-core-domain - domain layer does not depend on application layer`() {
        // Inside a domain module the model is the innermost layer: the use cases and ports may use it, never
        // the reverse.
        Konsist
            .scopeFromProduction("user-core-domain")
            .assertArchitecture {
                val domain = Layer("Domain", "org.opira.user.domain..")
                val application = Layer("Application", "org.opira.user.application..")

                domain.doesNotDependOn(application)
                application.dependsOn(domain)
            }
    }

    // ------------------------------------------------------------------
    // book-api-app: adapters must not leak into domain
    // ------------------------------------------------------------------

    @Test
    fun `book-api-app - domain does not depend on adapters or infrastructure`() {
        // The book API's layers point inward: adapters use the ports and the model, the wiring uses everything, and
        // nothing in the book domain reaches an adapter or the wiring.
        val bookApiScope = Konsist.scopeFromProduction("book-api-app")
        val bookDomainScope = Konsist.scopeFromProduction("book-core-domain")

        (bookDomainScope + bookApiScope).assertArchitecture {
            val domain = Layer("Domain", "org.opira.book.domain..")
            val applicationPorts = Layer("Application Ports", "org.opira.book.application..")
            val adapters = Layer("Adapters", "org.opira.bookapi.application.adapters..")
            val infrastructure = Layer("Infrastructure", "org.opira.bookapi.infrastructure..")
            // The maintenance tools (cleanup, cover backfill, enrichment) run from the command line on the same
            // stores. Nothing in the server depends on them.
            val maintenance = Layer("Maintenance", "org.opira.bookapi.maintenance..")
            // The server's main(): this package only, not the ones below it.
            val entryPoint = Layer("Entry point", "org.opira.bookapi")

            domain.dependsOnNothing()
            applicationPorts.dependsOn(domain)
            adapters.dependsOn(applicationPorts, domain)
            // Infrastructure is the wiring layer (Context.kt); it legitimately depends on adapters and domain.
            infrastructure.dependsOn(adapters, applicationPorts, domain)
            maintenance.dependsOn(adapters, applicationPorts, domain, infrastructure)
            entryPoint.dependsOn(adapters, infrastructure)
        }
    }

    @Test
    fun `book-api-app - adapters do not import infrastructure`() {
        // An adapter never reaches into the wiring that creates it, so it can be built and tested without the DI
        // modules. What it needs from the configuration, it receives.
        Konsist
            .scopeFromProduction("book-api-app")
            .files
            .withPackage("org.opira.bookapi.application.adapters..")
            .assertFalse { file -> file.hasImport { it.name.startsWith("org.opira.bookapi.infrastructure") } }
    }

    @Test
    fun `book-api-app - inbound and outbound adapters do not depend on each other`() {
        // A route never calls a database or HTTP adapter directly. It goes through a use case or a facade over the
        // ports, so the rules in the use case cannot be bypassed.
        // Full package prefix on purpose: the shared wire DTOs live in org.opira.common.adapters.outbound.*
        // and are legitimately used by inbound code. What must not happen is inbound code reaching a concrete
        // outbound adapter (it depends on ports, wired at the composition root), or the reverse. Ktor-typed
        // contracts shared by both sides live in the neutral org.opira.bookapi.application.adapters.websocket.
        val adapters = "org.opira.bookapi.application.adapters"
        val files = Konsist.scopeFromProduction("book-api-app").files

        files
            .withPackage("$adapters.inbound..")
            .assertFalse { file -> file.hasImport { it.name.startsWith("$adapters.outbound") } }
        files
            .withPackage("$adapters.outbound..")
            .assertFalse { file -> file.hasImport { it.name.startsWith("$adapters.inbound") } }
    }

    // ------------------------------------------------------------------
    // scraper-app: adapters must not leak into domain
    // ------------------------------------------------------------------

    @Test
    fun `scraper-app - application layer does not depend on adapters or infrastructure`() {
        // The collection service's layers point inward, as in the book API. The ports rule below is the stricter check.
        val scraperScope = Konsist.scopeFromProduction("scraper-app")
        val bookDomainScope = Konsist.scopeFromProduction("book-core-domain")

        (scraperScope + bookDomainScope).assertArchitecture {
            val domain = Layer("Domain", "org.opira.book.domain..")
            val application = Layer("Application", "org.opira.book.application..")
            val scraperApplication = Layer("Scraper Application", "org.opira.scrapapi.scraper.application..")
            val adapters = Layer("Adapters", "org.opira.scrapapi.scraper.adapters..")
            val infrastructure = Layer("Infrastructure", "org.opira.scrapapi.scraper.infrastructure..")
            // The service's main(): this package only, not the ones below it.
            val entryPoint = Layer("Entry point", "org.opira.scrapapi.scraper")

            domain.dependsOnNothing()
            application.dependsOn(domain)
            // A scraper port may use the book core's inbound types: CollectionTargetCheck checks a CollectionTarget.
            scraperApplication.dependsOn(application, domain)
            adapters.dependsOn(application, scraperApplication, domain)
            // Infrastructure is the wiring layer (Context.kt); it legitimately depends on adapters and application.
            infrastructure.dependsOn(adapters, application, scraperApplication, domain)
            entryPoint.dependsOn(adapters, application, infrastructure)
        }
    }

    @Test
    fun `scraper-app - application ports carry no SDK, adapter or infrastructure types`() {
        // A port belongs to the domain's vocabulary, so its signature uses only domain or plain Kotlin types: no HTML
        // parser, HTTP or database type, nothing from an adapter or the wiring.
        val forbiddenImports = listOf(
            "com.fleeksoft.ksoup",
            "io.ktor",
            "org.jetbrains.exposed",
            "org.opira.scrapapi.scraper.adapters",
            "org.opira.scrapapi.scraper.infrastructure",
        )
        Konsist
            .scopeFromProduction("scraper-app")
            .files
            .withPackage("org.opira.scrapapi.scraper.application..")
            .assertFalse { file -> file.hasImport { import -> forbiddenImports.any { import.name.startsWith(it) } } }
    }

    @Test
    fun `scraper-app - outbound ports in the scraper application layer are functional interfaces`() {
        // Outbound ports are single-method `fun interface`s, so an adapter's method can be bound with `::` and a test
        // can pass a lambda. This rule covers the collection service's own ports. The domain modules have no such
        // rule; their few multi-method ports are deliberate.
        Konsist
            .scopeFromProduction("scraper-app")
            .interfaces()
            .withPackage("org.opira.scrapapi.scraper.application.ports.outbound..")
            .filterNot { it.hasSealedModifier }
            .assertTrue { it.hasFunModifier }
    }

    @Test
    fun `scraper-app - adapters do not import infrastructure`() {
        // An adapter never reaches into the wiring that creates it, so it can be built and tested without the DI
        // modules. What it needs from the configuration, it receives.
        Konsist
            .scopeFromProduction("scraper-app")
            .files
            .withPackage("org.opira.scrapapi.scraper.adapters..")
            .assertFalse { file -> file.hasImport { it.name.startsWith("org.opira.scrapapi.scraper.infrastructure") } }
    }

    @Test
    fun `scraper-app - HTML parser types stay in outbound adapters`() {
        // Ksoup, the HTML parser, is an SDK: only the outbound adapters that read web pages may use it. Everywhere
        // else, pages arrive already converted to domain types.
        val sdkImports = listOf("com.fleeksoft.ksoup")
        val outboundAdapters = "org.opira.scrapapi.scraper.adapters.outbound"

        Konsist
            .scopeFromProduction("scraper-app")
            .files
            .filterNot { it.packagee?.name?.startsWith(outboundAdapters) == true }
            .assertFalse { file -> file.hasImport { import -> sdkImports.any { import.name.startsWith(it) } } }
    }

    @Test
    fun `scraper-app - inbound and outbound adapters do not depend on each other`() {
        // Same rule as in the book API: a route goes through a use case, never straight to an outbound adapter.
        val adapters = "org.opira.scrapapi.scraper.adapters"
        val files = Konsist.scopeFromProduction("scraper-app").files

        files
            .withPackage("$adapters.inbound..")
            .assertFalse { file -> file.hasImport { it.name.startsWith("$adapters.outbound") } }
        files
            .withPackage("$adapters.outbound..")
            .assertFalse { file -> file.hasImport { it.name.startsWith("$adapters.inbound") } }
    }

    // ------------------------------------------------------------------
    // Cross-module: domain modules are not polluted by outer layers
    // ------------------------------------------------------------------

    @Test
    fun `domain modules do not import from any adapter or infrastructure package`() {
        // The domain modules know nothing of the applications built on them: no import from the book API, the
        // collection service, the mobile app, or any adapter or wiring package, including the shared wire DTOs.
        val domainScope = Konsist.scopeFromProduction("book-core-domain") +
                Konsist.scopeFromProduction("user-core-domain")

        domainScope
            .files
            .assertFalse {
                it.hasImport { import ->
                    import.name.contains("org.opira.bookapi") ||
                            import.name.contains("org.opira.scrapapi") ||
                            import.name.contains("org.opira.mobile") ||
                            import.name.contains("infrastructure") ||
                            // Also the shared wire DTOs (org.opira.common.adapters.outbound.*).
                            import.name.contains("adapters")
                }
            }
    }

    @Test
    fun `domain modules do not import framework or SDK packages`() {
        // The domain modules depend on no framework (Ktor, MongoDB, Supabase, Firebase, Android), so they run in
        // memory and on every Kotlin Multiplatform target.
        // Prefixes are real package names (a hyphenated or misspelled prefix would silently never match).
        val forbiddenPrefixes = listOf(
            "io.ktor",
            "com.mongodb",
            "org.bson",
            "io.github.jan.supabase",
            "com.google.firebase",
            "androidx",
        )
        val domainScope = Konsist.scopeFromProduction("book-core-domain") +
                Konsist.scopeFromProduction("user-core-domain")

        domainScope
            .files
            .assertFalse { file -> file.hasImport { import -> forbiddenPrefixes.any { import.name.startsWith(it) } } }
    }

    @Test
    fun `value classes are declared only in the domain modules`() {
        // A value class names a business idea and carries its rule, as Email does: the same address in other capitals is
        // the same person. Adapters, stored models, DTOs and screens hold plain types.
        val domainModules = setOf("book-core-domain", "user-core-domain")
        Konsist
            .scopeFromProduction()
            .classes()
            .assertFalse { it.hasValueModifier && it.moduleName !in domainModules }
    }

    // ------------------------------------------------------------------
    // composeApp: pure MVI presentation boundaries (no hexagonal adapters)
    // ------------------------------------------------------------------

    @Test
    fun `composeApp - mobile UI does not declare hexagonal adapters packages`() {
        // The mobile app is organised as Model-View-Intent (screens, view models, platform code), not as ports and
        // adapters. It reaches the backends through the shared client code, so it declares no adapter packages.
        Konsist
            .scopeFromProduction("composeApp")
            .files
            .assertFalse {
                it.packagee?.name?.contains("org.opira.mobile.adapters") == true
            }
    }

    // ------------------------------------------------------------------
    // All modules: the ports a function takes cannot be swapped
    // ------------------------------------------------------------------

    @Test
    fun `no function takes two context parameters of the same type`() {
        // Two context parameters of one type can be swapped where the function is called, and the code still
        // compiles. The profile update once took the MongoDB store and the auth push as two UserSaver ports;
        // swapping them in the wiring passed every test. Give each role its own port type instead.
        Konsist
            .scopeFromProduction()
            .functions()
            .assertFalse { function ->
                val types = function.contextParameters.map { it.type.text.filterNot(Char::isWhitespace) }
                types.size != types.toSet().size
            }
    }

    @Test
    fun `no constructor takes two ports of the same type`() {
        // The same mistake with a class: BookSearchService took the search of the valid books and that of the erroneous
        // ones as two ports of one type, and swapping them in the wiring compiled. A port is a `fun interface`.
        val production = Konsist.scopeFromProduction()
        val ports = production.interfaces().filter { it.hasFunModifier }.map { it.name }.toSet()
        production
            .classes()
            .assertFalse { declaration ->
                val taken = declaration.primaryConstructor?.parameters.orEmpty()
                    .map { it.type.text.filterNot(Char::isWhitespace).removeSuffix("?") }
                    .filter { it in ports }
                taken.size != taken.toSet().size
            }
    }
}
