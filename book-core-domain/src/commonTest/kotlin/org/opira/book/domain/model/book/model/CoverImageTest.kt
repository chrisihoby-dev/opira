package org.opira.book.domain.model.book.model

import arrow.core.Either
import arrow.core.NonEmptyList
import arrow.core.raise.either
import io.kotest.assertions.arrow.core.shouldBeLeft
import io.kotest.assertions.arrow.core.shouldBeRight
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe

/** [signature] followed by zero bytes up to [size] (a real header is all a format check reads). */
private fun file(signature: ByteArray, size: Int = 64): ByteArray = signature.copyOf(maxOf(size, signature.size))

/** Runs [checkCover] and returns what it raised, or the checked image. */
private fun checkedCover(bytes: ByteArray): Either<NonEmptyList<CoverRejection>, CoverImage> = either { checkCover(bytes) }

private fun bytesOf(vararg values: Int): ByteArray = ByteArray(values.size) { values[it].toByte() }

private val jpeg = bytesOf(0xFF, 0xD8, 0xFF, 0xE0)
private val png = bytesOf(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
private val webp = "RIFF".encodeToByteArray() + bytesOf(0x24, 0x00, 0x00, 0x00) + "WEBPVP8 ".encodeToByteArray()

class CoverImageTest : BehaviorSpec({

    Given("files whose first bytes are the signature of an accepted format") {
        Then("each is recognised from its bytes alone") {
            CoverImageFormat.of(file(jpeg)) shouldBe CoverImageFormat.JPEG
            CoverImageFormat.of(file(png)) shouldBe CoverImageFormat.PNG
            CoverImageFormat.of(file("GIF87a".encodeToByteArray())) shouldBe CoverImageFormat.GIF
            CoverImageFormat.of(file("GIF89a".encodeToByteArray())) shouldBe CoverImageFormat.GIF
            CoverImageFormat.of(file(webp)) shouldBe CoverImageFormat.WEBP
        }

        Then("each format says the extension and content type a stored cover gets") {
            CoverImageFormat.JPEG.extension shouldBe "jpg"
            CoverImageFormat.JPEG.mediaType shouldBe "image/jpeg"
            CoverImageFormat.WEBP.mediaType shouldBe "image/webp"
        }
    }

    Given("files that are not an accepted raster image") {
        Then("an SVG is refused, since it can carry scripts") {
            CoverImageFormat.of("<svg xmlns=\"http://www.w3.org/2000/svg\"></svg>".encodeToByteArray()) shouldBe null
        }

        Then("a RIFF file that is not WebP (a WAV sound) is refused") {
            CoverImageFormat.of(file("RIFF".encodeToByteArray() + bytesOf(0, 0, 0, 0) + "WAVE".encodeToByteArray())) shouldBe null
        }

        Then("a file shorter than any signature is refused") {
            CoverImageFormat.of(bytesOf(0xFF, 0xD8)) shouldBe null
        }

        Then("a PNG signature that is off by one byte is refused") {
            CoverImageFormat.of(file(png.copyOf().also { it[1] = 0x51 })) shouldBe null
        }
    }

    Given("the checks an uploaded cover goes through") {
        When("the file is empty") {
            Then("it is rejected as empty, and nothing else is reported") {
                checkedCover(ByteArray(0)).shouldBeLeft().toList() shouldBe listOf(CoverRejection.EMPTY)
            }
        }

        When("the file is a JPEG of exactly the size limit") {
            Then("it is accepted, with its format read from the bytes") {
                val image = checkedCover(file(jpeg, MAX_COVER_BYTES)).shouldBeRight()
                image.format shouldBe CoverImageFormat.JPEG
                image.bytes.size shouldBe MAX_COVER_BYTES
            }
        }

        When("the file is a JPEG one byte over the limit") {
            Then("it is rejected as too large") {
                checkedCover(file(jpeg, MAX_COVER_BYTES + 1)).shouldBeLeft().toList() shouldBe listOf(CoverRejection.TOO_LARGE)
            }
        }

        When("the file is a small text file") {
            Then("it is rejected as an unsupported format") {
                checkedCover("not an image".encodeToByteArray()).shouldBeLeft().toList() shouldBe
                    listOf(CoverRejection.UNSUPPORTED_FORMAT)
            }
        }

        When("the file is both too large and not an image") {
            Then("both problems are reported at once") {
                checkedCover(ByteArray(MAX_COVER_BYTES + 1) { 'a'.code.toByte() }).shouldBeLeft().toList() shouldBe
                    listOf(CoverRejection.TOO_LARGE, CoverRejection.UNSUPPORTED_FORMAT)
            }
        }

        When("the file is a small PNG") {
            Then("it is accepted and keeps its bytes") {
                val bytes = file(png)
                val image = checkedCover(bytes).shouldBeRight()
                image.format shouldBe CoverImageFormat.PNG
                image.bytes.contentEquals(bytes) shouldBe true
            }
        }
    }
})
