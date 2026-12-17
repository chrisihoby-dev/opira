package org.opira.book.adapters.outbound.storage

import arrow.core.getOrElse
import arrow.core.raise.either
import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.MemorySessionManager
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.storage.Storage
import io.github.jan.supabase.storage.storage
import io.kotest.core.extensions.install
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.extensions.testcontainers.TestContainerProjectExtension
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.opira.book.application.ports.outbound.book.CoverImageSaver
import org.opira.book.application.ports.outbound.book.CoverSaveResult
import org.opira.book.domain.model.book.model.CoverImage
import org.opira.book.domain.model.book.model.checkCover
import org.opira.book.domain.model.book.model.PUBLIC_STORAGE_PATH
import org.opira.book.domain.model.book.model.isStoredCoverPath
import org.opira.bookapi.application.adapters.outbound.storage.HttpCoverArchiver
import org.opira.bookapi.application.adapters.outbound.storage.SupabaseCoverImageSaver
import org.opira.bookapi.application.adapters.outbound.storage.newCoverHttpClient
import org.opira.common.utils.sha256Hex
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.Network
import org.testcontainers.containers.wait.strategy.Wait
import org.testcontainers.utility.DockerImageName
import org.testcontainers.utility.MountableFile
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Paths
import java.time.Duration
import java.util.Date
import kotlin.time.Duration.Companion.seconds

// The same images and settings as the `supabase-db` and `supabase-storage` services of docker-compose.yml.
private const val DB_IMAGE = "supabase/postgres:17.6.1.136"
private const val STORAGE_IMAGE = "supabase/storage-api:v1.98.6"
private const val DB_PASSWORD = "test-only-db-password"
private const val JWT_SECRET = "test-only-jwt-secret-at-least-32-characters-long"
private const val STORAGE_PORT = 5000
private const val BUCKET = "images"
private const val FOLDER = "books-cover"
private const val TEN_YEARS_MS = 10L * 365 * 24 * 60 * 60 * 1000
private val READABLE_BY_ALL = "644".toInt(radix = 8)
private val stackInitScripts = listOf("webhooks.sql" to "98-webhooks.sql", "roles.sql" to "99-roles.sql", "jwt.sql" to "99-jwt.sql")

private fun key(role: String): String = JWT.create()
    .withClaim("role", role)
    .withIssuer("supabase-test")
    .withExpiresAt(Date(System.currentTimeMillis() + TEN_YEARS_MS))
    .sign(Algorithm.HMAC256(JWT_SECRET))

/** A client set up like the book API's (`InfrastructureModule.kt`), pointed straight at storage-api (no gateway). */
private fun storageClient(url: String): SupabaseClient =
    createSupabaseClient(supabaseUrl = url, supabaseKey = key("service_role")) {
        install(Storage) { customUrl = url }
        install(Auth) {
            sessionManager = MemorySessionManager()
            autoLoadFromStorage = false
        }
    }

private fun checked(bytes: ByteArray): CoverImage = either { checkCover(bytes) }.getOrElse { error("test image rejected: $it") }

private val png = checked(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A).copyOf(48))
private val jpeg = checked(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()).copyOf(48))

/** What a browser gets for a stored path: the status, the bytes and the content type. */
private class Served(val status: Int, val bytes: ByteArray, val contentType: String?)

class SupabaseCoverImageSaverTest : BehaviorSpec() {
    init {
        val network = Network.newNetwork()
        val db = GenericContainer(DockerImageName.parse(DB_IMAGE))
            .withNetwork(network)
            .withNetworkAliases("supabase-db")
            .withEnv(
                mapOf(
                    "POSTGRES_PASSWORD" to DB_PASSWORD,
                    "PGPASSWORD" to DB_PASSWORD,
                    "POSTGRES_DB" to "postgres",
                    "JWT_EXP" to "3600",
                ),
            )
            .apply {
                // The stack's own init scripts, under the names docker-compose.yml gives them: the order matters
                // (98-webhooks creates a role 99-roles sets a password for).
                stackInitScripts.forEach { (file, name) ->
                    withCopyFileToContainer(
                        MountableFile.forHostPath(Paths.get("..", "docker", "supabase", "db", file).toAbsolutePath(), READABLE_BY_ALL),
                        "/docker-entrypoint-initdb.d/init-scripts/$name",
                    )
                }
            }
            .withCommand("postgres", "-c", "config_file=/etc/postgresql/postgresql.conf")
            .waitingFor(Wait.forSuccessfulCommand("pg_isready -U postgres -h localhost").withStartupTimeout(Duration.ofMinutes(2)))
        val storage = GenericContainer(DockerImageName.parse(STORAGE_IMAGE))
            .withNetwork(network)
            .withExposedPorts(STORAGE_PORT)
            .withEnv(
                mapOf(
                    "ANON_KEY" to key("anon"),
                    "SERVICE_KEY" to key("service_role"),
                    "POSTGREST_URL" to "http://unused:3000",
                    "AUTH_JWT_SECRET" to JWT_SECRET,
                    "DATABASE_URL" to "postgres://supabase_storage_admin:$DB_PASSWORD@supabase-db:5432/postgres",
                    "STORAGE_PUBLIC_URL" to "http://localhost:4200",
                    "FILE_SIZE_LIMIT" to "52428800",
                    "STORAGE_BACKEND" to "file",
                    "GLOBAL_S3_BUCKET" to "opira",
                    "FILE_STORAGE_BACKEND_PATH" to "/var/lib/storage",
                    "TENANT_ID" to "opira",
                    "REGION" to "local",
                    "ENABLE_IMAGE_TRANSFORMATION" to "false",
                ),
            )
            .dependsOn(db)
            .waitingFor(Wait.forHttp("/status").forStatusCode(200).withStartupTimeout(Duration.ofMinutes(2)))

        install(TestContainerProjectExtension(db))
        install(TestContainerProjectExtension(storage))

        val storageUrl = "http://${storage.host}:${storage.getMappedPort(STORAGE_PORT)}"
        val client = storageClient(storageUrl)
        val saver = SupabaseCoverImageSaver(client.storage.from(BUCKET), FOLDER)
        val http = HttpClient.newHttpClient()

        /** Loads a stored path the way the web app does, with the gateway's `/storage/v1` prefix taken off. */
        fun serve(path: String): Served {
            val response = http.send(
                HttpRequest.newBuilder(URI.create(storageUrl + path.removePrefix("/storage/v1"))).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray(),
            )
            return Served(response.statusCode(), response.body(), response.headers().firstValue("Content-Type").orElse(null))
        }

        beforeSpec {
            client.storage.createBucket(BUCKET) { public = true }
        }

        Given("a PNG cover that passed the checks") {
            When("it is stored") {
                val result = saver.save(png)

                Then("the answer is the public path of an object named after the image's content") {
                    result shouldBe CoverSaveResult.Stored("$PUBLIC_STORAGE_PATH/$BUCKET/$FOLDER/${sha256Hex(png.bytes)}.png")
                }

                Then("the domain accepts that path as a book's cover") {
                    result.shouldBeInstanceOf<CoverSaveResult.Stored>().path.isStoredCoverPath() shouldBe true
                }

                Then("that path serves the same bytes, as image/png, without a key") {
                    val served = serve(result.shouldBeInstanceOf<CoverSaveResult.Stored>().path)
                    served.status shouldBe 200
                    served.bytes.contentEquals(png.bytes) shouldBe true
                    served.contentType shouldBe "image/png"
                }
            }

            When("the same image is stored a second time") {
                val first = saver.save(png)
                val second = saver.save(png)

                Then("both saves succeed with the same path, and the folder holds that one file") {
                    val expected = CoverSaveResult.Stored("$PUBLIC_STORAGE_PATH/$BUCKET/$FOLDER/${sha256Hex(png.bytes)}.png")
                    first shouldBe expected
                    second shouldBe expected
                    client.storage.from(BUCKET).list(FOLDER).map { it.name } shouldContainExactly
                        listOf("${sha256Hex(png.bytes)}.png")
                }
            }
        }

        Given("a JPEG cover with other bytes") {
            When("it is stored") {
                val result = saver.save(jpeg)

                Then("it gets its own path, with the .jpg extension, served as image/jpeg") {
                    val path = result.shouldBeInstanceOf<CoverSaveResult.Stored>().path
                    path shouldNotBe "$PUBLIC_STORAGE_PATH/$BUCKET/$FOLDER/${sha256Hex(png.bytes)}.png"
                    path shouldBe "$PUBLIC_STORAGE_PATH/$BUCKET/$FOLDER/${sha256Hex(jpeg.bytes)}.jpg"
                    serve(path).contentType shouldBe "image/jpeg"
                }
            }
        }

        val coverSource = LocalCoverSource()
        beforeSpec { coverSource.start() }
        afterSpec { coverSource.stop() }

        Given("a cover the archiver copies from a source") {
            When("it is downloaded and stored") {
                val archiver = HttpCoverArchiver(
                    client = newCoverHttpClient(contact = "", timeout = 5.seconds),
                    saveCover = CoverImageSaver(saver::save),
                    timeout = 5.seconds,
                    // The test source is on this machine's loopback, which the SSRF check refuses: only it is allowed.
                    isSafeUrl = { url -> url.startsWith(coverSource.url("/")) },
                )
                val path = archiver.archive(coverSource.url("/png"))

                Then("its stored path serves the source's bytes, as image/png") {
                    path shouldBe "$PUBLIC_STORAGE_PATH/$BUCKET/$FOLDER/${sha256Hex(LOCAL_PNG)}.png"
                    val served = serve(checkNotNull(path))
                    served.status shouldBe 200
                    served.bytes.contentEquals(LOCAL_PNG) shouldBe true
                    served.contentType shouldBe "image/png"
                }
            }
        }

        Given("a storage that cannot take the image") {
            When("the bucket does not exist") {
                val result = SupabaseCoverImageSaver(client.storage.from("no-such-bucket"), FOLDER).save(png)

                Then("the answer is a failure, not an exception") {
                    result.shouldBeInstanceOf<CoverSaveResult.Failed>()
                }
            }

            When("the storage cannot be reached") {
                val unreachable = storageClient("http://127.0.0.1:1")
                val result = SupabaseCoverImageSaver(unreachable.storage.from(BUCKET), FOLDER).save(png)

                Then("the answer is a failure, not an exception") {
                    result.shouldBeInstanceOf<CoverSaveResult.Failed>()
                }
            }
        }
    }
}
