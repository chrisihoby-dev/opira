package org.opira.book.infrastructure.config

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.opira.book.domain.model.book.model.CoverSource
import org.opira.bookapi.infrastructure.config.parseCoverSources

class CoverCopySettingTest : BehaviorSpec({

    Given("the COVER_COPY_SOURCES setting") {
        When("it is empty or blank, as by default") {
            Then("no source is copied") {
                parseCoverSources("").shouldBeEmpty()
                parseCoverSources(" , ").shouldBeEmpty()
            }
        }

        When("it names sources with spaces and capitals") {
            Then("each named source is switched on, and only those") {
                parseCoverSources(" Gutenberg , open-library") shouldBe
                    setOf(CoverSource.GUTENBERG, CoverSource.OPEN_LIBRARY)
                parseCoverSources("google-books,books-to-scrape") shouldBe
                    setOf(CoverSource.GOOGLE_BOOKS, CoverSource.BOOKS_TO_SCRAPE)
            }
        }

        When("it names an unknown source") {
            Then("the start is stopped with the name and the known ones") {
                val error = shouldThrow<IllegalArgumentException> { parseCoverSources("gutenberg,gutenburg") }
                error.message shouldContain "\"gutenburg\""
                error.message shouldContain "gutenberg, open-library, google-books, books-to-scrape"
            }
        }
    }
})
