package org.opira.bookapi.application.adapters.outbound.persistence.model

import kotlin.time.Clock.System.now
import kotlin.time.Instant
import org.bson.codecs.pojo.annotations.BsonId
import org.bson.types.ObjectId

data class MongoUserPresence(
    @BsonId val id: ObjectId = ObjectId.get(),
    val userId: String,
    val connectionId: String,
    val connectedAt: Instant = now(),
    val lastHeartbeat: Instant = now()
)
