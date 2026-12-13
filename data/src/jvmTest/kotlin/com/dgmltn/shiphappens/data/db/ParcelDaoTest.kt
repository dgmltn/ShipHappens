package com.dgmltn.shiphappens.data.db

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.dgmltn.shiphappens.domain.*
import kotlin.test.*
import kotlin.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest

class ParcelDaoTest {
    private fun db(): ShipHappensDb =
        Room.inMemoryDatabaseBuilder<ShipHappensDb>().setDriver(BundledSQLiteDriver()).build()

    private fun parcel(id: String, archived: Boolean = false) =
        Parcel(
            id = id,
            name = "Parcel $id",
            trackingNumber = "1Z-$id",
            carrier = WellKnownCarriers.UPS,
            status = TrackingStatus.IN_TRANSIT,
            isArchived = archived,
            createdAt = Instant.fromEpochMilliseconds(1000),
        )

    @Test
    fun upsert_and_observe_by_archived_flag() = runTest {
        val dao = db().parcelDao()
        dao.upsertParcel(parcel("a").toEntity())
        dao.upsertParcel(parcel("b", archived = true).toEntity(archivedAt = 5))
        assertEquals(listOf("a"), dao.observe(archived = false).first().map { it.parcel.id })
        assertEquals(listOf("b"), dao.observe(archived = true).first().map { it.parcel.id })
    }

    @Test
    fun events_roundtrip_and_replace() = runTest {
        val dao = db().parcelDao()
        dao.upsertParcel(parcel("a").toEntity())
        val ev =
            TrackingEvent(
                Instant.fromEpochMilliseconds(2000),
                "Departed facility",
                "Memphis, TN",
                TrackingStatus.IN_TRANSIT,
            )
        dao.replaceEvents("a", listOf(ev.toEntity("a")))
        dao.replaceEvents("a", listOf(ev.toEntity("a"))) // replace, not append
        val domain = dao.getById("a")!!.toDomain()
        assertEquals(1, domain.events.size)
        assertEquals("Departed facility", domain.events[0].description)
        assertEquals("Memphis, TN", domain.events[0].location)
    }

    @Test
    fun duplicate_scans_collapse_to_the_first_copy() = runTest {
        val dao = db().parcelDao()
        dao.upsertParcel(parcel("a").toEntity())
        dao.upsertParcel(parcel("b").toEntity())
        val picked =
            TrackingEvent(
                Instant.fromEpochMilliseconds(2000),
                "Picked up",
                "Sparks, NV",
                TrackingStatus.SHIPPED,
            )
        val label = TrackingEvent(Instant.fromEpochMilliseconds(1000), "Label created")
        dao.insertEvents(listOf(label, label, picked, picked).map { it.toEntity("a") })
        dao.insertEvents(listOf(picked.toEntity("b")))
        dao.deleteDuplicateEvents()
        assertEquals(listOf(label, picked), dao.getById("a")!!.toDomain().events)
        assertEquals(listOf(picked), dao.getById("b")!!.toDomain().events)
    }

    @Test
    fun delay_note_roundtrips() = runTest {
        val dao = db().parcelDao()
        dao.upsertParcel(parcel("a").copy(delayNote = "Delayed by weather").toEntity())
        assertEquals("Delayed by weather", dao.getById("a")!!.toDomain().delayNote)
        dao.upsertParcel(parcel("b").toEntity())
        assertNull(dao.getById("b")!!.toDomain().delayNote)
    }

    @Test
    fun archive_and_restore() = runTest {
        val dao = db().parcelDao()
        dao.upsertParcel(parcel("a").toEntity())
        dao.archive("a", at = 99)
        assertTrue(dao.observe(archived = true).first().single().parcel.isArchived)
        dao.restore("a")
        assertFalse(dao.observe(archived = false).first().single().parcel.isArchived)
    }

    @Test
    fun delete_removes_parcel_and_cascades_events() = runTest {
        val dao = db().parcelDao()
        dao.upsertParcel(parcel("a").toEntity())
        val ev =
            TrackingEvent(
                Instant.fromEpochMilliseconds(2000),
                "Departed facility",
                "Memphis, TN",
                TrackingStatus.IN_TRANSIT,
            )
        dao.replaceEvents("a", listOf(ev.toEntity("a")))
        dao.deleteParcel("a")
        assertNull(dao.getById("a"))
    }

    @Test
    fun domain_mapper_roundtrip() = runTest {
        val dao = db().parcelDao()
        val original =
            parcel("a")
                .copy(
                    etaDate = kotlinx.datetime.LocalDate(2026, 7, 15),
                    etaWindowStart = kotlinx.datetime.LocalTime(18, 0),
                    etaWindowEnd = kotlinx.datetime.LocalTime(20, 0),
                    latestLocation = "Louisville, KY",
                    sourceId = "ups",
                )
        dao.upsertParcel(original.toEntity())
        assertEquals(original, dao.getById("a")!!.toDomain())
    }

    @Test
    fun handoff_and_event_carrier_roundtrip() = runTest {
        val dao = db().parcelDao()
        val original =
            parcel("a")
                .copy(handoff = Handoff(WellKnownCarriers.AMAZON_LOGISTICS, "TBA335777783614"))
        dao.upsertParcel(original.toEntity())
        val ev =
            TrackingEvent(
                Instant.fromEpochMilliseconds(2000),
                "Out for delivery",
                "Vista, US",
                TrackingStatus.OUT_FOR_DELIVERY,
                carrierCode = "amzl",
            )
        dao.replaceEvents("a", listOf(ev.toEntity("a")))
        val read = dao.getById("a")!!.toDomain()
        assertEquals(original.handoff, read.handoff)
        assertEquals("amzl", read.events.single().carrierCode)
    }

    @Test
    fun an_unknown_handoff_carrier_reads_as_no_handoff() = runTest {
        val dao = db().parcelDao()
        dao.upsertParcel(
            parcel("a").toEntity().copy(handoffCarrierCode = "pigeon", handoffTrackingNumber = "X1")
        )
        assertNull(dao.getById("a")!!.toDomain().handoff)
    }
}
