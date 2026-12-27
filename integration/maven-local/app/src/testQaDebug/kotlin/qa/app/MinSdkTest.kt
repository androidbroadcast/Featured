package qa.app

import android.app.Application
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.androidbroadcast.featured.Featured
import dev.androidbroadcast.featured.Source
import dev.androidbroadcast.featured.overrides.FeaturedOverrides
import dev.androidbroadcast.featured.overrides.FileOverrideStorage
import dev.androidbroadcast.featured.overrides.override
import dev.androidbroadcast.featured.overrides.overrides
import dev.androidbroadcast.featured.overrides.resetOverride
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import qa.library.getCount
import qa.shared.getTargetNumber

@RunWith(AndroidJUnit4::class)
@Config(manifest = Config.NONE, sdk = [23])
class MinSdkTest {
    @Test
    fun generatedReadersAndFileOverrides() =
        runBlocking {
            assertEquals(23, Build.VERSION.SDK_INT)
            val context = ApplicationProvider.getApplicationContext<Application>()
            val path = context.filesDir.resolve("checkout.flags").absolutePath

            suspend fun open() = Featured.create { overrides(FeaturedOverrides(FileOverrideStorage(path))) }

            val saved =
                open().use { app ->
                    val values = app.configValues
                    assertEquals(40, values.getMaxItems())
                    assertEquals(2, values.getCount())
                    assertEquals(1, values.getTargetNumber())
                    values.override(AppFlags.maxItems, 6)
                    values.snapshot()
                }
            open().use { app ->
                val values = app.configValues
                assertEquals(6, values.getMaxItems())
                assertEquals(Source.OVERRIDE, values.inspect(AppFlags.maxItems).source)
                values.resetOverride(AppFlags.maxItems)
                assertEquals(40, values.getMaxItems())
            }
            assertEquals(6, saved.getMaxItems())
            open().use { assertEquals(40, it.configValues.getMaxItems()) }
        }
}
