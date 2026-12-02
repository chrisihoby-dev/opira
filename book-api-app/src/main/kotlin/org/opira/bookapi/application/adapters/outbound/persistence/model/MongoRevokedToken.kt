package org.opira.bookapi.application.adapters.outbound.persistence.model

import kotlin.time.Clock.System.now
import kotlin.time.Instant
import org.bson.codecs.pojo.annotations.BsonId
import org.bson.types.ObjectId

data class MongoRevokedToken(
    @BsonId val id: ObjectId = ObjectId.get(),
    val tokenHash: String,
    val userId: String,
    val expiresAt: Instant,
    val revokedAt: Instant = now(),
)
