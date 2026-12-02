package org.opira.mobile.presentation

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe

class DownloadFormatTest : BehaviorSpec({

    Given("the download formats of a Project Gutenberg book") {
        When("each one is asked for its file type") {
            Then("EPUB and Kindle keep their e-book types") {
                downloadFileTypeOf("EPUB") shouldBe DownloadFileType("application/epub+zip", "epub")
                downloadFileTypeOf("Kindle") shouldBe DownloadFileType("application/x-mobipocket-ebook", "mobi")
            }

            Then("HTML and Plain text are saved as web pages and text files, not as an unknown file") {
                downloadFileTypeOf("HTML") shouldBe DownloadFileType("text/html", "html")
                downloadFileTypeOf("Plain text") shouldBe DownloadFileType("text/plain", "txt")
            }
        }
    }

    Given("other format names") {
        Then("letter case does not matter") {
            downloadFileTypeOf("epub3") shouldBe DownloadFileType("application/epub+zip", "epub")
            downloadFileTypeOf("pdf") shouldBe DownloadFileType("application/pdf", "pdf")
            downloadFileTypeOf("PLAIN TEXT") shouldBe DownloadFileType("text/plain", "txt")
        }

        Then("a format the app does not know is a generic file") {
            downloadFileTypeOf("Audiobook") shouldBe DownloadFileType("application/octet-stream", "book")
        }
    }

    Given("formats stored in an order the book API did not keep") {
        val stored = mapOf(
            "Plain text" to "https://example.org/b.txt",
            "Audiobook" to "https://example.org/b.mp3",
            "EPUB" to "https://example.org/b.epub",
            "HTML" to "https://example.org/b.html",
            "Kindle" to "https://example.org/b.mobi",
        )

        When("they are put in display order") {
            Then("e-books come first, then HTML and plain text, and unknown formats last") {
                stored.inDisplayOrder().keys.toList() shouldBe listOf("EPUB", "Kindle", "HTML", "Plain text", "Audiobook")
            }

            Then("every address stays with its format") {
                stored.inDisplayOrder() shouldBe stored
            }
        }
    }
})
