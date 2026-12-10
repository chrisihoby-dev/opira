package org.opira.scrapapi.scraper.adapters.outbound.google

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class GoogleBooksResponse(
    val kind: String?,
    val totalItems: Int?,
    val items: List<Volume>? = emptyList(),
)

@Serializable
data class Volume(
    val kind: String,
    val id: String,
    val etag: String,
    val selfLink: String,
    val volumeInfo: VolumeInfo? = null,
    val saleInfo: SaleInfo? = null,
    val accessInfo: AccessInfo? = null,
    val searchInfo: SearchInfo? = null,
)

@Serializable
data class VolumeInfo(
    val title: String? = null,
    val subtitle: String? = null,
    val authors: List<String>? = null,
    val publisher: String? = null,
    val publishedDate: String? = null,
    val description: String? = null,
    val industryIdentifiers: List<IndustryIdentifier>? = null,
    val readingModes: ReadingModes? = null,
    val pageCount: Int? = null,
    val printType: String? = null,
    val categories: List<String>? = null,
    val averageRating: Double? = null,
    val ratingsCount: Int? = null,
    val maturityRating: String? = null,
    val allowAnonLogging: Boolean? = null,
    val contentVersion: String? = null,
    val panelizationSummary: PanelizationSummary? = null,
    val imageLinks: ImageLinks? = null,
    val language: String? = null,
    val previewLink: String? = null,
    val infoLink: String? = null,
    val canonicalVolumeLink: String? = null,
)

@Serializable
data class IndustryIdentifier(
    val type: String,
    val identifier: String,
)

@Serializable
data class ReadingModes(
    val text: Boolean,
    val image: Boolean,
)

@Serializable
data class PanelizationSummary(
    val containsEpubBubbles: Boolean,
    val containsImageBubbles: Boolean,
)

@Serializable
data class ImageLinks(
    val smallThumbnail: String?,
    val thumbnail: String?,
)

@Serializable
data class SaleInfo(
    val country: String,
    val saleability: String,
    val isEbook: Boolean,
    val listPrice: Price? = null,
    val retailPrice: Price? = null,
    val buyLink: String? = null,
    val offers: List<Offer>? = null,
)

@Serializable
data class Price(
    val amount: Double,
    val currencyCode: String,
)

@Serializable
data class Offer(
    val finskyOfferType: Int,
    val listPrice: MicroPrice? = null,
    val retailPrice: MicroPrice? = null,
    val giftable: Boolean? = null,
)

@Serializable
data class MicroPrice(
    val amountInMicros: Long,
    val currencyCode: String,
)

@Serializable
data class AccessInfo(
    val country: String,
    val viewability: String,
    val embeddable: Boolean,
    val publicDomain: Boolean,
    val textToSpeechPermission: String,
    val epub: AvailabilityInfo?,
    val pdf: AvailabilityInfo?,
    val webReaderLink: String?,
    val accessViewStatus: String?,
    val quoteSharingAllowed: Boolean?,
)

@Serializable
data class AvailabilityInfo(
    val isAvailable: Boolean,
    val acsTokenLink: String? = null,
)

@Serializable
data class SearchInfo(
    val textSnippet: String?,
)

@Serializable
data class GoogleResponseError(
    @SerialName("error")
    val error: Error? = null
) {
    @Serializable
    data class Error(
        @SerialName("code")
        val code: Int? = null,
        @SerialName("errors")
        val errors: List<ErrorDetails?>? = null,
        @SerialName("message")
        val message: String? = null
    ) {
        @Serializable
        data class ErrorDetails(
            @SerialName("domain")
            val domain: String? = null,
            @SerialName("message")
            val message: String? = null,
            @SerialName("reason")
            val reason: String? = null
        )
    }
}
