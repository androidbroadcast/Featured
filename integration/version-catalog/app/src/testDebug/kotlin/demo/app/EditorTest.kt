package demo.app

import dev.androidbroadcast.featured.Featured
import dev.androidbroadcast.featured.overrides.FeaturedOverrides
import dev.androidbroadcast.featured.overrides.FileOverrideStorage
import dev.androidbroadcast.featured.overrides.overrides
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EditorTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun usesTheDebugCatalogWithoutInspector() =
        runBlocking {
            val store = FileOverrideStorage(folder.root.resolve("overrides").path)
            Featured.create { overrides(FeaturedOverrides(store)) }.use {
                it.configValues.verifyEditor()
                check(store.load().isEmpty())
            }
        }
}
