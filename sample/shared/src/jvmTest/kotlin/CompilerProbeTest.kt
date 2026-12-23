package dev.androidbroadcast.featured.sample

import dev.androidbroadcast.featured.Featured
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

internal class CompilerProbeTest {
    @Test
    fun receiverIsEvaluatedExactlyOnce() =
        runTest {
            val app = Featured.create()
            var calls = 0
            assertFalse(
                fixedProbe {
                    calls++
                    app.configValues
                },
            )
            assertEquals(1, calls)
            assertTrue(applicationProbe(app.configValues))
            assertFalse(dynamicProbe(app.configValues))
            app.close()
        }
}
