package org.opira.bookapi.application.adapters.outbound.persistence.model

import kotlin.time.Clock
import kotlin.time.Instant
import org.bson.codecs.pojo.annotations.BsonId
import org.bson.types.ObjectId

data class MongoUserNotificationSettings(
    @BsonId val id: ObjectId = ObjectId.get(),
    val userId: String,
    val fcmToken: String? = null,
    val isPushEnabled: Boolean = true,
    val platform: String = "android",
    val lastUpdated: Instant = Clock.System.now()
)
