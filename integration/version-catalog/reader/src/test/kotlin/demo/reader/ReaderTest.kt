package demo.reader

import demo.flags.DemoFlags
import dev.androidbroadcast.featured.testing.testConfigValues
import org.junit.Assert.assertEquals
import org.junit.Test

class ReaderTest {
    @Test
    fun readsTransitiveFlags() {
        for (banner in listOf(false, true)) {
            val values = testConfigValues { set(DemoFlags.banner, banner) }
            assertEquals(banner, values.showBanner())
        }
    }
}
