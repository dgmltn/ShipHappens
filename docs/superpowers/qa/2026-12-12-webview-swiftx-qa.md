# SwiftX webview source: QA, 2026-12-12

Emulator (Small_Phone) on a debug build, one live parcel at the Out for Delivery stage.

## Observed

- swiftx-express.com sits behind a Cloudflare JS challenge. Plain HTTP gets a 403, API calls
  included, but the Android WebView passes it without any help.
- `https://swiftx-express.com/track?trackingNumber=<n>` runs the lookup when the page loads.
- The page fetches the relative path `/api/graphql`. The capture hook used to test patterns
  against the URL exactly as the page wrote it, so a host-anchored pattern never matched. It now
  resolves URLs against the page first; this is a shared change, so it reaches every carrier.
- Four other GraphQL calls go to the same endpoint (news, visit reports). `parseApi` returns
  null for them, so they route to Unparsed.
- The `GetOfficialWebsiteTrackingInfoBatch` response came about 100 ms after pageFinished, and
  the scrape ended on it as Tracking: list card "Out for delivery", detail rail filled to Out for
  delivery, with one timestamped event.
- Before the hook fix, the DOM fallback on its own also gave "Out for Delivery" from the result
  card's status pill.
- A new carrier starts switched off. Turn on SwiftX in Settings before it refreshes anything.

## Not yet observed

- Delivered and exception stages, and their event codes.
- The full timeline unlocked by the recipient's last four phone digits: local times, city,
  state and postal code per event. That's the next step.
- The not-found path on a device. It's covered by unit tests from a live capture
  (`success:false`, "Order not found.").
