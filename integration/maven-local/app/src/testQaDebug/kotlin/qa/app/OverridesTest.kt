package qa.app

import dev.androidbroadcast.featured.overrides.FeaturedOverrides
import dev.androidbroadcast.featured.overrides.FileOverrideStorage
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OverridesTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun qaValues() =
        runBlocking {
            checkOverride(FeaturedOverrides(FileOverrideStorage(temp.root.resolve("qa").path)))
        }
}
