package org.opira.common.config

import kotlinx.serialization.json.Json
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.polymorphic
import kotlinx.serialization.modules.subclass
import org.opira.common.adapters.outbound.book.dtos.BookSearchErrorDto
import org.opira.common.adapters.outbound.book.dtos.BookSearchResponse
import org.opira.common.adapters.outbound.book.dtos.ErroneousBookSearchResponse
import org.opira.common.adapters.outbound.book.dtos.SearchResponse
import org.opira.common.dtos.AiFixResponse
import org.opira.common.dtos.AiFixResponse.AiFixFailureResponse
import org.opira.common.dtos.AiFixResponse.AiFixSuccessResponse
import org.opira.common.dtos.CollectedBookDto

/**
 * Shared Kotlinx Serialization `Json` configuration for API payloads.
 *
 * - Ignores unknown keys and is lenient for robust client handling.
 * - Uses the discriminator field `type` to support polymorphic responses.
 * - Registers subclasses for the sealed transport interface [SearchResponse].
 */
val apiJsonConfig = Json {
    encodeDefaults = true
    prettyPrint = true
    isLenient = true
    ignoreUnknownKeys = true
    classDiscriminator = "type"
    serializersModule = SerializersModule {

        polymorphic(SearchResponse::class) {
            subclass(BookSearchResponse::class)
            subclass(ErroneousBookSearchResponse::class)
            subclass(BookSearchErrorDto::class)
        }

        polymorphic(AiFixResponse::class) {
            subclass(AiFixSuccessResponse::class)
            subclass(AiFixFailureResponse::class)
        }

        polymorphic(CollectedBookDto::class) {
            subclass(CollectedBookDto.ScrapedBook::class)
            subclass(CollectedBookDto.ApiBook::class)
            subclass(CollectedBookDto.Error::class)
        }
    }
}
