package com.dgmltn.shiphappens.source.swiftx

import com.dgmltn.shiphappens.domain.TrackingEvent
import com.dgmltn.shiphappens.domain.TrackingSnapshot
import com.dgmltn.shiphappens.source.webview.assembleSnapshot
import kotlin.time.Instant
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.UtcOffset
import kotlinx.datetime.toInstant
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable private data class SwiftxEnvelope(val data: SwiftxData? = null)

@Serializable
private data class SwiftxData(val getOfficialWebsiteTrackingInfoBatch: SwiftxBatch? = null)

@Serializable private data class SwiftxBatch(val results: List<SwiftxResult> = emptyList())

@Serializable
private data class SwiftxResult(
    val success: Boolean? = null,
    val message: String? = null,
    val unlockStatus: String? = null,
    val statusUpdatedAt: String? = null,
    val statusUpdatedGmtOffset: String? = null,
    val basicEventList: List<SwiftxBasicEvent>? = null,
    val basicEventOmitted: Boolean? = null,
    val trackingEventList: List<SwiftxEvent>? = null,
)

@Serializable
private data class SwiftxEvent(
    val event: String? = null,
    val description: String? = null,
    val localTime: String? = null,
    val localGmtOffset: String? = null,
    val location: String? = null,
    val iso3166Cc: String? = null,
    val iso3166Sc: String? = null,
    val cityUppercase: String? = null,
)

@Serializable
private data class SwiftxBasicEvent(
    val description: String? = null,
    val event: String? = null,
)

/**
 * Maps swiftx-express.com's `GetOfficialWebsiteTrackingInfoBatch` GraphQL response to a
 * [TrackingSnapshot]. Without the recipient's phone digits the site only unlocks the "basic" view:
 * the steps reached, newest first, with no times or places, plus the time of the newest step. So
 * the newest step is the one event, and older steps are left out rather than given invented times;
 * the snapshot says the digits would show more.
 *
 * With the digits the result carries `trackingEventList`, each scan with its local time and place,
 * newest first.
 */
object SwiftxApiParser {
    private val json = Json { ignoreUnknownKeys = true }

    /** True when the site says it has no shipment under the number. */
    fun isNotFound(body: String): Boolean = result(body)?.success == false

    fun parse(body: String): TrackingSnapshot? {
        val result = result(body)?.takeIf { it.success == true } ?: return null
        val scans = result.trackingEventList.orEmpty().mapNotNull { it.toTrackingEvent() }
        if (scans.isNotEmpty()) {
            return assembleSnapshot(
                vocabulary = SWIFTX_VOCABULARY,
                headline = scans.maxBy { it.timestamp }.description,
                events = scans,
            )
        }
        val newest = result.basicEventList.orEmpty().firstOrNull { !it.description.isNullOrBlank() }
        val updatedAt = parseUpdatedAt(result.statusUpdatedAt, result.statusUpdatedGmtOffset)
        val events =
            listOfNotNull(
                newest
                    ?.takeIf { updatedAt != null }
                    ?.let {
                        TrackingEvent(
                            timestamp = updatedAt!!,
                            description = it.description!!,
                            status = it.classify(),
                        )
                    }
            )
        return assembleSnapshot(
                vocabulary = SWIFTX_VOCABULARY,
                headline = newest?.description,
                events = events,
                statusFallback = newest?.classify(),
            )
            .copy(
                wantsPhoneLast4 = result.unlockStatus == "BASIC" && result.basicEventOmitted == true
            )
    }

    private fun SwiftxEvent.toTrackingEvent(): TrackingEvent? {
        val text = description?.takeIf { it.isNotBlank() } ?: return null
        return TrackingEvent(
            timestamp = parseUpdatedAt(localTime, localGmtOffset) ?: return null,
            description = text,
            location = place(),
            status =
                SWIFTX_VOCABULARY.classify(text)
                    ?: event?.let { SWIFTX_VOCABULARY.classifyToken(it) },
        )
    }

    /**
     * "San Diego, CA" from the city and region, the country standing in for a missing region. A
     * scan the system made rather than a facility (the label) names its city "SYSTEM".
     */
    private fun SwiftxEvent.place(): String? {
        if (cityUppercase.equals("SYSTEM", ignoreCase = true)) return null
        val city =
            cityUppercase
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.lowercase()
                ?.split(' ')
                ?.joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
        val region =
            iso3166Sc?.trim()?.substringAfter('-')?.takeIf { it.isNotEmpty() }
                ?: iso3166Cc?.trim()?.takeIf { it.isNotEmpty() }
        return when {
            city != null && region != null -> "$city, $region"
            city != null -> city
            else -> location?.trim()?.takeIf { it.isNotEmpty() }
        }
    }

    private fun result(body: String): SwiftxResult? = runCatching {
        json.decodeFromString<SwiftxEnvelope>(body)
    }
        .getOrNull()
        ?.data
        ?.getOfficialWebsiteTrackingInfoBatch
        ?.results
        ?.firstOrNull()

    private fun SwiftxBasicEvent.classify() =
        SWIFTX_VOCABULARY.classify(description)
            ?: event?.let { SWIFTX_VOCABULARY.classifyToken(it) }

    /** "2026-12-11 07:44:42" with "GMT-08:00". */
    private fun parseUpdatedAt(local: String?, gmtOffset: String?): Instant? {
        val dateTime =
            local?.trim()?.replace(' ', 'T')?.let {
                runCatching { LocalDateTime.parse(it) }.getOrNull()
            } ?: return null
        val offset =
            gmtOffset?.trim()?.removePrefix("GMT")?.let {
                runCatching { UtcOffset.parse(it) }.getOrNull()
            } ?: return null
        return dateTime.toInstant(offset)
    }
}
