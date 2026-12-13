package com.dgmltn.shiphappens.data.source

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.dgmltn.shiphappens.data.settings.SettingsRepository
import com.dgmltn.shiphappens.domain.*
import com.dgmltn.shiphappens.source.api.*
import kotlin.test.*
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import okio.Path.Companion.toPath

class SourceRegistryTest {
    private fun settings(scope: CoroutineScope): SettingsRepository {
        val dir = kotlin.io.path.createTempDirectory("reg").toString()
        return SettingsRepository(
            PreferenceDataStoreFactory.createWithPath(scope = scope) {
                "$dir/s.preferences_pb".toPath()
            }
        )
    }

    private fun parcel(sourceId: String? = null, tracking: String = "1Z999AA10123456784") =
        Parcel(
            id = "p",
            name = "P",
            trackingNumber = tracking,
            carrier = WellKnownCarriers.UPS,
            sourceId = sourceId,
            createdAt = Instant.fromEpochMilliseconds(0),
        )

    @Test
    fun pinned_source_wins_when_enabled() = runTest {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val s = settings(scope)
        val pinned = FakeSource("pinned")
        val other = FakeSource("other", detects = WellKnownCarriers.UPS)
        s.setSourceConfig("pinned", SourceConfig(enabled = true))
        s.setSourceConfig("other", SourceConfig(enabled = true))
        val reg = SourceRegistry(listOf(other, pinned), s)
        assertEquals("pinned", reg.sourceFor(parcel(sourceId = "pinned"))!!.descriptor.id)
        scope.cancel()
    }

    @Test
    fun no_enabled_source_returns_null() = runTest {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val reg = SourceRegistry(listOf(FakeSource("x")), settings(scope))
        assertNull(reg.sourceFor(parcel()))
        scope.cancel()
    }

    @Test
    fun pure_sourceFor_resolves_against_supplied_configs() = runTest {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val src = FakeSource("u", detects = WellKnownCarriers.UPS)
        val reg = SourceRegistry(listOf(src), settings(scope))
        assertEquals(
            "u",
            reg.sourceFor(parcel(), mapOf("u" to SourceConfig(enabled = true)))!!.descriptor.id,
        )
        scope.cancel()
    }

    @Test
    fun pure_sourceFor_ignores_disabled_and_stub_sources() = runTest {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val live = FakeSource("live", detects = WellKnownCarriers.UPS)
        val stub = FakeSource("stub", detects = WellKnownCarriers.UPS, implemented = false)
        val reg = SourceRegistry(listOf(live, stub), settings(scope))
        assertNull(reg.sourceFor(parcel(), emptyMap())) // disabled
        assertNull(
            reg.sourceFor(parcel(), mapOf("stub" to SourceConfig(enabled = true)))
        ) // stub only
        scope.cancel()
    }

    @Test
    fun detectCarrier_uses_builtins_before_sources() = runTest {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val s = settings(scope)
        val dhl = Carrier("dhl", "DHL")
        val src = FakeSource("u", detects = dhl)
        s.setSourceConfig("u", SourceConfig(enabled = true))
        val reg = SourceRegistry(listOf(src), s)
        assertEquals(WellKnownCarriers.UPS, reg.detectCarrier("1Z999AA10123456784"))
        assertEquals(dhl, reg.detectCarrier("XX99887766554433"))
        scope.cancel()
    }

    @Test
    fun sourceForNumber_picks_the_enabled_source_that_claims_it() = runTest {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val s = settings(scope)
        val amzl = FakeSource("amzl", detects = WellKnownCarriers.AMAZON_LOGISTICS)
        val ups = FakeSource("ups", detects = null)
        s.setSourceConfig("amzl", SourceConfig(enabled = true))
        s.setSourceConfig("ups", SourceConfig(enabled = true))
        assertEquals(
            "amzl",
            SourceRegistry(listOf(ups, amzl), s).sourceForNumber("TBA335777783614")!!.descriptor.id,
        )
        scope.cancel()
    }

    @Test
    fun sourceForNumber_ignores_disabled_and_stub_sources() = runTest {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val s = settings(scope)
        val disabled = FakeSource("off", detects = WellKnownCarriers.AMAZON_LOGISTICS)
        val stub =
            FakeSource("stub", detects = WellKnownCarriers.AMAZON_LOGISTICS, implemented = false)
        s.setSourceConfig("stub", SourceConfig(enabled = true))
        assertNull(SourceRegistry(listOf(disabled, stub), s).sourceForNumber("TBA335777783614"))
        scope.cancel()
    }
}
