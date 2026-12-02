package org.opira.book.domain.model.book.model

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe

class PublicationYearTest : BehaviorSpec({
    Given("a publication date the way each source writes it") {
        When("the year is at the start") {
            Then("it is read from a bare year, a date, a month and a date-time with a zone") {
                publishedYearOrNull("2004") shouldBe 2004
                publishedYearOrNull("2004-05-01") shouldBe 2004
                publishedYearOrNull("1998-12") shouldBe 1998
                publishedYearOrNull("2014-03-13T00:00:00+01:00") shouldBe 2014
                publishedYearOrNull("  1999 ") shouldBe 1999
            }
        }

        When("the year is at the end") {
            Then("it is read from a written-out date") {
                publishedYearOrNull("Feb 1, 2004") shouldBe 2004
                publishedYearOrNull("Dec 31, 1987") shouldBe 1987
            }
        }
    }

    Given("a publication date with no usable year") {
        When("it is missing, blank or has no four-digit year") {
            Then("there is no year") {
                publishedYearOrNull(null) shouldBe null
                publishedYearOrNull("") shouldBe null
                publishedYearOrNull("   ") shouldBe null
                publishedYearOrNull("unknown") shouldBe null
                publishedYearOrNull("c. 99") shouldBe null
            }
        }

        When("the year is outside the printing era") {
            Then("it is a defect, not a year: the data holds a 1111 and years up to 2031") {
                publishedYearOrNull("1111") shouldBe null
                publishedYearOrNull("1449-01-01") shouldBe null
                publishedYearOrNull("9999") shouldBe null
                publishedYearOrNull("1450") shouldBe 1450
                publishedYearOrNull("2031") shouldBe 2031
                publishedYearOrNull("2100") shouldBe 2100
            }
        }
    }

    Given("a year") {
        When("its decade is asked") {
            Then("it is the first year of the decade, and the last year is nine years later") {
                decadeOf(1994) shouldBe 1990
                decadeOf(2000) shouldBe 2000
                decadeOf(1450) shouldBe 1450
                lastYearOfDecade(1990) shouldBe 1999
            }
        }
    }
})
