package org.opira.book.domain.model.book.model

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe

class BookFacetsTest : BehaviorSpec({
    Given("the language counts the database holds, one per stored spelling") {
        val stored = mapOf<String?, Long>(
            "en" to 15_234,
            "English" to 13_998,
            "eng" to 12_892,
            "fr" to 915,
            "fre" to 298,
            "French" to 212,
            null to 354,
            "und" to 92,
            "Klingon" to 3,
        )

        When("they are merged by language") {
            val buckets = mergeLanguageCounts(stored)

            Then("the spellings of one language add up under its ISO 639-1 code, most common first") {
                buckets shouldBe listOf(
                    FacetBucket(value = "en", count = 42_124),
                    FacetBucket(value = "fr", count = 1_425),
                )
            }

            Then("a value that cannot be told is not offered as a language") {
                buckets.map { it.value } shouldBe listOf("en", "fr")
            }
        }

        When("two languages have the same count") {
            val buckets = mergeLanguageCounts(mapOf("de" to 5, "es" to 5, "it" to 5))

            Then("they are listed by code, so the order is stable") {
                buckets.map { it.value } shouldBe listOf("de", "es", "it")
            }
        }

        When("there are more values than a facet lists") {
            val many = (0 until FACET_BUCKET_LIMIT + 5).map { index -> FacetBucket(value = "v$index", count = 100L - index) }

            Then("only the most common ones are listed, the most common first") {
                val top = many.reversed().topBuckets()
                top shouldHaveSize FACET_BUCKET_LIMIT
                top.first() shouldBe FacetBucket(value = "v0", count = 100)
                top.last().count shouldBe 100L - (FACET_BUCKET_LIMIT - 1)
            }
        }
    }

    Given("the stored spellings of the languages in the database") {
        val distinct = listOf("en", "English", "eng", "fr", "French", "und", null, "Spanish; Castilian", "es")

        When("the spellings of English are asked") {
            Then("every stored form of it is returned, and nothing else") {
                languageSpellingsOf("en", distinct) shouldBe setOf("en", "English", "eng")
            }
        }

        When("the spellings of Spanish are asked") {
            Then("a name with a qualifier counts") {
                languageSpellingsOf("es", distinct) shouldBe setOf("Spanish; Castilian", "es")
            }
        }

        When("no stored value is that language") {
            Then("there is no spelling, so a filter on it keeps nothing") {
                languageSpellingsOf("ja", distinct) shouldBe emptySet()
            }
        }
    }

    Given("categories as the sources write them") {
        When("a category has a subdivision") {
            Then("its key is the heading, trimmed and lower-cased") {
                categoryKeyOf("Dinosaurs -- Juvenile literature") shouldBe "dinosaurs"
                categoryKeyOf("Physics -- Examinations -- Study guides") shouldBe "physics"
            }
        }

        When("two spellings differ in case or spaces") {
            Then("they share a key") {
                categoryKeyOf("Fiction") shouldBe categoryKeyOf("fiction")
                categoryKeyOf("  Fiction ") shouldBe "fiction"
            }
        }

        When("a category is blank") {
            Then("its key is empty") {
                categoryKeyOf("   ") shouldBe ""
            }
        }

        When("its label is asked") {
            Then("a heading written all in lower case gets a capital letter, any other is kept") {
                categoryLabelOf("fiction") shouldBe "Fiction"
                categoryLabelOf("Fiction") shouldBe "Fiction"
                categoryLabelOf("History - Modern (1750+)") shouldBe "History - Modern (1750+)"
                categoryLabelOf("dinosaurs -- Juvenile literature") shouldBe "Dinosaurs"
                categoryLabelOf("NASA") shouldBe "NASA"
            }
        }
    }

    Given("search filters") {
        When("none is set") {
            Then("they are empty") {
                BookSearchFilters().isEmpty shouldBe true
            }
        }

        When("any one is set") {
            Then("they are not empty") {
                BookSearchFilters(languages = setOf("en")).isEmpty shouldBe false
                BookSearchFilters(categories = setOf("fiction")).isEmpty shouldBe false
                BookSearchFilters(authors = setOf("Stephen King")).isEmpty shouldBe false
                BookSearchFilters(yearFrom = 1990).isEmpty shouldBe false
                BookSearchFilters(yearTo = 1999).isEmpty shouldBe false
            }
        }
    }
})
