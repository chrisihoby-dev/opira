package org.opira.scrapapi.scraper.adapters.outbound.google

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import java.io.File
import kotlinx.serialization.json.Json

class GoogleBooksResponseTest : BehaviorSpec({
    Given("a raw Google Books JSON response file") {
        When("deserializing the JSON payload") {
            Then("it should correctly parse into GoogleBooksResponse model") {
                val jsonFile = File("src/test/resources/google-books-response.json").readText()

                val json = Json {
                    ignoreUnknownKeys = true
                    isLenient = true
                    explicitNulls = false
                }

                val response = json.decodeFromString<GoogleBooksResponse>(jsonFile)

                response shouldNotBe null
                response.kind shouldBe "books#volumes"
                response.totalItems shouldBe 1000000
                response.items?.size shouldBe 1

                response.items?.let {
                    val book = it.first()
                    book.id shouldBe "la6aDwAAQBAJ"
                    book.volumeInfo?.let { volumeInfo ->
                        volumeInfo.title shouldBe "Learn Kotlin Programming"
                        volumeInfo.authors?.size shouldBe 2
                        volumeInfo.authors?.get(0) shouldBe "Stephen Samuel"
                        volumeInfo.publisher shouldBe "Packt Publishing Ltd"
                    }
                }
            }
        }
    }
})
