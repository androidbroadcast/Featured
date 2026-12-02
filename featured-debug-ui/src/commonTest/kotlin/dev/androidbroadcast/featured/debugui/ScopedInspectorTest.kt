package dev.androidbroadcast.featured.debugui

import dev.androidbroadcast.featured.ConfigParam
import dev.androidbroadcast.featured.ConfigValue
import dev.androidbroadcast.featured.FlagScope
import dev.androidbroadcast.featured.testing.fakeConfigValues
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ScopedInspectorTest {
    @Test
    fun baseDefaultAndScopedRowsSurviveVariantWritesAndReset() =
        runTest {
            val registryLocal = ConfigParam("banner", false, FlagScope.LOCAL)
            val remote = ConfigParam("banner", "off", FlagScope.REMOTE)
            for (accessorDefault in listOf(true, false)) {
                // Android debug and release descriptors can differ from the registry's base default.
                val accessor = ConfigParam("banner", accessorDefault, FlagScope.LOCAL)
                val values = fakeConfigValues { set(remote, "on") }
                var rows = emptyMap<String, DebugFlagItem<*>>()
                val collector =
                    backgroundScope.launch {
                        collectInspectorItems(values, listOf(registryLocal, remote), { throw it }, {}) { rows = it }
                    }
                runCurrent()
                assertEquals(accessorDefault, values.getValue(accessor).value)
                assertEquals(false, rows.getValue("LOCAL:banner").currentValue)
                assertEquals(ConfigValue.Source.DEFAULT, rows.getValue("LOCAL:banner").source)
                val remoteRow = rows.getValue("REMOTE:banner")
                assertFalse(remoteRow.canEdit)
                assertEquals("on", remoteRow.currentValue)
                assertEquals(ConfigValue.Source.REMOTE, remoteRow.source)
                values.override(accessor, true)
                runCurrent()
                val local = rows.getValue("LOCAL:banner")
                assertTrue(local.canEdit)
                assertEquals(true, local.currentValue)
                assertEquals(false, local.defaultValue)
                assertEquals(ConfigValue.Source.LOCAL, local.source)
                assertEquals(remoteRow, rows.getValue("REMOTE:banner"))
                values.resetOverride(accessor)
                runCurrent()
                assertEquals(false, rows.getValue("LOCAL:banner").currentValue)
                assertEquals(ConfigValue.Source.DEFAULT, rows.getValue("LOCAL:banner").source)
                assertEquals(remoteRow, rows.getValue("REMOTE:banner"))
                collector.cancel()
            }
        }
}
