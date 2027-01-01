package org.opira.book.adapters.outbound.notifications

import com.mongodb.client.MongoClients
import com.mongodb.client.model.Filters.eq
import com.mongodb.kotlin.client.coroutine.MongoDatabase
import io.kotest.assertions.nondeterministic.eventually
import io.kotest.core.extensions.install
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.extensions.testcontainers.TestContainerProjectExtension
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.ktor.client.plugins.resources.Resources
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.client.request.header
import io.ktor.client.request.put
import io.ktor.http.HttpHeaders.Authorization
import io.ktor.http.HttpStatusCode.Companion.OK
import io.ktor.server.application.Application
import io.ktor.server.plugins.di.dependencies
import io.ktor.server.testing.TestApplication
import io.ktor.websocket.Frame
import io.ktor.websocket.WebSocketSession
import io.ktor.websocket.close
import io.ktor.websocket.readText
import io.mockk.mockk
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.bson.Document
import org.opira.book.email
import org.opira.bookapi.application.adapters.inbound.configureNotificationRouting
import org.opira.bookapi.application.adapters.inbound.configureUserApiRouting
import org.opira.bookapi.application.adapters.outbound.auth.SupabaseAuthRepository
import org.opira.bookapi.application.adapters.outbound.persistence.model.MongoNotification
import org.opira.bookapi.application.adapters.outbound.persistence.model.MongoUserNotificationSettings
import org.opira.bookapi.infrastructure.config.configureContext
import org.opira.bookapi.infrastructure.config.configureNotificationChangeStream
import org.opira.bookapi.infrastructure.config.createMongoDatabase
import org.opira.common.utils.accessToken
import org.opira.common.utils.createTestConfig
import org.opira.common.utils.supabaseServiceRole
import org.opira.common.utils.supabaseSigningSecret
import org.opira.user.application.ports.inbound.notification.NotifyUserUseCase
import org.opira.user.application.ports.inbound.notification.invoke
import org.opira.user.application.ports.outbound.notification.PushNotificationSender
import org.opira.user.domain.core.SignupSuccess
import org.testcontainers.containers.GenericContainer
import org.testcontainers.utility.DockerImageName

private const val MONGO_PORT = 27017
private const val START_REPLICA_SET =
    "rs.initiate({_id:'rs0',members:[{_id:0,host:'localhost:27017'}]}); while (!db.hello().isWritablePrimary) sleep(50)"

/** The user of [accessToken]. */
private const val USER_ID = "some-subject"

/** Long enough for a second copy to arrive: both came within a few milliseconds. */
private val SECOND_COPY_WAIT = 1.seconds
private val ARRIVAL_WAIT = 10.seconds

/** One instance of the book API, with its own connections, on the database the other instances use too. */
private class Instance(mongoUrl: String, database: MongoDatabase) {
    val pushes = CopyOnWriteArrayList<String>()
    private lateinit var application: Application

    val server = TestApplication {
        environment { config = createTestConfig(mongoUrl, supabaseServiceRole, supabaseSigningSecret) }
        application {
            this@Instance.application = this
            dependencies.provide { database }
            dependencies.provide { mockk<SupabaseAuthRepository>(relaxed = true) }
            dependencies.provide<PushNotificationSender> {
                PushNotificationSender { _, notification, _ -> pushes.add(notification.id) }
            }
            configureContext(signupHandler = { _, _, _, _ -> SignupSuccess("id", email("reader@example.com")) })
            configureNotificationRouting()
            configureUserApiRouting()
            configureNotificationChangeStream()
        }
    }

    val client = server.createClient {
        install(WebSockets)
        install(Resources)
    }

    suspend fun notifyUser(text: String) {
        val notify: NotifyUserUseCase by application.dependencies
        notify(USER_ID, text)
    }
}

/** A phone connected to [instance]: what it receives, in order. */
private class Phone(private val session: WebSocketSession) {
    private val frames = CopyOnWriteArrayList<String>()

    init {
        session.launch { for (frame in session.incoming) if (frame is Frame.Text) frames += frame.readText() }
    }

    fun idsOf(text: String): List<String> = frames.map { Json.parseToJsonElement(it).jsonObject }
        .filter { it["text"]?.jsonPrimitive?.content == text }
        .map { it.getValue("id").jsonPrimitive.content }

    suspend fun waitFor(text: String): List<String> {
        eventually(ARRIVAL_WAIT) { idsOf(text).isNotEmpty() shouldBe true }
        delay(SECOND_COPY_WAIT)
        return idsOf(text)
    }

    suspend fun disconnect() = session.close()
}

class LiveNotificationsTest : BehaviorSpec({

    // The stream exists only on a replica set.
    val container = GenericContainer(DockerImageName.parse("mongo:latest"))
        .withCommand("--replSet", "rs0", "--bind_ip_all")
        .withExposedPorts(MONGO_PORT)
    install(TestContainerProjectExtension(container))
    container.execInContainer("mongosh", "--quiet", "--eval", START_REPLICA_SET)

    val mongoUrl = "mongodb://${container.host}:${container.getMappedPort(MONGO_PORT)}/?directConnection=true"
    val admin = MongoClients.create(mongoUrl)
    val adminDatabase = admin.getDatabase("admin")

    val database = createMongoDatabase(mongoUrl, "live-notifications")
    val notifications = database.getCollection<MongoNotification>("notifications")
    val first = Instance(mongoUrl, database)
    val second = Instance(mongoUrl, database)

    /** The streams MongoDB knows. */
    fun streamIds(): Set<Long> = adminDatabase
        .aggregate(listOf(Document("\$currentOp", Document("idleCursors", true))))
        .filter { "\$changeStream" in it.toJson() }
        .mapNotNullTo(mutableSetOf()) { it.get("cursor", Document::class.java)?.getLong("cursorId") }

    suspend fun storedIdOf(text: String): String? = notifications.find(eq("text", text)).firstOrNull()?.notificationId

    suspend fun phoneOn(instance: Instance): Phone {
        val session = instance.client.webSocketSession("/notifications/stream") { header(Authorization, "Bearer $accessToken") }
        val presence = database.getCollection<Document>("user_presence")
        eventually(ARRIVAL_WAIT) { presence.find(eq("userId", USER_ID)).firstOrNull().shouldNotBeNull() }
        delay(100.milliseconds)
        return Phone(session)
    }

    afterSpec {
        first.server.stop()
        second.server.stop()
        admin.close()
    }

    Given("two instances of the book API, and a user who allows pushes and whose phone is connected to the first") {
        first.server.start()
        second.server.start()
        eventually(ARRIVAL_WAIT) { streamIds() shouldHaveSize 2 }
        database.getCollection<MongoUserNotificationSettings>("notification_settings")
            .insertOne(MongoUserNotificationSettings(userId = USER_ID, fcmToken = "a-phone"))
        val phone = phoneOn(first)

        When("the first instance notifies them") {
            first.notifyUser("from the first")
            val received = phone.waitFor("from the first")

            Then("the phone gets it once, under the id it is stored with") {
                received shouldContainExactly listOfNotNull(storedIdOf("from the first"))
            }

            Then("that id marks it as read") {
                val answer = first.client.put("/users/notifications/${received.first()}/read") {
                    header(Authorization, "Bearer $accessToken")
                }
                answer.status shouldBe OK
            }
        }

        When("the second instance notifies them") {
            second.notifyUser("from the second")
            val received = phone.waitFor("from the second")

            Then("the phone gets it once too, under the id it is stored with") {
                received shouldContainExactly listOfNotNull(storedIdOf("from the second"))
            }

            Then("no push is sent: they are online") {
                second.pushes.shouldBeEmpty()
            }
        }

        When("they close the app, and the first instance notifies them") {
            phone.disconnect()
            eventually(ARRIVAL_WAIT) { database.getCollection<Document>("user_presence").find().firstOrNull().shouldBeNull() }
            first.notifyUser("app closed")

            Then("they get a push") {
                first.pushes shouldContainExactly listOfNotNull(storedIdOf("app closed"))
            }
        }
    }
})
