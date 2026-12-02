package org.opira.bookapi.application.adapters.outbound.persistence.model

import kotlin.time.Clock
import kotlin.time.Instant
import org.bson.codecs.pojo.annotations.BsonId
import org.bson.types.ObjectId

data class MongoUser(
    @BsonId val id: ObjectId = ObjectId.get(),
    val username: String? = null,
    val email: String,
    val firstName: String? = null,
    val lastName: String? = null,
    val profilePicture: String? = null,
    val authUserId: String,
    val createdAt: Instant? = Clock.System.now(),
    val lastLoginDate: Instant? = Clock.System.now(),
    val updatedAt: Instant? = Clock.System.now(),
    val emailVerified: Boolean,
    val lastIp: String? = null,
    val roles: List<String> = emptyList(),
    val phoneNumber: String? = null,
    val address: String? = null,

)
