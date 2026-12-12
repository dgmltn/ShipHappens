package com.dgmltn.shiphappens.ui.detail

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.viewModelScope
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.dgmltn.shiphappens.data.*
import com.dgmltn.shiphappens.data.db.ShipHappensDb
import com.dgmltn.shiphappens.data.geo.GeoRepository
import com.dgmltn.shiphappens.geo.GeoResult
import com.dgmltn.shiphappens.geo.LatLng
import com.dgmltn.shiphappens.data.db.toEntity
import com.dgmltn.shiphappens.data.settings.SettingsRepository
import com.dgmltn.shiphappens.data.source.SourceRegistry
import com.dgmltn.shiphappens.domain.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.*
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import com.dgmltn.shiphappens.domain.design12h
import com.dgmltn.shiphappens.domain.designFormat
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import okio.Path.Companion.toPath
import kotlin.time.Instant
import kotlin.test.*

/**
 * Synchronization note: see ListViewModelTest (Task 13) — Room 3's Flow-returning DAO methods
 * deliver emissions from the database's own real threads, invisible to the virtual-time
 * scheduler, so `advanceUntilIdle(); vm.state.value` is racy under androidHostTest. Instead,
 * every state read AWAITS the stable post-condition of the action (real-time timeout via
 * Dispatchers.Default + withTimeout), gated on the exact field(s) the assertions depend on so a
 * partially-joined emission (e.g. parcel row written but events not yet replaced) can't be
 * mistaken for the final state. Asserted values are identical to the original spec.
 */
class DetailViewModelTest {
    private class FixedClock : AppClock {
        override fun now() = Instant.fromEpochMilliseconds(1_752_148_800_000)
        override fun today() = LocalDate(2026, 7, 10)
    }

    private lateinit var db: ShipHappensDb
    private lateinit var vm: DetailViewModel

    /** Flipped by the 24-hour tests before building the ViewModel. */
    private var timeFormat = TimeFormat { false }

    private suspend fun awaitState(timeoutMs: Long = 10_000, predicate: (DetailUiState) -> Boolean): DetailUiState =
        withContext(Dispatchers.Default) { withTimeout(timeoutMs) { vm.state.first(predicate) } }

    private var geoAnswers: Map<String, GeoResult> = emptyMap()

    private fun TestScope.vm(parcel: Parcel, is24Hour: Boolean = false): DetailViewModel {
        timeFormat = TimeFormat { is24Hour }
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val dir = kotlin.io.path.createTempDirectory("detail").toString()
        val settings = SettingsRepository(PreferenceDataStoreFactory.createWithPath(scope = backgroundScope) { "$dir/s.preferences_pb".toPath() })
        db = Room.inMemoryDatabaseBuilder<ShipHappensDb>().setDriver(BundledSQLiteDriver()).build()
        val registry = SourceRegistry(listOf(com.dgmltn.shiphappens.source.webview.WebSource(com.dgmltn.shiphappens.source.ups.UpsWebSpec, com.dgmltn.shiphappens.source.webview.NoWebScraper)), settings)
        val repo = ParcelRepository(db.parcelDao(), registry, settings, FixedClock())
        val geo = GeoRepository(
            db.geoDao(),
            bundled = { GeoResult.NotFound },
            platform = { key -> geoAnswers[key] ?: GeoResult.NotFound },
            clock = FixedClock(),
        )
        val v = DetailViewModel(parcel.id, repo, FixedClock(), registry, timeFormat, geo)
        backgroundScope.launch { v.state.collect() }
        vm = v
        return v
    }

    @AfterTest fun tearDown() {
        // `state` maps Room's observeParcel (real invalidation-tracker threads), shared once via
        // WhileSubscribed(5_000) on viewModelScope — the same shape as WebDetailViewModelTest's
        // documented flake, just with one real-thread source instead of two (lower odds, not
        // zero — this class was still an observed contributor to the full-suite flake).
        // ViewModel.clear() is never invoked here, so viewModelScope (Dispatchers.Main) would
        // otherwise leak past this test, and a late real-thread emission resuming on it after
        // resetMain() crashes with "platform dispatcher absent", misattributed to whichever test
        // runs next. Cancelling viewModelScope alone isn't enough — Job.cancel() doesn't wait
        // for an already in-flight blocking Room query to finish, so it can still resume after
        // resetMain(). Closing the (never-otherwise-closed) Room db shuts down its
        // invalidation-tracker threads at the source, which is what actually stops the race
        // deterministically; cancelling the scope first avoids any in-flight collector seeing a
        // "database closed" failure as a surprise.
        if (::vm.isInitialized) vm.viewModelScope.cancel()
        if (::db.isInitialized) db.close()
        Dispatchers.resetMain()
    }

    private fun base(status: TrackingStatus, eta: LocalDate?) = Parcel(
        id = "p1", name = "Trail running shoes", trackingNumber = "FX 8823 0199 4422",
        carrier = WellKnownCarriers.FEDEX, status = status, etaDate = eta, etaWindowEnd = LocalTime(21, 0),
        createdAt = Instant.fromEpochMilliseconds(0),
    )

    @Test fun arrives_tomorrow_headline_and_window() = runTest {
        val p = base(TrackingStatus.OUT_FOR_DELIVERY, LocalDate(2026, 7, 11))
        vm(p)
        db.parcelDao().upsertParcel(p.toEntity())
        val s = awaitState { it.loaded }
        assertTrue(s.loaded)
        assertEquals("Arrives tomorrow", s.headline)
        assertEquals("Estimated delivery", s.windowLabel)
        assertEquals("Sat, Jul 11 · by 9:00 PM", s.windowText)
        assertEquals("FedEx", s.carrierName)
    }

    @Test fun rename_updates_the_header_name() = runTest {
        val p = base(TrackingStatus.IN_TRANSIT, LocalDate(2026, 7, 14))
        val v = vm(p)
        db.parcelDao().upsertParcel(p.toEntity())
        assertEquals("Trail running shoes", awaitState { it.loaded }.name)
        v.onRename("Baseball cap")
        // Runs the viewModelScope.launch itself; the Room write inside it lands on Room's own
        // threads, so the assertion still awaits the emission rather than the scheduler.
        advanceUntilIdle()
        assertEquals("Baseball cap", awaitState { it.name == "Baseball cap" }.name)
    }

    @Test fun asks_for_phone_digits_only_while_the_carrier_wants_them() = runTest {
        val p = base(TrackingStatus.OUT_FOR_DELIVERY, null).copy(wantsPhoneLast4 = true)
        vm(p)
        db.parcelDao().upsertParcel(p.toEntity())
        assertEquals(PhoneDigitsUi("FedEx", rejected = false), awaitState { it.loaded }.phoneDigits)

        db.parcelDao().upsertParcel(p.copy(phoneLast4 = "0000").toEntity())
        assertEquals(PhoneDigitsUi("FedEx", rejected = true), awaitState { it.phoneDigits?.rejected == true }.phoneDigits)

        db.parcelDao().upsertParcel(p.copy(phoneLast4 = "4821", wantsPhoneLast4 = false).toEntity())
        assertNull(awaitState { it.phoneDigits == null }.phoneDigits)
    }

    @Test fun submitting_digits_never_reports_a_mismatch_the_carrier_did_not_give() = runTest {
        // FedEx has no enabled source here, so the refresh never reaches a carrier.
        val p = base(TrackingStatus.OUT_FOR_DELIVERY, null).copy(wantsPhoneLast4 = true)
        val v = vm(p)
        db.parcelDao().upsertParcel(p.toEntity())
        awaitState { it.loaded }
        v.onSubmitPhoneLast4("4821")
        advanceUntilIdle()
        assertNull(db.parcelDao().getById("p1")!!.parcel.phoneLast4)
        assertEquals(PhoneDigitsUi("FedEx", rejected = false), awaitState { it.loaded }.phoneDigits)
    }

    @Test fun window_with_both_bounds_renders_a_range() = runTest {
        val p = base(TrackingStatus.OUT_FOR_DELIVERY, LocalDate(2026, 7, 11))
            .copy(etaWindowStart = LocalTime(15, 0), etaWindowEnd = LocalTime(17, 0))
        vm(p)
        db.parcelDao().upsertParcel(p.toEntity())
        val s = awaitState { it.loaded }
        assertEquals("Estimated delivery", s.windowLabel)
        assertEquals("Sat, Jul 11 · 3:00 – 5:00 PM", s.windowText)
    }

    @Test fun a_24_hour_device_gets_24_hour_windows() = runTest {
        val p = base(TrackingStatus.OUT_FOR_DELIVERY, LocalDate(2026, 7, 11))
            .copy(etaWindowStart = LocalTime(15, 0), etaWindowEnd = LocalTime(17, 0))
        vm(p, is24Hour = true)
        db.parcelDao().upsertParcel(p.toEntity())
        assertEquals("Sat, Jul 11 · 15:00 – 17:00", awaitState { it.loaded }.windowText)
    }

    @Test fun a_24_hour_device_gets_a_24_hour_delivery_stamp() = runTest {
        val delivery = Instant.fromEpochMilliseconds(1_752_148_800_000)
        val ev = TrackingEvent(delivery, "Delivered", "Portland, OR", TrackingStatus.DELIVERED)
        val p = base(TrackingStatus.DELIVERED, LocalDate(2026, 7, 10)).copy(events = listOf(ev))
        vm(p, is24Hour = true)
        db.parcelDao().upsertParcel(p.toEntity())
        db.parcelDao().replaceEvents(p.id, listOf(ev.toEntity(p.id)))
        val ldt = delivery.toLocalDateTime(TimeZone.currentSystemDefault())
        val expected = "${ldt.date.designFormat()} · ${ldt.time.design24h()}"
        assertEquals(expected, awaitState { it.loaded && it.windowText == expected }.windowText)
    }

    @Test fun timeline_marks_done_current_todo() = runTest {
        val ev = TrackingEvent(Instant.fromEpochMilliseconds(1_752_000_000_000), "In transit", "Memphis, TN", TrackingStatus.IN_TRANSIT)
        val p = base(TrackingStatus.IN_TRANSIT, LocalDate(2026, 7, 14)).copy(events = listOf(ev))
        vm(p)
        db.parcelDao().upsertParcel(p.toEntity())
        db.parcelDao().replaceEvents("p1", p.events.map { it.toEntity("p1") })
        // Gate on the CURRENT step's event-derived time text — the parcel row alone (before
        // replaceEvents lands) already yields loaded=true and timeline.size==5, so those two
        // conditions alone would race; this waits for the events join to actually be visible.
        val s = awaitState { it.loaded && it.timeline.size == 5 && it.timeline[2].time?.endsWith("latest update") == true }
        val t = s.timeline
        assertEquals(5, t.size)
        assertEquals(listOf(StepState.DONE, StepState.DONE, StepState.CURRENT, StepState.TODO, StepState.TODO), t.map { it.state })
        assertTrue(t[2].time!!.endsWith("· latest update"))
        assertEquals("Memphis, TN", s.locationText)
    }

    @Test fun delivered_shows_delivered_window_and_full_timeline() = runTest {
        val delivered = TrackingEvent(Instant.parse("2026-07-08T19:14:00Z"), "Delivered", "Front porch", TrackingStatus.DELIVERED)
        val p = base(TrackingStatus.DELIVERED, LocalDate(2026, 7, 8)).copy(events = listOf(delivered))
        vm(p)
        db.parcelDao().upsertParcel(p.toEntity())
        db.parcelDao().replaceEvents("p1", p.events.map { it.toEntity("p1") })
        // Delivered status alone (present the moment the parcel row lands) already drives
        // headline, windowLabel, and "all DONE" timeline state — no event-timing dependency, so
        // per the brief this test asserts no clock/timezone-sensitive string.
        val s = awaitState { it.loaded }
        assertEquals("Delivered", s.headline)
        assertEquals("Delivered", s.windowLabel)
        assertTrue(s.timeline.all { it.state == StepState.DONE })
    }

    @Test fun delivered_window_shows_actual_delivery_time_from_event() = runTest {
        val deliveredAt = Instant.parse("2026-07-11T19:12:00Z")
        val delivered = TrackingEvent(deliveredAt, "Delivered, Front Door/Porch", "CARLSBAD, CA 92009", TrackingStatus.DELIVERED)
        // No ETA at all — the USPS DOM-scrape shape (delivered pages carry no expected-delivery block).
        val p = base(TrackingStatus.DELIVERED, eta = null).copy(etaWindowEnd = null, events = listOf(delivered))
        vm(p)
        db.parcelDao().upsertParcel(p.toEntity())
        db.parcelDao().replaceEvents("p1", p.events.map { it.toEntity("p1") })
        // Expected string computed with the same tz/formatters as production, so the assertion
        // is timezone-agnostic; gating on it also waits out the events-join race.
        val ldt = deliveredAt.toLocalDateTime(TimeZone.currentSystemDefault())
        val expected = "${ldt.date.designFormat()} · ${ldt.time.design12h()}"
        val s = awaitState { it.loaded && it.windowText == expected }
        assertEquals("Delivered", s.windowLabel)
        assertEquals(expected, s.windowText)
    }

    @Test fun arriving_today_with_a_window_names_it_in_the_headline() = runTest {
        val p = base(TrackingStatus.OUT_FOR_DELIVERY, LocalDate(2026, 7, 10))
            .copy(etaWindowStart = LocalTime(12, 45), etaWindowEnd = LocalTime(16, 45))
        vm(p, is24Hour = true)
        db.parcelDao().upsertParcel(p.toEntity())
        assertEquals("Arriving 12:45 – 16:45", awaitState { it.loaded }.headline)
    }

    @Test fun arriving_today_with_a_cutoff_names_it_in_the_headline() = runTest {
        val p = base(TrackingStatus.OUT_FOR_DELIVERY, LocalDate(2026, 7, 10))
        vm(p)
        db.parcelDao().upsertParcel(p.toEntity())
        assertEquals("Arriving by 9:00 PM", awaitState { it.loaded }.headline)
    }

    @Test fun arriving_today_and_in_n_days() = runTest {
        val today = base(TrackingStatus.OUT_FOR_DELIVERY, LocalDate(2026, 7, 10)).copy(etaWindowEnd = null)
        vm(today)
        db.parcelDao().upsertParcel(today.toEntity())
        val first = awaitState { it.loaded && it.headline == "Arriving today" }
        assertEquals("Arriving today", first.headline)
        db.parcelDao().upsertParcel(base(TrackingStatus.IN_TRANSIT, LocalDate(2026, 7, 14)).toEntity())
        val second = awaitState { it.headline == "Arrives in 4 days" }
        assertEquals("Arrives in 4 days", second.headline)
    }

    @Test fun in_transit_without_eta_shows_status_not_waiting() = runTest {
        // Amazon commonly reports status IN_TRANSIT with no etaDate. The top-bar headline must
        // reflect the real status ("In transit"), matching the home card and the timeline — not
        // fall through to "Waiting for first update", which is reserved for never-refreshed parcels.
        val p = base(TrackingStatus.IN_TRANSIT, eta = null).copy(
            carrier = WellKnownCarriers.AMAZON, lastRefreshedAt = Instant.fromEpochMilliseconds(1_752_100_000_000),
        )
        vm(p)
        db.parcelDao().upsertParcel(p.toEntity())
        val s = awaitState { it.loaded }
        assertEquals("In transit", s.headline)
    }

    @Test fun never_refreshed_unknown_still_waits() = runTest {
        // Genuinely no tracking data yet: UNKNOWN status, never refreshed, no ETA.
        val p = base(TrackingStatus.UNKNOWN, eta = null).copy(etaWindowEnd = null)
        vm(p)
        db.parcelDao().upsertParcel(p.toEntity())
        val s = awaitState { it.loaded }
        assertEquals("Waiting for first update", s.headline)
    }

    @Test fun web_button_shows_only_for_web_capable_carrier() = runTest {
        val ups = base(TrackingStatus.IN_TRANSIT, LocalDate(2026, 7, 14)).copy(carrier = WellKnownCarriers.UPS)
        vm(ups)
        db.parcelDao().upsertParcel(ups.toEntity())
        assertEquals("UPS", awaitState { it.loaded }.webCarrierName)
    }

    @Test fun a_delayed_parcel_keeps_its_eta_headline_and_shows_the_reason() = runTest {
        // The bug this feature fixes: EXCEPTION used to replace "Arrives tomorrow" with
        // "Delivery exception", hiding an ETA the carrier had just told us.
        val note = "Due to weather, your package is delayed by one business day."
        val p = base(TrackingStatus.IN_TRANSIT, LocalDate(2026, 7, 11)).copy(delayNote = note)
        vm(p)
        db.parcelDao().upsertParcel(p.toEntity())
        val s = awaitState { it.loaded && it.delayNote != null }
        assertEquals("Arrives tomorrow", s.headline)
        assertEquals(note, s.delayNote)
    }

    @Test fun an_undelayed_parcel_has_no_delay_note() = runTest {
        val p = base(TrackingStatus.IN_TRANSIT, LocalDate(2026, 7, 11))
        vm(p)
        db.parcelDao().upsertParcel(p.toEntity())
        val s = awaitState { it.loaded }
        assertNull(s.delayNote)
    }

    @Test fun a_delayed_exception_still_reads_as_an_exception() = runTest {
        // Delay and exception are independent; a parcel can be both, and the stage still wins
        // the headline.
        val p = base(TrackingStatus.EXCEPTION, null).copy(delayNote = "Delayed by weather")
        vm(p)
        db.parcelDao().upsertParcel(p.toEntity())
        val s = awaitState { it.loaded && it.delayNote != null }
        assertEquals("Delivery exception", s.headline)
        assertEquals("Delayed by weather", s.delayNote)
    }

    private fun ev(sec: Long, loc: String?, desc: String) =
        TrackingEvent(Instant.fromEpochSeconds(1_752_000_000 + sec), desc, loc, TrackingStatus.IN_TRANSIT)

    @Test fun no_locations_means_no_route() = runTest {
        val p = base(TrackingStatus.IN_TRANSIT, LocalDate(2026, 7, 14))
        vm(p)
        db.parcelDao().upsertParcel(p.toEntity())
        assertNull(awaitState { it.loaded }.route)
    }

    @Test fun route_fills_in_as_places_resolve() = runTest {
        geoAnswers = mapOf(
            "FOSTER CITY, CA" to GeoResult.Found(LatLng(37.55, -122.27)),
            "SACRAMENTO, CA" to GeoResult.Found(LatLng(38.58, -121.49)),
        )
        val p = base(TrackingStatus.IN_TRANSIT, LocalDate(2026, 7, 14)).copy(events = listOf(
            ev(0, "FOSTER CITY, CA", "Picked up"),
            ev(3600, "SACRAMENTO, CA", "Arrived at FedEx location"),
            ev(7200, "SACRAMENTO, CA", "Departed FedEx location"),
        ))
        vm(p)
        db.parcelDao().upsertParcel(p.toEntity())
        db.parcelDao().replaceEvents(p.id, p.events.map { it.toEntity(p.id) })
        val route = assertNotNull(awaitState { it.route?.stops?.size == 2 }.route)
        assertEquals(listOf("Foster City, CA", "Sacramento, CA"), route.stops.map { it.name })
        assertEquals(listOf("Departed FedEx location", "Arrived at FedEx location"), route.stops[1].events.map { it.description })
        assertEquals("Route: Foster City, CA → Sacramento, CA, 2 stops", route.description)
        assertFalse(route.delivered)
    }

    @Test fun route_description_abbreviates_long_trails() {
        assertEquals("Route: A → B → … → F → G, 7 stops", routeDescription(listOf("A", "B", "C", "D", "E", "F", "G")))
        assertEquals("Route: A, 1 stop", routeDescription(listOf("A")))
    }

    @Test fun scans_sit_under_their_step_oldest_first_with_verb_city_and_day() {
        val tz = TimeZone.UTC
        val rows = scanRows(listOf(
            TrackingEvent(Instant.parse("2026-10-22T10:00:00Z"), "Shipped", null, TrackingStatus.SHIPPED),
            TrackingEvent(Instant.parse("2026-10-22T18:00:00Z"), "Arrived at USPS Regional Facility", "San Francisco, CA", TrackingStatus.IN_TRANSIT),
            TrackingEvent(Instant.parse("2026-10-23T02:00:00Z"), "Departed USPS Regional Facility", "San Francisco, CA", TrackingStatus.IN_TRANSIT),
            TrackingEvent(Instant.parse("2026-10-23T09:00:00Z"), "Arrived at USPS Regional Facility", "San Diego, CA", TrackingStatus.IN_TRANSIT),
        ), handoff = null, tz = tz)
        assertEquals(listOf("Shipped · Thu, Oct 22"), rows[1].map { it.text })
        assertEquals(listOf("Arrived San Francisco, CA · Thu, Oct 22", "Departed San Francisco, CA · Fri, Oct 23", "Arrived San Diego, CA · Fri, Oct 23"), rows[2].map { it.text })
        assertTrue(rows[0].isEmpty() && rows[3].isEmpty() && rows[4].isEmpty())
        assertTrue(rows.flatten().all { it.carrier == null })
    }

    @Test fun an_unclassified_scan_follows_the_last_classified_one() {
        val rows = scanRows(listOf(
            TrackingEvent(Instant.parse("2026-10-22T10:00:00Z"), "Mystery scan", "Reno, NV", null),
            TrackingEvent(Instant.parse("2026-10-22T12:00:00Z"), "In transit", "Reno, NV", TrackingStatus.IN_TRANSIT),
            TrackingEvent(Instant.parse("2026-10-22T13:00:00Z"), "Weather delay", "Reno, NV", null),
        ), handoff = null, tz = TimeZone.UTC)
        assertEquals(listOf("Mystery scan, Reno, NV · Thu, Oct 22"), rows[0].map { it.text })
        assertEquals(listOf("In transit, Reno, NV · Thu, Oct 22", "Weather delay, Reno, NV · Thu, Oct 22"), rows[2].map { it.text })
    }

    @Test fun secondary_scans_carry_a_carrier_tag_only_when_the_parcel_has_a_handoff() {
        val ev = TrackingEvent(Instant.parse("2026-10-23T10:00:00Z"), "Out for delivery", "Vista, US", TrackingStatus.OUT_FOR_DELIVERY, carrierCode = "amzl")
        val h = Handoff(WellKnownCarriers.AMAZON_LOGISTICS, "TBA1")
        assertEquals("Amazon Logistics", scanRows(listOf(ev), h, TimeZone.UTC)[3].single().carrier)
        assertNull(scanRows(listOf(ev), null, TimeZone.UTC)[3].single().carrier)
    }

    @Test fun a_handed_off_parcel_shows_the_label_and_the_second_number() = runTest {
        val p = base(TrackingStatus.IN_TRANSIT, LocalDate(2026, 7, 14)).copy(
            carrier = WellKnownCarriers.AMAZON, trackingNumber = "112-0087174-7649828",
            handoff = Handoff(WellKnownCarriers.AMAZON_LOGISTICS, "TBA335777783614"))
        vm(p)
        db.parcelDao().upsertParcel(p.toEntity())
        val s = awaitState { it.loaded && it.secondary != null }
        assertEquals("Amazon via Amazon Logistics", s.carrierLabel)
        assertEquals("Amazon", s.carrierName)
        assertEquals(SecondaryNumberUi("Amazon Logistics", "TBA335777783614"), s.secondary)
    }
}
