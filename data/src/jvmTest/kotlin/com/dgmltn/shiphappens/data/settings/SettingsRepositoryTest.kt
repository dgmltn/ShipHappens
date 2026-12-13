package com.dgmltn.shiphappens.data.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.dgmltn.shiphappens.source.api.SourceConfig
import kotlin.test.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.*
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalTime
import okio.Path.Companion.toPath

class SettingsRepositoryTest {
    private fun repo(scope: CoroutineScope): SettingsRepository {
        val dir = kotlin.io.path.createTempDirectory("settings").toString()
        val ds =
            PreferenceDataStoreFactory.createWithPath(scope = scope) {
                "$dir/app.preferences_pb".toPath()
            }
        return SettingsRepository(ds)
    }

    @Test
    fun defaults_are_spec_defaults() = runTest {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val r = repo(scope)
        val s = r.settings.first()
        assertTrue(s.autoClipboardImport)
        assertEquals(RefreshFrequency.FIFTEEN_MIN, s.refreshFrequency)
        assertTrue(s.sourceConfigs.isEmpty())
        scope.cancel()
    }

    @Test
    fun source_config_roundtrips() = runTest {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val r = repo(scope)
        val cfg = SourceConfig(enabled = true, values = mapOf("apiKey" to "key-1"))
        r.setSourceConfig("ups", cfg)
        assertEquals(cfg, r.settings.first().sourceConfigs["ups"])
        assertNull(r.settings.first().sourceConfigs["never-set"])
        scope.cancel()
    }

    /** Regression: two concurrent field writes to the SAME source must not clobber each other. */
    @Test
    fun concurrent_updates_to_same_source_both_persist() = runTest {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val r = repo(scope)
        withContext(Dispatchers.Default) { // real threads: genuinely concurrent edits
            listOf(
                    async {
                        r.updateSourceConfig("ups") {
                            it.copy(values = it.values + ("clientId" to "abc"))
                        }
                    },
                    async {
                        r.updateSourceConfig("ups") {
                            it.copy(values = it.values + ("clientSecret" to "shh"))
                        }
                    },
                )
                .awaitAll()
        }
        val cfg = r.settings.first().sourceConfigs.getValue("ups")
        assertEquals("abc", cfg["clientId"])
        assertEquals("shh", cfg["clientSecret"])
        scope.cancel()
    }

    @Test
    fun frequency_and_clipboard_persist() = runTest {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val r = repo(scope)
        r.setRefreshFrequency(RefreshFrequency.MANUAL)
        r.setAutoClipboardImport(false)
        val s = r.settings.first()
        assertEquals(RefreshFrequency.MANUAL, s.refreshFrequency)
        assertFalse(s.autoClipboardImport)
        scope.cancel()
    }

    @Test
    fun daily_update_defaults_to_off_at_eight() = runTest {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val r = repo(scope)
        val s = r.settings.first()
        assertFalse(s.dailyUpdateEnabled)
        assertEquals(LocalTime(8, 0), s.dailyUpdateTime)
        assertEquals(emptySet(), s.signInNaggedSourceIds)
        scope.cancel()
    }

    @Test
    fun daily_update_fields_round_trip() = runTest {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val r = repo(scope)
        r.setDailyUpdateEnabled(true)
        r.setDailyUpdateTime(LocalTime(6, 45))
        r.setSignInNaggedSourceIds(setOf("ups", "amazon"))
        val s = r.settings.first()
        assertTrue(s.dailyUpdateEnabled)
        assertEquals(LocalTime(6, 45), s.dailyUpdateTime)
        assertEquals(setOf("ups", "amazon"), s.signInNaggedSourceIds)
        scope.cancel()
    }

    @Test
    fun corrupt_time_falls_back_to_eight() = runTest {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val r = repo(scope)
        r.setDailyUpdateTime(LocalTime(6, 45))
        r.writeRawDailyUpdateTimeForTest("not-a-time")
        assertEquals(LocalTime(8, 0), r.settings.first().dailyUpdateTime)
        scope.cancel()
    }

    @Test
    fun empty_nag_string_is_an_empty_set_not_a_blank_id() = runTest {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val r = repo(scope)
        r.setSignInNaggedSourceIds(setOf("ups"))
        r.setSignInNaggedSourceIds(emptySet())
        assertEquals(emptySet(), r.settings.first().signInNaggedSourceIds)
        scope.cancel()
    }
}
