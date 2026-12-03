package org.opira.book.domain.usecase

import arrow.core.nonEmptyListOf
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import org.opira.book.application.ports.outbound.book.CoverImageSaver
import org.opira.book.application.ports.outbound.book.CoverSaveResult
import org.opira.book.application.usecase.book.saveUploadedCover
import org.opira.book.domain.model.book.model.CoverImage
import org.opira.book.domain.model.book.model.CoverImageFormat
import org.opira.book.domain.model.book.model.CoverRejection
import org.opira.book.domain.model.book.model.CoverUploadResponse

private const val STORED_PATH = "/storage/v1/object/public/images/books-cover/abc.png"

private val pngFile = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A).copyOf(32)

/** A storage that remembers what it was given and answers [result]. */
private class RecordingSaver(private val result: CoverSaveResult) : CoverImageSaver {
    val received = mutableListOf<CoverImage>()
    override suspend fun invoke(image: CoverImage): CoverSaveResult {
        received += image
        return result
    }
}

class SaveUploadedCoverTest : BehaviorSpec({

    Given("an admin uploads a PNG cover") {
        When("the storage keeps it") {
            val saver = RecordingSaver(CoverSaveResult.Stored(STORED_PATH))
            val response = saveUploadedCover(saveCoverImage = saver, bytes = pngFile)

            Then("the answer is the path the book will keep as its cover") {
                response shouldBe CoverUploadResponse.Saved(STORED_PATH)
            }

            Then("the storage received the checked image once, as a PNG with the uploaded bytes") {
                saver.received.size shouldBe 1
                saver.received.single().format shouldBe CoverImageFormat.PNG
                saver.received.single().bytes.contentEquals(pngFile) shouldBe true
            }
        }

        When("the storage fails") {
            val saver = RecordingSaver(CoverSaveResult.Failed("storage unreachable"))
            val response = saveUploadedCover(saveCoverImage = saver, bytes = pngFile)

            Then("the answer is a storage failure with the reason, not a rejection of the file") {
                response shouldBe CoverUploadResponse.StorageFailure("storage unreachable")
            }
        }
    }

    Given("an admin uploads a file that is not an accepted image") {
        val saver = RecordingSaver(CoverSaveResult.Stored(STORED_PATH))

        When("the file is a text file") {
            val response = saveUploadedCover(saveCoverImage = saver, bytes = "<svg></svg>".encodeToByteArray())

            Then("it is rejected with the reason") {
                response shouldBe CoverUploadResponse.Rejected(nonEmptyListOf(CoverRejection.UNSUPPORTED_FORMAT))
            }
        }

        When("the file is empty") {
            val response = saveUploadedCover(saveCoverImage = saver, bytes = ByteArray(0))

            Then("it is rejected as empty") {
                response shouldBe CoverUploadResponse.Rejected(nonEmptyListOf(CoverRejection.EMPTY))
            }
        }

        Then("the storage is never called for a rejected file") {
            saver.received shouldBe emptyList()
        }
    }
})
