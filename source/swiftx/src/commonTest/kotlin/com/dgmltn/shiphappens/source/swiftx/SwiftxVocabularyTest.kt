package com.dgmltn.shiphappens.source.swiftx

import com.dgmltn.shiphappens.domain.TrackingStatus
import com.dgmltn.shiphappens.source.webview.DomRaw
import com.dgmltn.shiphappens.source.webview.PageOutcome
import com.dgmltn.shiphappens.source.webview.resolveTrackerPage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

// Card strings verbatim from swiftx-express.com/track (live 2026-12-12).
class SwiftxVocabularyTest {
    private fun statusOf(text: String) =
        (resolveTrackerPage(DomRaw(kind = "tracker", statusText = text), SWIFTX_PAGE)
                as PageOutcome.Tracking)
            .snapshot
            .status

    @Test
    fun result_card_headlines_classify() {
        assertEquals(TrackingStatus.OUT_FOR_DELIVERY, statusOf("Out for Delivery"))
        assertEquals(
            TrackingStatus.IN_TRANSIT,
            statusOf("Parcel signed at carrier's sorting center"),
        )
        assertEquals(TrackingStatus.LABEL_CREATED, statusOf("Shipping Label Created"))
    }

    @Test
    fun not_found_card_is_not_found() {
        assertIs<PageOutcome.NotFound>(
            resolveTrackerPage(
                DomRaw(kind = "tracker", pageText = "Tracking Not Found Order not found."),
                SWIFTX_PAGE,
            )
        )
    }

    @Test
    fun a_page_without_a_result_card_is_empty() {
        assertIs<PageOutcome.Empty>(resolveTrackerPage(DomRaw(kind = "tracker"), SWIFTX_PAGE))
    }
}
