package org.opira.book.domain.model.book.model

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe

class LanguageTest : BehaviorSpec({
    Given("a language stored the way each catalog writes it") {
        When("it is an ISO 639-1 code, an ISO 639-2 code or an English name") {
            Then("every form maps to the same ISO 639-1 code") {
                listOf("en", "EN", "eng", "English", " english ").forEach { it.toLanguageCodeOrNull() shouldBe "en" }
                listOf("de", "ger", "deu", "German").forEach { it.toLanguageCodeOrNull() shouldBe "de" }
                listOf("fr", "fre", "fra", "French").forEach { it.toLanguageCodeOrNull() shouldBe "fr" }
                listOf("zh", "chi", "zho", "Chinese").forEach { it.toLanguageCodeOrNull() shouldBe "zh" }
            }
        }

        When("it carries a qualifier") {
            Then("the qualifier is ignored") {
                "Spanish; Castilian".toLanguageCodeOrNull() shouldBe "es"
                "Dutch; Flemish".toLanguageCodeOrNull() shouldBe "nl"
                "Romanian; Moldavian; Moldovan".toLanguageCodeOrNull() shouldBe "ro"
                "Catalan; Valencian".toLanguageCodeOrNull() shouldBe "ca"
                "Greek, Modern (1453-)".toLanguageCodeOrNull() shouldBe "el"
                "pt-BR".toLanguageCodeOrNull() shouldBe "pt"
                "zh_CN".toLanguageCodeOrNull() shouldBe "zh"
            }
        }

        When("it is a language the data holds beyond the common ones") {
            Then("it is known too") {
                "per".toLanguageCodeOrNull() shouldBe "fa"
                "wel".toLanguageCodeOrNull() shouldBe "cy"
                "vie".toLanguageCodeOrNull() shouldBe "vi"
                "Afrikaans".toLanguageCodeOrNull() shouldBe "af"
                "mao".toLanguageCodeOrNull() shouldBe "mi"
            }
        }
    }

    Given("a language that cannot be told") {
        When("it is missing, blank, undetermined or unknown") {
            Then("there is no code, so a page shows nothing instead of a wrong value") {
                null.toLanguageCodeOrNull() shouldBe null
                "".toLanguageCodeOrNull() shouldBe null
                "   ".toLanguageCodeOrNull() shouldBe null
                "und".toLanguageCodeOrNull() shouldBe null
                "mul".toLanguageCodeOrNull() shouldBe null
                "un".toLanguageCodeOrNull() shouldBe null
                "Klingon".toLanguageCodeOrNull() shouldBe null
            }
        }
    }

    Given("two stored languages") {
        When("one is a name with a qualifier and the other a two-letter code") {
            Then("they are the same language, so a catalog in it is not a mismatch") {
                languagesCompatible("Spanish; Castilian", "es") shouldBe true
                languagesCompatible("Spanish; Castilian", "fr") shouldBe false
            }
        }
    }
})
