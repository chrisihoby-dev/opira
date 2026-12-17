package org.opira.book.adapters.outbound.persistence

import io.kotest.core.extensions.install
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.extensions.testcontainers.TestContainerProjectExtension
import io.kotest.matchers.shouldBe
import org.opira.bookapi.application.adapters.outbound.persistence.MongoTokenRevocationRepository
import org.opira.bookapi.infrastructure.config.createMongoClient
import org.opira.bookapi.infrastructure.config.createMongoDatabase
import org.testcontainers.containers.GenericContainer
import org.testcontainers.utility.DockerImageName

private const val MONGO_PORT = 27017
private const val TEST_DB_NAME = "revocation-test-db"
private const val TEST_TOKEN_HASH = "sha256-hash-sample-token"
private const val OTHER_TOKEN_HASH = "sha256-hash-other-token"
private const val TEST_USER_ID = "user-abc-123"
private const val TEST_EXPIRATION = 1726763600L

class MongoTokenRevocationRepositoryTest : BehaviorSpec({

    val mongoDBContainer = GenericContainer(DockerImageName.parse("mongo:latest"))
        .withExposedPorts(MONGO_PORT)

    install(TestContainerProjectExtension(mongoDBContainer))

    val mongoHost = mongoDBContainer.host
    val mongoPort = mongoDBContainer.getMappedPort(MONGO_PORT)
    val mongoConnectionString = "mongodb://$mongoHost:$mongoPort"
    val mongoDatabase = createMongoDatabase(mongoConnectionString, TEST_DB_NAME)
    val revocationRepository = MongoTokenRevocationRepository(mongoDatabase)

    afterEach {
        revocationRepository.deleteAll()
    }

    Given("a MongoTokenRevocationRepository") {

        When("checking an unrevoked token") {
            val isRevoked = revocationRepository.invoke(TEST_TOKEN_HASH)

            Then("it should return false") {
                isRevoked shouldBe false
            }
        }

        When("revoking a token") {
            revocationRepository.invoke(
                tokenHash = TEST_TOKEN_HASH,
                userId = TEST_USER_ID,
                expiresAtEpochSeconds = TEST_EXPIRATION
            )

            Then("isRevoked should return true for that token") {
                revocationRepository.invoke(TEST_TOKEN_HASH) shouldBe true
            }

            Then("isRevoked should return false for an unrevoked token") {
                revocationRepository.invoke(OTHER_TOKEN_HASH) shouldBe false
            }
        }

        When("deleting all revoked tokens") {
            revocationRepository.invoke(
                tokenHash = TEST_TOKEN_HASH,
                userId = TEST_USER_ID,
                expiresAtEpochSeconds = TEST_EXPIRATION
            )
            val deleteResult = revocationRepository.deleteAll()

            Then("it should return true and the token should no longer be revoked") {
                deleteResult shouldBe true
                revocationRepository.invoke(TEST_TOKEN_HASH) shouldBe false
            }
        }

        When("the database cannot be reached") {
            // A database whose client is already closed: every operation on it raises.
            val unreachable = createMongoClient(mongoConnectionString).let { client ->
                client.getDatabase(TEST_DB_NAME).also { client.close() }
            }
            val isRevoked = MongoTokenRevocationRepository(unreachable).invoke(TEST_TOKEN_HASH)

            Then("it cannot tell, and says so instead of answering not revoked") {
                isRevoked shouldBe null
            }
        }
    }
})
