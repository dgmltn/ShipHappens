package com.dgmltn.shiphappens.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.dgmltn.shiphappens.data.db.ShipHappensDb
import com.dgmltn.shiphappens.data.settings.RefreshFrequency
import com.dgmltn.shiphappens.data.settings.SettingsRepository
import com.dgmltn.shiphappens.data.source.FakeSource
import com.dgmltn.shiphappens.data.source.SourceRegistry
import com.dgmltn.shiphappens.domain.*
import com.dgmltn.shiphappens.source.api.*
import kotlin.test.*
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import okio.Path.Companion.toPath

// The two must agree: dateOf() derives a date from an instant, so a mismatched pair would make
// "how far out did this look last time" answer with the wrong year.
class FixedClock(
    var instant: Instant = Instant.fromEpochMilliseconds(1_783_684_800_000), // 2026-07-10T12:00Z
    var date: LocalDate = LocalDate(2026, 7, 10),
) : AppClock {
    override fun now() = instant

    override fun today() = date
}

/** Always throws instead of returning a Failure — exercises the runCatching guard in refreshRow. */
class ThrowingSource : TrackingSource {
    override val descriptor = SourceDescriptor("boom", "Boom")

    override fun detectCarrier(trackingNumber: String): Carrier? = WellKnownCarriers.UPS

    override suspend fun track(
        trackingNumber: String,
        carrier: Carrier?,
        phoneLast4: String?,
    ): SourceResult<TrackingSnapshot> = throw IllegalStateException("source exploded")
}

class ParcelRepositoryTest {
    private lateinit var settings: SettingsRepository
    private lateinit var clock: FixedClock

    private fun repo(scope: CoroutineScope, vararg sources: TrackingSource): ParcelRepository {
        val dir = kotlin.io.path.createTempDirectory("repo").toString()
        settings =
            SettingsRepository(
                PreferenceDataStoreFactory.createWithPath(scope = scope) {
                    "$dir/s.preferences_pb".toPath()
                }
            )
        clock = FixedClock()
        val db =
            Room.inMemoryDatabaseBuilder<ShipHappensDb>().setDriver(BundledSQLiteDriver()).build()
        return ParcelRepository(
            db.parcelDao(),
            SourceRegistry(sources.toList(), settings),
            settings,
            clock,
        )
    }

    @Test
    fun add_detects_carrier_and_dedupes() = runTest {
        val r = repo(CoroutineScope(coroutineContext + SupervisorJob()))
        val added = r.addParcel("Keyboard", "1Z 999 AA1 01 2345 6784", carrier = null)
        assertIs<AddResult.Added>(added)
        assertEquals(WellKnownCarriers.UPS, added.parcel.carrier)
        assertIs<AddResult.Duplicate>(r.addParcel("Again", "1z999aa101 2345-6784", null))
        assertIs<AddResult.NoCarrier>(r.addParcel("Mystery", "ZZZZZZZZZZZZ!!", null))
    }

    @Test
    fun add_inserts_without_refreshing_then_refresh_populates() = runTest {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val src =
            FakeSource(
                "u",
                detects = WellKnownCarriers.UPS,
                trackResult =
                    SourceResult.Success(
                        TrackingSnapshot(
                            TrackingStatus.IN_TRANSIT,
                            etaDate = LocalDate(2026, 7, 15),
                        )
                    ),
            )
        val r = repo(scope, src)
        settings.setSourceConfig("u", SourceConfig(enabled = true))
        val added = r.addParcel("Keyboard", "1Z999AA10123456784", null) as AddResult.Added
        // Insert-only contract: the row exists immediately, untracked, so callers can respond
        // to Added without waiting on the network.
        assertEquals(TrackingStatus.UNKNOWN, r.observeParcel(added.parcel.id).first()!!.status)
        r.refresh(added.parcel.id)
        val p = r.observeParcel(added.parcel.id).first()!!
        assertEquals(TrackingStatus.IN_TRANSIT, p.status)
        assertEquals(LocalDate(2026, 7, 15), p.etaDate)
        assertEquals("u", p.sourceId)
    }

    @Test
    fun phone_digits_are_kept_per_parcel_and_sent_with_the_refresh() = runTest {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val src =
            FakeSource(
                "u",
                detects = WellKnownCarriers.UPS,
                trackResult =
                    SourceResult.Success(
                        TrackingSnapshot(TrackingStatus.IN_TRANSIT, wantsPhoneLast4 = true)
                    ),
            )
        val r = repo(scope, src)
        settings.setSourceConfig("u", SourceConfig(enabled = true))
        val first = r.addParcel("Keyboard", "1Z999AA10123456784", null) as AddResult.Added
        val second = r.addParcel("Mouse", "1Z999AA10123456785", null) as AddResult.Added
        r.refresh(first.parcel.id)
        assertTrue(r.observeParcel(first.parcel.id).first()!!.wantsPhoneLast4)

        src.trackResult = SourceResult.Success(TrackingSnapshot(TrackingStatus.OUT_FOR_DELIVERY))
        assertTrue(r.submitPhoneLast4(first.parcel.id, "4821"))
        val unlocked = r.observeParcel(first.parcel.id).first()!!
        assertEquals("4821", unlocked.phoneLast4)
        assertFalse(unlocked.wantsPhoneLast4)
        assertEquals("4821", src.trackedPhoneDigits.last())

        r.refresh(second.parcel.id)
        assertNull(src.trackedPhoneDigits.last())
        assertNull(r.observeParcel(second.parcel.id).first()!!.phoneLast4)
    }

    @Test
    fun submitted_digits_stay_unsaved_until_the_carrier_has_answered_them() = runTest {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        lateinit var r: ParcelRepository
        var seenWhileTracking: Parcel? = null
        val src =
            object : TrackingSource {
                override val descriptor = SourceDescriptor("u", "U")

                override fun detectCarrier(trackingNumber: String) = WellKnownCarriers.UPS

                override suspend fun track(
                    trackingNumber: String,
                    carrier: Carrier?,
                    phoneLast4: String?,
                ): SourceResult<TrackingSnapshot> {
                    seenWhileTracking = r.observeParcels(archived = false).first().single()
                    return SourceResult.Success(
                        TrackingSnapshot(TrackingStatus.IN_TRANSIT, wantsPhoneLast4 = true)
                    )
                }
            }
        r = repo(scope, src)
        settings.setSourceConfig("u", SourceConfig(enabled = true))
        val added = r.addParcel("Keyboard", "1Z999AA10123456784", null) as AddResult.Added
        r.refresh(added.parcel.id)
        r.submitPhoneLast4(added.parcel.id, "0000")
        assertNull(seenWhileTracking!!.phoneLast4)
        assertEquals("0000", r.observeParcel(added.parcel.id).first()!!.phoneLast4)
    }

    @Test
    fun digits_from_a_failed_refresh_are_not_saved() = runTest {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val src =
            FakeSource(
                "u",
                detects = WellKnownCarriers.UPS,
                trackResult =
                    SourceResult.Success(
                        TrackingSnapshot(TrackingStatus.IN_TRANSIT, wantsPhoneLast4 = true)
                    ),
            )
        val r = repo(scope, src)
        settings.setSourceConfig("u", SourceConfig(enabled = true))
        val added = r.addParcel("Keyboard", "1Z999AA10123456784", null) as AddResult.Added
        r.refresh(added.parcel.id)
        src.trackResult = SourceResult.Failure(FailureReason.NETWORK, "offline")
        assertFalse(r.submitPhoneLast4(added.parcel.id, "4821"))
        assertEquals("4821", src.trackedPhoneDigits.last())
        assertNull(r.observeParcel(added.parcel.id).first()!!.phoneLast4)
    }

    @Test
    fun a_scan_the_carrier_lists_twice_is_stored_once() = runTest {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val picked =
            TrackingEvent(
                Instant.fromEpochMilliseconds(2000),
                "Picked up",
                "Sparks, NV",
                TrackingStatus.SHIPPED,
            )
        val src =
            FakeSource(
                "u",
                detects = WellKnownCarriers.UPS,
                trackResult =
                    SourceResult.Success(
                        TrackingSnapshot(TrackingStatus.SHIPPED, events = listOf(picked, picked))
                    ),
            )
        val r = repo(scope, src)
        settings.setSourceConfig("u", SourceConfig(enabled = true))
        val added = r.addParcel("Hedge trimmer", "1Z999AA10123456784", null) as AddResult.Added
        r.refresh(added.parcel.id)
        assertEquals(listOf(picked), r.observeParcel(added.parcel.id).first()!!.events)
    }

    @Test
    fun a_refresh_that_learned_nothing_keeps_the_wish_for_digits() = runTest {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val src =
            FakeSource(
                "u",
                detects = WellKnownCarriers.UPS,
                trackResult =
                    SourceResult.Success(
                        TrackingSnapshot(TrackingStatus.IN_TRANSIT, wantsPhoneLast4 = true)
                    ),
            )
        val r = repo(scope, src)
        settings.setSourceConfig("u", SourceConfig(enabled = true))
        val added = r.addParcel("Keyboard", "1Z999AA10123456784", null) as AddResult.Added
        r.refresh(added.parcel.id)
        src.trackResult = SourceResult.Success(TrackingSnapshot(TrackingStatus.UNKNOWN))
        r.refresh(added.parcel.id)
        assertTrue(r.observeParcel(added.parcel.id).first()!!.wantsPhoneLast4)
    }

    @Test
    fun refresh_failure_keeps_existing_data() = runTest {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val src = FakeSource("u", detects = WellKnownCarriers.UPS)
        val r = repo(scope, src)
        settings.setSourceConfig("u", SourceConfig(enabled = true))
        val added = r.addParcel("Keyboard", "1Z999AA10123456784", null) as AddResult.Added
        r.refresh(added.parcel.id)
        src.trackResult = SourceResult.Failure(FailureReason.AUTH, "bad key")
        val summary = r.refreshAll(force = true)
        assertEquals(1, summary.failed)
        assertEquals(FailureReason.AUTH, summary.firstFailureReason)
        val p = r.observeParcel(added.parcel.id).first()!!
        assertEquals(TrackingStatus.IN_TRANSIT, p.status) // from the first, successful refresh
    }

    @Test
    fun refreshAll_honors_staleness_and_force() = runTest {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val src = FakeSource("u", detects = WellKnownCarriers.UPS)
        val r = repo(scope, src)
        settings.setSourceConfig("u", SourceConfig(enabled = true))
        val added = r.addParcel("Keyboard", "1Z999AA10123456784", null) as AddResult.Added
        r.refresh(added.parcel.id)
        src.trackedNumbers.clear()
        r.refreshAll(force = false) // just refreshed -> not stale
        assertTrue(src.trackedNumbers.isEmpty())
        clock.instant += 16.minutes // past FIFTEEN_MIN threshold
        r.refreshAll(force = false)
        assertEquals(1, src.trackedNumbers.size)
        settings.setRefreshFrequency(RefreshFrequency.MANUAL)
        clock.instant += 16.minutes
        r.refreshAll(force = false) // MANUAL: never automatic
        assertEquals(1, src.trackedNumbers.size)
        r.refreshAll(force = true) // force works even on MANUAL
        assertEquals(2, src.trackedNumbers.size)
    }

    @Test
    fun refreshAll_does_not_count_no_source_parcels_as_failures() = runTest {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val src = FakeSource("u")
        val r = repo(scope, src)
        // "u" is never enabled -> the parcel has no resolvable source.
        val added =
            r.addParcel("Mystery box", "1Z999AA10123456784", WellKnownCarriers.UPS)
                as AddResult.Added
        val summary = r.refreshAll(force = true)
        assertEquals(0, summary.failed)
        assertNull(summary.firstFailureReason)
        val p = r.observeParcel(added.parcel.id).first()!!
        assertEquals(TrackingStatus.UNKNOWN, p.status)
    }

    @Test
    fun refreshAll_survives_a_throwing_source_and_counts_one_failure() = runTest {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val src = ThrowingSource()
        val r = repo(scope, src)
        settings.setSourceConfig("boom", SourceConfig(enabled = true))
        r.addParcel("Keyboard", "1Z999AA10123456784", null)
        val summary = r.refreshAll(force = true)
        assertEquals(1, summary.failed)
        assertEquals(FailureReason.UNKNOWN, summary.firstFailureReason)
    }

    @Test
    fun archive_restore_and_sorting() = runTest {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val r = repo(scope)
        val a = r.addParcel("A", "1Z999AA10123456784", WellKnownCarriers.UPS) as AddResult.Added
        r.addParcel("B", "9400111899223300112", WellKnownCarriers.USPS)
        r.archive(a.parcel.id)
        assertEquals(listOf("B"), r.observeParcels(false).first().map { it.name })
        assertEquals(listOf("A"), r.observeParcels(true).first().map { it.name })
        r.restore(a.parcel.id)
        assertEquals(2, r.observeParcels(false).first().size)
    }

    @Test
    fun rename_updates_the_name_and_trims() = runTest {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val r = repo(scope)
        val a =
            r.addParcel("New package", "1Z999AA10123456784", WellKnownCarriers.UPS)
                as AddResult.Added
        r.rename(a.parcel.id, "  Baseball cap  ")
        assertEquals("Baseball cap", r.observeParcel(a.parcel.id).first()!!.name)
    }

    /**
     * A rename always has a prior name to fall back to, unlike addParcel (which has to invent "New
     * package"), so clearing the field reverts rather than writing a blank title.
     */
    @Test
    fun rename_to_blank_keeps_the_existing_name() = runTest {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val r = repo(scope)
        val a =
            r.addParcel("Baseball cap", "1Z999AA10123456784", WellKnownCarriers.UPS)
                as AddResult.Added
        r.rename(a.parcel.id, "   ")
        assertEquals("Baseball cap", r.observeParcel(a.parcel.id).first()!!.name)
    }

    @Test
    fun delete_returning_undo_removes_immediately_and_undo_restores_faithfully() = runTest {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val r = repo(scope)
        val a = r.addParcel("Cap", "1Z999AA10123456784", WellKnownCarriers.UPS) as AddResult.Added
        r.applySnapshot(
            a.parcel.id,
            TrackingSnapshot(
                status = TrackingStatus.IN_TRANSIT,
                events = listOf(TrackingEvent(clock.now(), "Departed facility", "Reno, NV")),
            ),
            sourceId = "ups",
        )
        val undo = r.deleteReturningUndo(a.parcel.id)
        assertNotNull(undo)
        assertNull(r.observeParcel(a.parcel.id).first()) // gone NOW, not after a grace period
        undo()
        val restored = r.observeParcel(a.parcel.id).first()
        assertNotNull(restored)
        assertEquals("Cap", restored.name)
        assertEquals(TrackingStatus.IN_TRANSIT, restored.status)
        assertEquals(listOf("Departed facility"), restored.events.map { it.description })
    }

    @Test
    fun same_number_readds_immediately_after_delete() = runTest {
        // The Pixel bug 2026-09-03: "deleted" must mean deleted — a re-add moments later may
        // never see the old row and answer Duplicate.
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val r = repo(scope)
        val a = r.addParcel("Cap", "1Z999AA10123456784", WellKnownCarriers.UPS) as AddResult.Added
        r.deleteReturningUndo(a.parcel.id)
        assertIs<AddResult.Added>(
            r.addParcel("Cap again", "1Z999AA10123456784", WellKnownCarriers.UPS)
        )
    }

    @Test
    fun undo_after_the_number_was_readded_does_not_duplicate() = runTest {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val r = repo(scope)
        val a = r.addParcel("Cap", "1Z999AA10123456784", WellKnownCarriers.UPS) as AddResult.Added
        val undo = r.deleteReturningUndo(a.parcel.id)!!
        val readded =
            r.addParcel("Cap again", "1Z999AA10123456784", WellKnownCarriers.UPS) as AddResult.Added
        undo() // stale undo tapped after the user already re-added the same number
        val all = r.observeParcels(false).first()
        assertEquals(listOf(readded.parcel.id), all.map { it.id })
    }

    @Test
    fun delete_returning_undo_on_missing_row_is_null() = runTest {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val r = repo(scope)
        assertNull(r.deleteReturningUndo("nope"))
    }

    @Test
    fun delete_removes_parcel() = runTest {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val r = repo(scope)
        val a = r.addParcel("A", "1Z999AA10123456784", WellKnownCarriers.UPS) as AddResult.Added
        r.delete(a.parcel.id)
        assertEquals(0, r.observeParcels(false).first().size)
        assertNull(r.observeParcel(a.parcel.id).first())
    }

    // --- Handoffs -------------------------------------------------------------------------

    private val handoff = Handoff(WellKnownCarriers.AMAZON_LOGISTICS, "TBA335777783614")

    private fun ev(iso: String, desc: String, loc: String? = null, st: TrackingStatus? = null) =
        TrackingEvent(Instant.parse(iso), desc, loc, st)

    private fun amazonSource(h: Handoff? = handoff) =
        FakeSource(
            "amazon",
            detects = WellKnownCarriers.AMAZON,
            trackResult =
                SourceResult.Success(
                    TrackingSnapshot(
                        TrackingStatus.SHIPPED,
                        handoff = h,
                        events =
                            listOf(
                                ev("2026-10-22T10:00:00Z", "Shipped", st = TrackingStatus.SHIPPED)
                            ),
                    )
                ),
        )

    private fun amzlSource() =
        FakeSource(
            "amzl",
            detects = WellKnownCarriers.AMAZON_LOGISTICS,
            trackResult =
                SourceResult.Success(
                    TrackingSnapshot(
                        TrackingStatus.OUT_FOR_DELIVERY,
                        etaDate = LocalDate(2026, 10, 23),
                        events =
                            listOf(
                                ev(
                                    "2026-10-23T10:00:00Z",
                                    "Out for delivery",
                                    "Vista, US",
                                    TrackingStatus.OUT_FOR_DELIVERY,
                                )
                            ),
                    )
                ),
        )

    @Test
    fun refresh_follows_the_handoff_through_its_own_source_and_merges() = runTest {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val amazon = amazonSource()
        val amzl = amzlSource()
        val r = repo(scope, amazon, amzl)
        settings.setSourceConfig("amazon", SourceConfig(enabled = true))
        settings.setSourceConfig("amzl", SourceConfig(enabled = true))
        val added = r.addParcel("Light bulbs", "112-0087174-7649828", null) as AddResult.Added
        assertTrue(r.refresh(added.parcel.id))
        assertEquals(listOf("TBA335777783614"), amzl.trackedNumbers)
        val p = r.observeParcel(added.parcel.id).first()!!
        assertEquals(handoff, p.handoff)
        assertEquals(TrackingStatus.OUT_FOR_DELIVERY, p.status)
        assertEquals(LocalDate(2026, 10, 23), p.etaDate)
        assertEquals(listOf(null, "amzl"), p.events.map { it.carrierCode })
        assertEquals("amazon", p.sourceId)
    }

    @Test
    fun a_secondary_failure_is_quiet_and_keeps_its_stored_rows() = runTest {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val amazon = amazonSource()
        val amzl = amzlSource()
        val r = repo(scope, amazon, amzl)
        settings.setSourceConfig("amazon", SourceConfig(enabled = true))
        settings.setSourceConfig("amzl", SourceConfig(enabled = true))
        val added = r.addParcel("Light bulbs", "112-0087174-7649828", null) as AddResult.Added
        r.refresh(added.parcel.id)
        amzl.trackResult = SourceResult.Failure(FailureReason.NOT_FOUND)
        val summary = r.refreshAll(force = true)
        assertEquals(0, summary.failed)
        val p = r.observeParcel(added.parcel.id).first()!!
        assertEquals(listOf("Shipped", "Out for delivery"), p.events.map { it.description })
        assertEquals(TrackingStatus.OUT_FOR_DELIVERY, p.status)
    }

    @Test
    fun a_disabled_secondary_source_still_records_the_handoff() = runTest {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val amazon = amazonSource()
        val amzl = amzlSource()
        val r = repo(scope, amazon, amzl)
        settings.setSourceConfig("amazon", SourceConfig(enabled = true))
        val added = r.addParcel("Light bulbs", "112-0087174-7649828", null) as AddResult.Added
        assertTrue(r.refresh(added.parcel.id))
        assertTrue(amzl.trackedNumbers.isEmpty())
        val p = r.observeParcel(added.parcel.id).first()!!
        assertEquals(handoff, p.handoff)
        assertEquals(TrackingStatus.SHIPPED, p.status)
    }

    @Test
    fun a_handoff_to_the_parcels_own_carrier_is_dropped() = runTest {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val amazon = amazonSource(Handoff(WellKnownCarriers.AMAZON, "112-0087174-7649828"))
        val amzl = amzlSource()
        val r = repo(scope, amazon, amzl)
        settings.setSourceConfig("amazon", SourceConfig(enabled = true))
        settings.setSourceConfig("amzl", SourceConfig(enabled = true))
        val added = r.addParcel("Light bulbs", "112-0087174-7649828", null) as AddResult.Added
        r.refresh(added.parcel.id)
        assertNull(r.observeParcel(added.parcel.id).first()!!.handoff)
        assertTrue(amzl.trackedNumbers.isEmpty())
    }

    @Test
    fun a_page_that_stops_printing_the_number_keeps_the_stored_handoff() = runTest {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val amazon = amazonSource()
        val amzl = amzlSource()
        val r = repo(scope, amazon, amzl)
        settings.setSourceConfig("amazon", SourceConfig(enabled = true))
        settings.setSourceConfig("amzl", SourceConfig(enabled = true))
        val added = r.addParcel("Light bulbs", "112-0087174-7649828", null) as AddResult.Added
        r.refresh(added.parcel.id)
        amazon.trackResult = SourceResult.Success(TrackingSnapshot(TrackingStatus.SHIPPED))
        r.refresh(added.parcel.id)
        assertEquals(handoff, r.observeParcel(added.parcel.id).first()!!.handoff)
        assertEquals(2, amzl.trackedNumbers.size)
    }

    @Test
    fun a_primary_whose_rows_all_match_the_secondarys_leaves_no_stale_copies() = runTest {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val amazon = amazonSource()
        val amzl = amzlSource()
        amazon.trackResult =
            SourceResult.Success(
                TrackingSnapshot(
                    TrackingStatus.OUT_FOR_DELIVERY,
                    handoff = handoff,
                    events =
                        listOf(
                            ev(
                                "2026-10-23T10:00:20Z",
                                "Package is out for delivery.",
                                null,
                                TrackingStatus.OUT_FOR_DELIVERY,
                            )
                        ),
                )
            )
        val r = repo(scope, amazon, amzl)
        settings.setSourceConfig("amazon", SourceConfig(enabled = true))
        val added = r.addParcel("Light bulbs", "112-0087174-7649828", null) as AddResult.Added
        r.refresh(added.parcel.id) // AMZL disabled: the row is stored untagged
        settings.setSourceConfig("amzl", SourceConfig(enabled = true))
        r.refresh(added.parcel.id)
        val p = r.observeParcel(added.parcel.id).first()!!
        assertEquals(
            listOf("Out for delivery" to "amzl"),
            p.events.map { it.description to it.carrierCode },
        )
    }

    @Test
    fun a_secondary_failure_keeps_the_eta_it_had_reported() = runTest {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val amazon = amazonSource()
        val amzl = amzlSource()
        amazon.trackResult =
            SourceResult.Success(
                TrackingSnapshot(
                    TrackingStatus.SHIPPED,
                    handoff = handoff,
                    etaDate = LocalDate(2026, 10, 24),
                )
            )
        val r = repo(scope, amazon, amzl)
        settings.setSourceConfig("amazon", SourceConfig(enabled = true))
        settings.setSourceConfig("amzl", SourceConfig(enabled = true))
        val added = r.addParcel("Light bulbs", "112-0087174-7649828", null) as AddResult.Added
        r.refresh(added.parcel.id)
        assertEquals(LocalDate(2026, 10, 23), r.observeParcel(added.parcel.id).first()!!.etaDate)
        amzl.trackResult = SourceResult.Failure(FailureReason.NETWORK)
        r.refresh(added.parcel.id)
        assertEquals(LocalDate(2026, 10, 23), r.observeParcel(added.parcel.id).first()!!.etaDate)
    }

    @Test
    fun a_secondary_that_never_answered_does_not_hold_the_primarys_eta() = runTest {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val amazon = amazonSource()
        val amzl = amzlSource()
        amzl.trackResult = SourceResult.Failure(FailureReason.NOT_FOUND)
        amazon.trackResult =
            SourceResult.Success(
                TrackingSnapshot(
                    TrackingStatus.SHIPPED,
                    handoff = handoff,
                    etaDate = LocalDate(2026, 10, 24),
                )
            )
        val r = repo(scope, amazon, amzl)
        settings.setSourceConfig("amazon", SourceConfig(enabled = true))
        settings.setSourceConfig("amzl", SourceConfig(enabled = true))
        val added = r.addParcel("Light bulbs", "112-0087174-7649828", null) as AddResult.Added
        r.refresh(added.parcel.id)
        amazon.trackResult =
            SourceResult.Success(
                TrackingSnapshot(
                    TrackingStatus.SHIPPED,
                    handoff = handoff,
                    etaDate = LocalDate(2026, 10, 25),
                )
            )
        r.refresh(added.parcel.id)
        assertEquals(LocalDate(2026, 10, 25), r.observeParcel(added.parcel.id).first()!!.etaDate)
    }
}
