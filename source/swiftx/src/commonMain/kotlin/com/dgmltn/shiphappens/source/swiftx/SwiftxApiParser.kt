package com.dgmltn.shiphappens.source.swiftx

import com.dgmltn.shiphappens.domain.TrackingEvent
import com.dgmltn.shiphappens.domain.TrackingSnapshot
import com.dgmltn.shiphappens.source.webview.assembleSnapshot
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.UtcOffset
import kotlinx.datetime.toInstant
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.time.Instant

@Serializable private data class SwiftxEnvelope(val data: SwiftxData? = null)

@Serializable private data class SwiftxData(val getOfficialWebsiteTrackingInfoBatch: SwiftxBatch? = null)

@Serializable private data class SwiftxBatch(val results: List<SwiftxResult> = emptyList())

@Serializable private data class SwiftxResult(
    val success: Boolean? = null,
    val message: String? = null,
    val statusUpdatedAt: String? = null,
    val statusUpdatedGmtOffset: String? = null,
    val basicEventList: List<SwiftxBasicEvent>? = null,
)

@Serializable private data class SwiftxBasicEvent(
    val description: String? = null,
    val event: String? = null,
)

/**
 * Maps swiftx-express.com's `GetOfficialWebsiteTrackingInfoBatch` GraphQL response to a
 * [TrackingSnapshot]. Without the recipient's phone digits the site only unlocks the "basic"
 * view: the steps reached, newest first, with no times or places, plus the time of the newest
 * step. So the newest step is the one event, and older steps are left out rather than given
 * invented times.
 */
object SwiftxApiParser {
    private val json = Json { ignoreUnknownKeys = true }

    /** True when the site says it has no shipment under the number. */
    fun isNotFound(body: String): Boolean = result(body)?.success == false

    fun parse(body: String): TrackingSnapshot? {
        val result = result(body)?.takeIf { it.success == true } ?: return null
        val newest = result.basicEventList.orEmpty().firstOrNull { !it.description.isNullOrBlank() }
        val updatedAt = parseUpdatedAt(result.statusUpdatedAt, result.statusUpdatedGmtOffset)
        val events = listOfNotNull(
            newest?.takeIf { updatedAt != null }?.let {
                TrackingEvent(
                    timestamp = updatedAt!!,
                    description = it.description!!,
                    status = it.classify(),
                )
            },
        )
        return assembleSnapshot(
            vocabulary = SWIFTX_VOCABULARY,
            headline = newest?.description,
            events = events,
            statusFallback = newest?.classify(),
        )
    }

    private fun result(body: String): SwiftxResult? =
        runCatching { json.decodeFromString<SwiftxEnvelope>(body) }.getOrNull()
            ?.data?.getOfficialWebsiteTrackingInfoBatch?.results?.firstOrNull()

    private fun SwiftxBasicEvent.classify() =
        SWIFTX_VOCABULARY.classify(description) ?: event?.let { SWIFTX_VOCABULARY.classifyToken(it) }

    /** "2026-12-11 07:44:42" with "GMT-08:00". */
    private fun parseUpdatedAt(local: String?, gmtOffset: String?): Instant? {
        val dateTime = local?.trim()?.replace(' ', 'T')
            ?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() } ?: return null
        val offset = gmtOffset?.trim()?.removePrefix("GMT")
            ?.let { runCatching { UtcOffset.parse(it) }.getOrNull() } ?: return null
        return dateTime.toInstant(offset)
    }
}
