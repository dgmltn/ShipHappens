package com.dgmltn.shiphappens.source.api

import com.dgmltn.shiphappens.domain.Carrier
import com.dgmltn.shiphappens.domain.TrackingSnapshot

data class SourceDescriptor(
    val id: String,
    val displayName: String,
    val accentColorHex: String? = null,
    /** False for stub sources that declare themselves but don't actually fetch live data yet. */
    val implemented: Boolean = true,
)

enum class FailureReason {
    AUTH,
    NETWORK,
    NOT_FOUND,
    RATE_LIMITED,
    UNKNOWN,
}

sealed interface SourceResult<out T> {
    data class Success<T>(val value: T) : SourceResult<T>

    data class Failure(val reason: FailureReason, val message: String? = null) :
        SourceResult<Nothing>
}

interface TrackingSource {
    val descriptor: SourceDescriptor

    /** Cheap, local-only recognition. Null = "not mine / don't know". */
    fun detectCarrier(trackingNumber: String): Carrier?

    /**
     * Implementations should return [SourceResult.Failure] rather than throwing; the repository
     * additionally guards against thrown exceptions. [phoneLast4] is the recipient's phone digits
     * when the user gave them for this parcel; a source whose carrier has no use for them ignores
     * them.
     */
    suspend fun track(
        trackingNumber: String,
        carrier: Carrier?,
        phoneLast4: String? = null,
    ): SourceResult<TrackingSnapshot>
}
