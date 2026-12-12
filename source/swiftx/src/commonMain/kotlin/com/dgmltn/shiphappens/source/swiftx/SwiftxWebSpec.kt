package com.dgmltn.shiphappens.source.swiftx

import com.dgmltn.shiphappens.domain.WellKnownCarriers
import com.dgmltn.shiphappens.domain.normalizeTracking
import com.dgmltn.shiphappens.source.webview.StatusKeywords
import com.dgmltn.shiphappens.source.webview.StatusVocabulary
import com.dgmltn.shiphappens.source.webview.TrackerPageRules
import com.dgmltn.shiphappens.source.webview.WebProviderSpec
import com.dgmltn.shiphappens.source.webview.resolveTrackerPage
import com.dgmltn.shiphappens.source.webview.webSourceModule
import org.koin.core.module.Module

// The tracking page is a Next.js SPA whose GraphQL lookup is the primary data layer (captured
// via apiUrlPatterns, parsed in SwiftxApiParser). This DOM read is the fallback: the result
// card's status pill, or the card's text so Kotlin can spot "Tracking Not Found". The card's
// text stands in for pageText because the page's first 400 characters are banner and form copy.
private val SWIFTX_EXTRACTION_JS = """
function(page) {
  var card = document.querySelector('.shadow-xl');
  var statusText = card ? page.text('.shadow-xl span.rounded-full', '.shadow-xl ol li p') : null;
  var r = page.raw('tracker', {statusText: statusText, pageText: card ? page.clean(card) : undefined});
  if (!card) { r.why = 'noResultCard'; r.url = location.href; r.probe = page.probe('.shadow-xl', 'ol li', 'h3', 'form textarea'); }
  return r;
}
""".trimIndent()

internal val SWIFTX_VOCABULARY = StatusVocabulary(
    StatusKeywords(
        inTransit = listOf("sorting center"),
    ),
)

internal val SWIFTX_PAGE = TrackerPageRules(
    vocabulary = SWIFTX_VOCABULARY,
    notFound = listOf("""tracking not found""", """order not found"""),
)

val SwiftxWebSpec = WebProviderSpec(
    carrier = WellKnownCarriers.SWIFTX,
    cookieDomain = "swiftx-express.com",
    trackingUrl = { "https://swiftx-express.com/track?trackingNumber=${normalizeTracking(it)}" },
    // The same endpoint also serves the page's news and visit-report queries; the parser ignores those.
    apiUrlPatterns = listOf(""".*swiftx-express\.com/api/graphql.*"""),
    extractionJs = SWIFTX_EXTRACTION_JS,
    parseApi = { _, body -> SwiftxApiParser.parse(body) },
    apiNotFound = SwiftxApiParser::isNotFound,
    parseRaw = { resolveTrackerPage(it, SWIFTX_PAGE) },
)

val swiftxSourceModule: Module = webSourceModule(SwiftxWebSpec)
