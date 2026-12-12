package com.dgmltn.shiphappens.source.swiftx

import com.dgmltn.shiphappens.domain.TrackingStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

// swiftx-express.com /api/graphql GetOfficialWebsiteTrackingInfoBatch responses (live 2026-12-12),
// number replaced with a fabricated one of the same shape.
class SwiftxApiParserTest {
    private fun envelope(result: String) =
        """{"data":{"getOfficialWebsiteTrackingInfoBatch":{"success":true,"message":"","errorCode":null,"results":[$result]}}}"""

    private val outForDelivery = envelope(
        """{"success":true,"message":"","errorCode":null,"trackingNo":"SWX123456789012345678","unlockStatus":"BASIC",""" +
            """"progressStep":4,"statusUpdatedAt":"2026-12-11 07:44:42","statusUpdatedGmtOffset":"GMT-08:00",""" +
            """"phoneCheckFailed":null,"podAvailable":false,"basicEventList":[""" +
            """{"description":"Out for Delivery","event":"OUT_FOR_DELIVERY"},""" +
            """{"description":"Parcel signed at carrier's sorting center","event":"SORTING_CENTER_SIGNED_SCAN"},""" +
            """{"description":"Shipping Label Created","event":"CREATED"}],""" +
            """"basicEventOmitted":true,"trackingEventList":[]}""",
    )

    private val notFound = envelope(
        """{"success":false,"message":"Order not found.","errorCode":null,"trackingNo":"SWX000000000000000001",""" +
            """"unlockStatus":null,"progressStep":null,"statusUpdatedAt":null,"statusUpdatedGmtOffset":null,""" +
            """"phoneCheckFailed":null,"podAvailable":null,"basicEventList":null,"basicEventOmitted":null,"trackingEventList":[]}""",
    )

    @Test fun basic_result_reads_the_newest_step_as_the_status() {
        assertEquals(TrackingStatus.OUT_FOR_DELIVERY, SwiftxApiParser.parse(outForDelivery)!!.status)
    }

    @Test fun only_the_newest_step_becomes_an_event_because_only_it_has_a_time() {
        val event = SwiftxApiParser.parse(outForDelivery)!!.events.single()
        assertEquals("Out for Delivery", event.description)
        assertEquals(Instant.parse("2026-12-11T15:44:42Z"), event.timestamp)
        assertEquals(TrackingStatus.OUT_FOR_DELIVERY, event.status)
    }

    @Test fun every_basic_step_classifies() {
        val step = { code: String, description: String ->
            val body = envelope(
                """{"success":true,"statusUpdatedAt":"2026-12-10 09:00:00","statusUpdatedGmtOffset":"GMT-08:00",""" +
                    """"basicEventList":[{"description":"$description","event":"$code"}],"trackingEventList":[]}""",
            )
            SwiftxApiParser.parse(body)!!.status
        }
        assertEquals(TrackingStatus.LABEL_CREATED, step("CREATED", "Shipping Label Created"))
        assertEquals(TrackingStatus.IN_TRANSIT, step("SORTING_CENTER_SIGNED_SCAN", "Parcel signed at carrier's sorting center"))
        assertEquals(TrackingStatus.OUT_FOR_DELIVERY, step("OUT_FOR_DELIVERY", "Out for Delivery"))
    }

    @Test fun a_missing_update_time_keeps_the_status_and_drops_the_event() {
        val body = envelope("""{"success":true,"basicEventList":[{"description":"Out for Delivery","event":"OUT_FOR_DELIVERY"}]}""")
        val snapshot = SwiftxApiParser.parse(body)!!
        assertEquals(TrackingStatus.OUT_FOR_DELIVERY, snapshot.status)
        assertTrue(snapshot.events.isEmpty())
    }

    @Test fun unknown_number_is_not_found_not_tracking() {
        assertNull(SwiftxApiParser.parse(notFound))
        assertTrue(SwiftxApiParser.isNotFound(notFound))
        assertFalse(SwiftxApiParser.isNotFound(outForDelivery))
    }

    @Test fun other_graphql_traffic_is_ignored() {
        val news = """{"data":{"websiteHomeContents":[{"slug":"pq5jpxge","contentType":"NEWS"}]}}"""
        val visit = """{"data":{"reportWebsiteVisitEvent":true}}"""
        for (body in listOf(news, visit, "not json")) {
            assertNull(SwiftxApiParser.parse(body))
            assertFalse(SwiftxApiParser.isNotFound(body))
        }
    }
}
