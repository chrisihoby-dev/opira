package org.opira.book.domain.model.book.model

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.opira.book.application.ports.inbound.book.BooksValidationResult.ValidationFailure
import org.opira.book.application.ports.inbound.book.BooksValidationResult.ValidationSuccess
import org.opira.book.application.usecase.book.validateBooks
import org.opira.book.domain.model.book.entity.isAcceptedCover
import org.opira.book.domain.model.book.scraped.BookInfo.ApiBookInfo

private const val HASH = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
private const val STORED = "/storage/v1/object/public/images/books-cover/$HASH.png"
private const val SCHEME_MESSAGE = "Cover Image URL must use http or https scheme"

private fun book(cover: String) = ApiBookInfo(
    id = "b1",
    title = "Persuasion",
    cover = cover,
    description = "A novel.",
    isbn = "9780306406157",
    authors = listOf("Jane Austen"),
)

private fun messagesOf(cover: String): List<String> =
    validateBooks(listOf(book(cover)), authorsRequired = true).shouldBeInstanceOf<ValidationFailure>()
        .errors.all.filterIsInstance<DomainBaseBookErrorWithId>().map { it.message }

class CoverAcceptanceTest : BehaviorSpec({

    Given("the path of a cover stored on the stack's own storage") {
        Then("each accepted format's extension is a stored cover path") {
            CoverImageFormat.entries.forEach { format ->
                "/storage/v1/object/public/images/books-cover/$HASH.${format.extension}".isStoredCoverPath() shouldBe true
            }
        }

        Then("any plain lowercase bucket and folder names are accepted") {
            "/storage/v1/object/public/my_bucket/covers-2/$HASH.jpg".isStoredCoverPath() shouldBe true
        }
    }

    Given("texts that only look like a stored cover path") {
        Then("each is refused") {
            listOf(
                "/storage/v1/object/sign/images/books-cover/$HASH.png", // a signed URL's path, not a public object
                "/storage/v1/object/authenticated/images/books-cover/$HASH.png", // a private object
                "/storage/v1/object/public/images/../$HASH.png", // `..` as the folder: out of the folder
                "/storage/v1/object/public/../books-cover/$HASH.png", // `..` as the bucket: out of the bucket
                "/storage/v1/object/public/images/books.cover/$HASH.png", // a dot in a name
                "/storage/v1/object/public/images/../secret/$HASH.png", // a way out, one folder deeper
                "/storage/v1/object/public/images/books-cover/sub/$HASH.png", // one folder too deep
                "/storage/v1/object/public/images/$HASH.png", // no folder
                "/storage/v1/object/public/images/books-cover/${HASH.uppercase()}.png", // not our lowercase hash
                "/storage/v1/object/public/images/books-cover/${HASH.dropLast(1)}.png", // a hash too short
                "/storage/v1/object/public/images/books-cover/$HASH.svg", // a format we never store
                "/storage/v1/object/public/images/books-cover/$HASH.png?download=1", // a query string
                "$STORED ", // a trailing space
                "http://localhost:4200$STORED", // a full address is a link, not a path
                "/images/cover.png", // another path of the site
                "data:image/png;base64,iVBORw0KGgo=",
            ).forEach { text -> text.isStoredCoverPath() shouldBe false }
        }
    }

    Given("the covers a book may keep") {
        Then("an https link, an http link and a stored path are accepted") {
            "https://covers.example.org/b1.jpg".isAcceptedCover() shouldBe true
            "http://covers.example.org/b1.jpg".isAcceptedCover() shouldBe true
            STORED.isAcceptedCover() shouldBe true
        }

        Then("a data: URL, a script, another path and a bare name are not") {
            "data:image/png;base64,iVBORw0KGgo=".isAcceptedCover() shouldBe false
            "javascript:alert(1)".isAcceptedCover() shouldBe false
            "/images/cover.png".isAcceptedCover() shouldBe false
            "cover.png".isAcceptedCover() shouldBe false
        }
    }

    Given("a book saved with a cover") {
        When("the cover is a stored path") {
            Then("the book is valid and keeps the path as its cover") {
                val result = validateBooks(listOf(book(STORED)), authorsRequired = true)
                result.shouldBeInstanceOf<ValidationSuccess>().books.single().coverImage shouldBe STORED
            }
        }

        When("the cover is a data: URL, as the edit page used to send") {
            Then("the book is refused with the cover message") {
                messagesOf("data:image/png;base64,iVBORw0KGgo=") shouldContain SCHEME_MESSAGE
            }
        }

        When("the cover is a path that is not a stored cover") {
            Then("the book is refused with the cover message") {
                messagesOf("/storage/v1/object/public/images/../secret/$HASH.png") shouldContain SCHEME_MESSAGE
            }
        }
    }

    Given("a stored record checked for missing fields") {
        Then("a stored cover path counts as a cover") {
            BookToFix(id = "b1", cover = STORED).missingFields().contains(MissingField.COVER) shouldBe false
        }

        Then("a data: URL still counts as no cover") {
            BookToFix(id = "b1", cover = "data:image/png;base64,iVBORw0KGgo=").missingFields()
                .contains(MissingField.COVER) shouldBe true
        }
    }
})
