package com.dgmltn.shiphappens.source.swiftx

import com.dgmltn.shiphappens.domain.TrackingStatus
import com.dgmltn.shiphappens.source.webview.DomRaw
import com.dgmltn.shiphappens.source.webview.testing.SpecSamples
import com.dgmltn.shiphappens.source.webview.testing.WebSourceContract
import com.dgmltn.shiphappens.source.webview.testing.WebSpecContract
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.test.runTest

class SwiftxContractTest {
    @Test
    fun spec_contract() =
        WebSpecContract.verify(
            SwiftxWebSpec,
            SpecSamples(
                trackingNumber = "SWX123456789012345678",
                capturedApiUrl = "https://swiftx-express.com/api/graphql",
                uncapturedUrls =
                    listOf(
                        "https://swiftx-express.com/api/public/customer-service/cs-config?lang=en",
                        "https://swiftx-express.com/track?trackingNumber=SWX123456789012345678",
                    ),
                notFound =
                    listOf(
                        DomRaw(kind = "tracker", pageText = "Tracking Not Found Order not found.")
                    ),
                apiBody =
                    """{"data":{"getOfficialWebsiteTrackingInfoBatch":{"results":[{"success":true,""" +
                        """"basicEventList":[{"description":"Out for Delivery","event":"OUT_FOR_DELIVERY"}]}]}}}""" to
                        TrackingStatus.OUT_FOR_DELIVERY,
            ),
        )

    @Test
    fun source_contract() =
        WebSourceContract.verify(
            SwiftxWebSpec,
            claims = listOf("SWX123456789012345678", "swx 1234-5678-9012-345"),
            rejects = listOf("1Z999AA10123456784", "TBA333593378975", "SWX12345678901"),
        )

    @Test
    fun track_fails_without_a_scraper() = runTest {
        WebSourceContract.verifyTrackFailsWithoutScraper(SwiftxWebSpec, "SWX123456789012345678")
    }

    @Test
    fun tracking_url_opens_the_lookup_for_the_normalized_number() {
        assertEquals(
            "https://swiftx-express.com/track?trackingNumber=SWX123456789012345678",
            SwiftxWebSpec.trackingUrl("swx 1234-5678-9012-345678"),
        )
    }
}
