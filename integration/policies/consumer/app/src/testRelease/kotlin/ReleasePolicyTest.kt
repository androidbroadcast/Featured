package probe.app

import dev.androidbroadcast.featured.Featured
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import probe.bridge.selection

class ReleasePolicyTest {
    @Test
    fun applicationAndLibraryUseTheSelectedReleaseProfile() =
        runBlocking {
            Featured.create().use { session ->
                // The control profile replaces only the library flag, leaving the local category rule intact.
                assertEquals(BuildConfig.FLAVOR == "beta", session.configValues.isEntryEnabled())
            }
            for (remote in listOf(false, true)) {
                val express =
                    when (BuildConfig.FLAVOR) {
                        "alpha" -> false
                        "beta" -> true
                        "control" -> remote
                        else -> error("Unexpected flavor")
                    }
                val route = if (express) "FT_EXPRESS_8392" else "FT_STANDARD_6321"
                val gift = if (remote) "FT_GIFT_1945" else "FT_REGULAR_2076"
                assertEquals("$route/$gift", selection(remote))
            }
        }
}
