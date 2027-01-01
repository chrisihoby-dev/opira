package org.opira.bookapi.infrastructure.config

import com.mongodb.MongoClientSettings
import com.mongodb.kotlin.client.coroutine.MongoClient
import com.mongodb.kotlin.client.coroutine.MongoDatabase
import org.bson.BsonReader
import org.bson.BsonWriter
import org.bson.codecs.Codec
import org.bson.codecs.DecoderContext
import org.bson.codecs.EncoderContext
import org.bson.codecs.configuration.CodecProvider
import org.bson.codecs.configuration.CodecRegistries
import org.bson.codecs.configuration.CodecRegistry
import kotlin.time.Instant

import com.mongodb.event.CommandListener
import com.mongodb.event.CommandFailedEvent
import com.mongodb.event.CommandStartedEvent
import com.mongodb.event.CommandSucceededEvent
import co.touchlab.kermit.Logger
import java.util.concurrent.TimeUnit
import com.mongodb.ConnectionString
import org.opira.bookapi.infrastructure.db.DatabaseMigrationRunner

/**
 * BSON codec for [kotlin.time.Instant].
 *
 * Stores instants as BSON DateTime (milliseconds since epoch), identical wire format
 * to [java.time.Instant] so existing data in MongoDB is read back correctly.
 */
private class KotlinInstantCodec : Codec<Instant> {
    override fun getEncoderClass(): Class<Instant> = Instant::class.java

    override fun encode(writer: BsonWriter, value: Instant, encoderContext: EncoderContext) {
        writer.writeDateTime(value.toEpochMilliseconds())
    }

    override fun decode(reader: BsonReader, decoderContext: DecoderContext): Instant =
        Instant.fromEpochMilliseconds(reader.readDateTime())
}

/**
 * [CodecProvider] that supplies [KotlinInstantCodec] for [kotlin.time.Instant].
 */
private object KotlinInstantCodecProvider : CodecProvider {
    @Suppress("UNCHECKED_CAST")
    override fun <T : Any> get(clazz: Class<T>, registry: CodecRegistry): Codec<T>? =
        if (clazz == Instant::class.java) KotlinInstantCodec() as Codec<T> else null
}

private const val SLOW_QUERY_THRESHOLD_MS = 200L

class SlowQueryMongoListener(private val thresholdMs: Long = SLOW_QUERY_THRESHOLD_MS) : CommandListener {
    private val logger = Logger.withTag("MongoSlowQuery")

    override fun commandStarted(event: CommandStartedEvent) {
        logger.d { "Command started: [${event.commandName}] in database '${event.databaseName}'" }
    }

    override fun commandSucceeded(event: CommandSucceededEvent) {
        val durationMs = event.getElapsedTime(TimeUnit.MILLISECONDS)
        if (durationMs > thresholdMs) {
            logger.w { "Slow query detected: [${event.commandName}] took ${durationMs}ms in database '${event.databaseName}'" }
        }
    }

    override fun commandFailed(event: CommandFailedEvent) {
        val durationMs = event.getElapsedTime(TimeUnit.MILLISECONDS)
        if (durationMs > thresholdMs) {
            logger.w {
                "Slow query failed: [${event.commandName}] took ${durationMs}ms in database '${event.databaseName}' before failing"
            }
        }
    }
}

/**
 * Builds a [MongoClientSettings] that includes the [KotlinInstantCodecProvider]
 * in the codec registry alongside the default Kotlin driver codecs.
 */
fun buildMongoClientSettings(connectionString: String): MongoClientSettings {
    val defaultSettings = MongoClientSettings.builder()
        .applyConnectionString(ConnectionString(connectionString))
        .addCommandListener(SlowQueryMongoListener(SLOW_QUERY_THRESHOLD_MS))
        .build()

    val augmentedRegistry = CodecRegistries.fromRegistries(
        CodecRegistries.fromProviders(KotlinInstantCodecProvider),
        defaultSettings.codecRegistry
    )

    return MongoClientSettings.builder(defaultSettings)
        .codecRegistry(augmentedRegistry)
        .build()
}

fun createMongoClient(connectionString: String): MongoClient =
    MongoClient.create(buildMongoClientSettings(connectionString))

/**
 * Creates a [MongoDatabase] with [kotlin.time.Instant] codec support after executing pending Flamingock migrations.
 *
 * @param closeWhenStopped Receives the client, which [MongoDatabase] neither closes nor gives back.
 */
fun createMongoDatabase(
    connectionString: String,
    databaseName: String,
    runMigrations: Boolean = true,
    closeWhenStopped: (AutoCloseable) -> Unit = {}
): MongoDatabase {
    if (runMigrations) {
        DatabaseMigrationRunner.runMigrations(connectionString, databaseName)
    }
    return createMongoClient(connectionString).also(closeWhenStopped).getDatabase(databaseName)
}

