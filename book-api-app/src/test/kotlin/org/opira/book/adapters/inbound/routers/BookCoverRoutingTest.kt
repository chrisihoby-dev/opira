package org.opira.book.adapters.inbound.routers

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import io.ktor.client.plugins.resources.post
import io.ktor.client.request.headers
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders.Authorization
import io.ktor.http.HttpStatusCode
import io.ktor.http.HttpStatusCode.Companion.BadRequest
import io.ktor.http.HttpStatusCode.Companion.Forbidden
import io.ktor.http.HttpStatusCode.Companion.InternalServerError
import io.ktor.http.HttpStatusCode.Companion.OK
import io.ktor.http.HttpStatusCode.Companion.PayloadTooLarge
import io.ktor.http.HttpStatusCode.Companion.Unauthorized
import io.ktor.http.contentType
import io.ktor.server.plugins.di.dependencies
import io.ktor.server.testing.testApplication
import org.opira.book.application.ports.inbound.book.SaveUploadedCoverUseCase
import org.opira.book.application.ports.outbound.book.CoverImageSaver
import org.opira.book.application.ports.outbound.book.CoverSaveResult
import org.opira.book.application.usecase.book.saveUploadedCover
import org.opira.book.domain.model.book.model.CoverImage
import org.opira.book.domain.model.book.model.CoverUploadResponse
import org.opira.book.domain.model.book.model.MAX_COVER_BYTES
import org.opira.bookapi.application.adapters.inbound.book.service.BookCoverService
import org.opira.bookapi.application.adapters.inbound.book.service.BooksRegistrationService
import org.opira.bookapi.application.adapters.inbound.book.service.COVER_TOO_LARGE
import org.opira.bookapi.application.adapters.inbound.book.service.EXTERNAL_ERROR
import org.opira.bookapi.application.adapters.inbound.book.service.VALIDATION_ERROR
import org.opira.bookapi.application.adapters.inbound.configureBookRegistrationRouting
import org.opira.common.config.apiJsonConfig
import org.opira.common.dtos.BookResponse
import org.opira.common.ktor.configureAuth
import org.opira.common.ktor.configureHTTPConf
import org.opira.common.routes.BookRegistrationRoutes.Covers
import org.opira.common.utils.accessToken
import org.opira.common.utils.createHttpClientForTesting
import org.opira.common.utils.createTestConfig
import org.opira.common.utils.regularUserAccessToken
import org.opira.common.utils.supabaseServiceRole
import org.opira.common.utils.supabaseSigningSecret
import org.opira.common.dtos.CoverUploadResponse as CoverUploadDto

private const val STORED_PATH = "/storage/v1/object/public/images/books-cover/abc.png"

private fun png(size: Int = 64): ByteArray =
    byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A).copyOf(size)

/** An in-memory storage: remembers what it was given and answers [result]. */
private class RecordingSaver(private val result: CoverSaveResult) : CoverImageSaver {
    val received = mutableListOf<CoverImage>()
    override suspend fun invoke(image: CoverImage): CoverSaveResult {
        received += image
        return result
    }
}

/** The real use case (the domain's checks run), in front of [saver]. */
private fun realUseCase(saver: CoverImageSaver) =
    SaveUploadedCoverUseCase { bytes -> saveUploadedCover(saveCoverImage = saver, bytes = bytes) }

private data class CoverReply(val status: HttpStatusCode, val body: String)

private suspend fun postCover(token: String?, body: ByteArray, useCase: SaveUploadedCoverUseCase): CoverReply {
    var reply: CoverReply? = null
    testApplication {
        environment { config = createTestConfig(serviceRole = supabaseServiceRole, signingSecret = supabaseSigningSecret) }
        application {
            dependencies.provide { BookCoverService(saveUploadedCover = useCase) }
            dependencies.provide {
                BooksRegistrationService(
                    booksValidatorSaver = { _, _, _ -> error("registration is not used by this test") },
                    bookErrorsSaver = {},
                    erroneousBookDetailsFetcher = { null },
                )
            }
            configureHTTPConf()
            configureAuth()
            configureBookRegistrationRouting()
        }
        val response = createHttpClientForTesting().post(Covers()) {
            contentType(ContentType.Image.PNG)
            setBody(body)
            headers { token?.let { append(Authorization, "Bearer $it") } }
        }
        reply = CoverReply(response.status, response.bodyAsText())
    }
    return checkNotNull(reply)
}

private fun failure(body: String) = apiJsonConfig.decodeFromString<BookResponse.Failure>(body)

class BookCoverRoutingTest : BehaviorSpec({

    val adminToken = checkNotNull(accessToken)

    Given("an admin uploads a cover") {
        When("the file is a PNG and the storage keeps it") {
            val saver = RecordingSaver(CoverSaveResult.Stored(STORED_PATH))
            val (status, body) = postCover(adminToken, png(), realUseCase(saver))

            Then("it answers 200 with the path the book will be registered with") {
                status shouldBe OK
                apiJsonConfig.decodeFromString<CoverUploadDto>(body) shouldBe CoverUploadDto(STORED_PATH)
            }

            Then("the storage received the image once") {
                saver.received.size shouldBe 1
            }
        }

        When("the file is not an image") {
            val saver = RecordingSaver(CoverSaveResult.Stored(STORED_PATH))
            val (status, body) = postCover(adminToken, "<svg></svg>".encodeToByteArray(), realUseCase(saver))

            Then("it answers 400 with the reason, and nothing is stored") {
                status shouldBe BadRequest
                failure(body) shouldBe BookResponse.Failure(
                    VALIDATION_ERROR,
                    listOf("Please select a valid raster image file (PNG, JPG, WEBP, or GIF). SVG is not allowed."),
                )
                saver.received shouldBe emptyList()
            }
        }

        When("the body is empty") {
            val (status, body) = postCover(adminToken, ByteArray(0), realUseCase(RecordingSaver(CoverSaveResult.Stored(STORED_PATH))))

            Then("it answers 400, the file is empty") {
                status shouldBe BadRequest
                failure(body).errors shouldBe listOf("Selected image file is empty.")
            }
        }

        When("the PNG is one byte over the limit") {
            val saver = RecordingSaver(CoverSaveResult.Stored(STORED_PATH))
            val (status, body) = postCover(adminToken, png(MAX_COVER_BYTES + 1), realUseCase(saver))

            Then("it answers 413, and nothing is stored") {
                status shouldBe PayloadTooLarge
                failure(body) shouldBe BookResponse.Failure(COVER_TOO_LARGE, listOf("Image is too large (max 5 MB)."))
                saver.received shouldBe emptyList()
            }
        }

        When("the body is twice the limit") {
            var receivedSize: Int? = null
            val recordingUseCase = SaveUploadedCoverUseCase { bytes ->
                receivedSize = bytes.size
                CoverUploadResponse.StorageFailure("not reached in this case")
            }
            postCover(adminToken, png(2 * MAX_COVER_BYTES), recordingUseCase)

            Then("the route reads no more than one byte past the limit") {
                receivedSize shouldBe MAX_COVER_BYTES + 1
            }
        }

        When("the storage fails") {
            val (status, body) = postCover(
                adminToken, png(), realUseCase(RecordingSaver(CoverSaveResult.Failed("connection refused to supabase-gateway:8000"))),
            )

            Then("it answers 500 with a generic text, without the internal cause") {
                status shouldBe InternalServerError
                failure(body) shouldBe BookResponse.Failure(EXTERNAL_ERROR, listOf("The cover could not be stored. Try again later."))
                body shouldNotContain "supabase-gateway"
            }
        }
    }

    Given("someone who is not an admin uploads a cover") {
        val saver = RecordingSaver(CoverSaveResult.Stored(STORED_PATH))

        When("they are signed in without the admin role") {
            val (status, _) = postCover(regularUserAccessToken, png(), realUseCase(saver))

            Then("it answers 403") { status shouldBe Forbidden }
        }

        When("they send no token") {
            val (status, _) = postCover(null, png(), realUseCase(saver))

            Then("it answers 401") { status shouldBe Unauthorized }
        }

        Then("nothing is stored") {
            saver.received shouldBe emptyList()
        }
    }
})
