package org.opira.book.domain.model.book.model

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe

class BookSearchFilterChoicesTest : BehaviorSpec({
    val none = BookSearchFilters()

    Given("the languages of a book are known by their ISO 639-1 code") {
        When("a name is asked for") {
            Then("a language the table knows has its English name, in any case") {
                languageNameOf("en") shouldBe "English"
                languageNameOf("FR") shouldBe "French"
                languageNameOf(" de ") shouldBe "German"
                languageNameOf("zh") shouldBe "Chinese"
            }

            Then("a code the table has no name for has none, and is shown in capitals") {
                languageNameOf("xx") shouldBe null
                languageNameOf("gd") shouldBe null
                languageLabelOf("gd") shouldBe "GD"
                languageLabelOf("en") shouldBe "English"
            }
        }
    }

    Given("a search with no filter") {
        When("a value is chosen") {
            val chosen = none.toggled(FilterKind.LANGUAGE, "en")

            Then("it is added to its own kind and to no other") {
                chosen shouldBe BookSearchFilters(languages = setOf("en"))
                none.toggled(FilterKind.CATEGORY, "fiction") shouldBe BookSearchFilters(categories = setOf("fiction"))
                none.toggled(FilterKind.AUTHOR, "Ann Author") shouldBe BookSearchFilters(authors = setOf("Ann Author"))
            }

            Then("choosing it again takes it out") {
                chosen.toggled(FilterKind.LANGUAGE, "en") shouldBe none
            }

            Then("another value of the kind is added next to it, in the order chosen") {
                chosen.toggled(FilterKind.LANGUAGE, "fr").languages.toList() shouldBe listOf("en", "fr")
            }
        }

        When("more values of a kind are chosen than a search accepts") {
            val full = (1..MAX_FILTER_VALUES).fold(none) { filters, n -> filters.toggled(FilterKind.AUTHOR, "author $n") }

            Then("the extra one is not added, and a chosen one can still be taken out") {
                full.authors.size shouldBe MAX_FILTER_VALUES
                full.toggled(FilterKind.AUTHOR, "one too many") shouldBe full
                full.toggled(FilterKind.AUTHOR, "author 1").authors.size shouldBe MAX_FILTER_VALUES - 1
            }
        }
    }

    Given("the years of a search") {
        When("a decade is chosen") {
            val chosen = none.withDecadeToggled(1990)

            Then("the years are that decade, and it is recognised as one") {
                chosen shouldBe BookSearchFilters(yearFrom = 1990, yearTo = 1999)
                chosen.selectedDecade shouldBe 1990
            }

            Then("choosing the same decade clears the years, another one replaces it") {
                chosen.withDecadeToggled(1990) shouldBe none
                chosen.withDecadeToggled(2000) shouldBe BookSearchFilters(yearFrom = 2000, yearTo = 2009)
            }

            Then("the other filters are kept") {
                BookSearchFilters(languages = setOf("en")).withDecadeToggled(1990).languages shouldBe setOf("en")
            }
        }

        When("the years are not one whole decade") {
            Then("they are not taken for a decade") {
                BookSearchFilters(yearFrom = 1985, yearTo = 1994).selectedDecade shouldBe null
                BookSearchFilters(yearFrom = 1990, yearTo = 1995).selectedDecade shouldBe null
                BookSearchFilters(yearFrom = 1990).selectedDecade shouldBe null
                none.selectedDecade shouldBe null
            }
        }
    }

    Given("a search with several filters") {
        val filters = BookSearchFilters(
            languages = setOf("en", "gd"),
            categories = setOf("science fiction", "unlisted"),
            authors = setOf("Ann Author"),
            yearFrom = 1990,
            yearTo = 1999,
        )
        val facets = BookFacets(
            languages = emptyList(),
            decades = emptyList(),
            categories = listOf(FacetBucket("science fiction", 3, "Science Fiction")),
            authors = emptyList(),
        )

        When("the active filters are listed") {
            val active = filters.active(facets)

            Then("each is one chip with the label a reader knows") {
                active.map { it.label } shouldBe listOf("English", "GD", "Science Fiction", "Unlisted", "Ann Author", "1990s")
            }

            Then("without facets a category is labelled from its key") {
                filters.active(null).map { it.label } shouldBe
                    listOf("English", "GD", "Science fiction", "Unlisted", "Ann Author", "1990s")
            }

            Then("no filter, no chip") {
                none.active(facets) shouldBe emptyList()
            }
        }

        When("a chip is removed") {
            val active = filters.active(facets)

            Then("only its own value goes") {
                val english = active.first { it.label == "English" }
                filters.without(english).languages shouldBe setOf("gd")
                filters.without(english).authors shouldBe setOf("Ann Author")

                val years = active.last()
                filters.without(years) shouldBe filters.copy(yearFrom = null, yearTo = null)
            }
        }

        When("the years are a range") {
            Then("they are described by their years") {
                BookSearchFilters(yearFrom = 1985, yearTo = 1992).active(null).single().label shouldBe "1985 to 1992"
                BookSearchFilters(yearFrom = 2001, yearTo = 2001).active(null).single().label shouldBe "2001"
                BookSearchFilters(yearFrom = 1950).active(null).single().label shouldBe "From 1950"
                BookSearchFilters(yearTo = 1950).active(null).single().label shouldBe "Until 1950"
            }
        }
    }

    Given("the facets of a search") {
        val facets = BookFacets(
            languages = listOf(FacetBucket("en", 40), FacetBucket("fr", 7)),
            decades = listOf(FacetBucket("1980", 5, "1980s"), FacetBucket("1990", 9, "1990s")),
            categories = listOf(FacetBucket("fiction", 20, "Fiction")),
            authors = listOf(FacetBucket("Ann Author", 5)),
        )

        When("the lines of a group are made") {
            Then("they follow the order of the server, with the chosen ones marked, so a line does not move when chosen") {
                val options = facets.optionsFor(FilterKind.LANGUAGE, BookSearchFilters(languages = setOf("fr")))

                options.map { it.value } shouldBe listOf("en", "fr")
                options.map { it.selected } shouldBe listOf(false, true)
                options.map { it.label } shouldBe listOf("English", "French")
                options.map { it.count } shouldBe listOf(40L, 7L)
            }

            Then("a chosen value the server no longer lists comes first, without a count") {
                val options = facets.optionsFor(FilterKind.AUTHOR, BookSearchFilters(authors = setOf("Someone Else")))

                options.first() shouldBe FacetOption("Someone Else", "Someone Else", count = null, selected = true)
                options.size shouldBe 2
            }

            Then("a category shows the label the server gave") {
                facets.optionsFor(FilterKind.CATEGORY, none).single().label shouldBe "Fiction"
            }

            Then("the decade of the years is the one marked") {
                val options = facets.decadeOptions(BookSearchFilters(yearFrom = 1990, yearTo = 1999))

                options.map { it.value to it.selected } shouldBe listOf("1980" to false, "1990" to true)
                facets.decadeOptions(none).none { it.selected } shouldBe true
            }

            Then("a range that is not a decade marks none") {
                facets.decadeOptions(BookSearchFilters(yearFrom = 1985, yearTo = 1992)).none { it.selected } shouldBe true
            }
        }
    }
})
