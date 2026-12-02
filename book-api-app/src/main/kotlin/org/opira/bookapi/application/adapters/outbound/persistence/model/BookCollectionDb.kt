package org.opira.bookapi.application.adapters.outbound.persistence.model

import org.bson.codecs.pojo.annotations.BsonId
import org.bson.types.ObjectId


data class BookCollectionDb(
    @BsonId val id: ObjectId = ObjectId.get(),
    val source: BookSource = BookSource.SCRAP,
    val brut: BrutBook
)
