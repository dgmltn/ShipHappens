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
//
// Given the recipient's phone digits, the extractor first types them into the card's "View full
// tracking" form, so the page asks its API again with them, then waits for that answer: the
// form goes away once the page shows everything, and a mismatch prints a line in the card.
private val SWIFTX_EXTRACTION_JS =
    """
    function(page, finish) {
      function card() { return document.querySelector('.shadow-xl'); }
      function phoneInput() { return document.querySelector('.shadow-xl input[inputmode="numeric"]'); }
      function read() {
        var c = card();
        var statusText = c ? page.text('.shadow-xl span.rounded-full', '.shadow-xl ol li p') : null;
        var r = page.raw('tracker', {statusText: statusText, pageText: c ? page.clean(c) : undefined});
        if (!c) { r.why = 'noResultCard'; r.url = location.href; r.probe = page.probe('.shadow-xl', 'ol li', 'h3', 'form textarea'); }
        return r;
      }
      var input = phoneInput();
      if (!page.phoneLast4 || !input) return read();
      if (!window.__shipPhoneSent) {
        window.__shipPhoneSent = true;
        Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set.call(input, page.phoneLast4);
        input.dispatchEvent(new Event('input', {bubbles: true}));
        var buttons = card().querySelectorAll('button');
        for (var i = 0; i < buttons.length; i++) {
          if (/view full tracking/i.test(buttons[i].textContent)) { buttons[i].click(); break; }
        }
      }
      var tries = 0;
      (function wait() {
        var c = card();
        var answered = !phoneInput() || (c && /digits don.t match/i.test(c.textContent));
        if (answered || ++tries > 16) { finish(read()); } else { setTimeout(wait, 250); }
      })();
    }
    """
        .trimIndent()

internal val SWIFTX_VOCABULARY =
    StatusVocabulary(StatusKeywords(inTransit = listOf("sorting center")))

internal val SWIFTX_PAGE =
    TrackerPageRules(
        vocabulary = SWIFTX_VOCABULARY,
        notFound = listOf("""tracking not found""", """order not found"""),
    )

val SwiftxWebSpec =
    WebProviderSpec(
        carrier = WellKnownCarriers.SWIFTX,
        cookieDomain = "swiftx-express.com",
        trackingUrl = {
            "https://swiftx-express.com/track?trackingNumber=${normalizeTracking(it)}"
        },
        // The same endpoint also serves the page's news and visit-report queries; the parser
        // ignores those.
        apiUrlPatterns = listOf(""".*swiftx-express\.com/api/graphql.*"""),
        extractionJs = SWIFTX_EXTRACTION_JS,
        parseApi = { _, body -> SwiftxApiParser.parse(body) },
        apiNotFound = SwiftxApiParser::isNotFound,
        parseRaw = { resolveTrackerPage(it, SWIFTX_PAGE) },
    )

val swiftxSourceModule: Module = webSourceModule(SwiftxWebSpec)
