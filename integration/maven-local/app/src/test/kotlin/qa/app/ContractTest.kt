package qa.app

import dev.androidbroadcast.featured.Featured
import dev.androidbroadcast.featured.testing.junit4.FeaturedRule
import dev.androidbroadcast.featured.testing.junit4.TestEnvironment
import dev.androidbroadcast.featured.testing.testConfigValues
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import qa.binary.BinaryFlags
import qa.binary.isExperimentEnabled
import qa.library.LibraryFlags
import qa.library.getCount
import qa.library.getDuration
import qa.library.getFactor
import qa.library.readLabel
import qa.shared.getTargetNumber

class ContractTest {
    private var installed: Featured? = null

    @get:Rule val rule =
        FeaturedRule(
            TestEnvironment { session ->
                installed = session
                AutoCloseable { installed = null }
            },
        ) { remote { put("size", "71") } }

    @Test fun ownVariantAndBinaryPolicy() {
        val values = testConfigValues()
        assertEquals(false, values.isExperimentEnabled())
        assertTrue(testConfigValues { set(BinaryFlags.experiment, true) }.isExperimentEnabled())
        val debug = BuildConfig.BUILD_TYPE == "debug"
        val expected =
            when (BuildConfig.FLAVOR + BuildConfig.BUILD_TYPE) {
                "qadebug" -> 40
                "proddebug" -> 30
                "qarelease" -> 22
                "prodrelease" -> 21
                "qastaging" -> 80
                else -> 20
            }
        assertEquals(expected, values.getMaxItems())
        assertEquals(if (debug) 2 else 3, values.getCount())
        var calls = 0
        assertEquals(
            debug,
            libraryProbe {
                calls++
                values
            },
        )
        assertEquals(1, calls)
        assertTrue(binaryProbe(values))
        assertEquals(listOf(Int.MIN_VALUE, Long.MIN_VALUE, -0.0, "К оплате\n\"5\$\""), fixedTypes(values))
        assertTrue(policyProbe(values))
        assertEquals(1, values.getTargetNumber())
        assertEquals("Pay", values.readHeading())
        assertEquals("Hello", values.readLabel())
        assertEquals(1.25, values.getRatio(), 0.0)
        assertEquals(0.5, values.getFactor(), 0.0)
        assertEquals(9000000000L, values.getDurationMs())
        assertEquals(8000L, values.getDuration())
        assertEquals(expected == 40, values.isCheckoutEnabled())
        val live = checkNotNull(installed).configValues
        val group = kotlinx.coroutines.runBlocking { live.snapshot(AppFlags) }
        assertEquals(71, group.maxItems)
        assertEquals(live.inspect(AppFlags.maxItems), group.inspect(AppFlags.maxItems))
        assertEquals(live.getMaxItems(), live[AppFlags.maxItems])
        assertEquals(71, live.getCount())
        assertEquals(71, live.getMaxItems())
        assertEquals(0, rule.remote.refreshCount)
        val seeded = testConfigValues { set(LibraryFlags.safe, false) }
        assertEquals(false, policyProbe(seeded))
    }
}
