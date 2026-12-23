@file:OptIn(dev.androidbroadcast.featured.FeaturedInternalApi::class)

package qa.app

import dev.androidbroadcast.featured.Source
import dev.androidbroadcast.featured.parameters
import dev.androidbroadcast.featured.testing.testConfigValues
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import qa.binary.BinaryFlags
import qa.binary.isBannerEnabled
import qa.library.LibraryFlags
import qa.shared.SharedFlags

class InspectorTest {
    @Test
    fun usesActualGroupsFromTheSelectedRuntimeGraph() {
        val groups = inspectorGroups()
        assertEquals(
            setOf(
                "AppFlags",
                "BinaryFlags",
                "BridgeFlags",
                "qa.hidden.LibraryFlags",
                "qa.library.LibraryFlags",
                "PolicyFlags",
                "SharedFlags",
            ),
            groups.keys,
        )
        assertSame(AppFlags, groups["AppFlags"])
        assertSame(BinaryFlags, groups["BinaryFlags"])
        assertSame(SharedFlags, groups["SharedFlags"])
        assertSame(LibraryFlags, groups["qa.library.LibraryFlags"])

        val flags = groups.values.flatMap { it.parameters() }
        val byKey = flags.associateBy { it.key }
        assertEquals(flags.size, byKey.size)
        val values = testConfigValues()
        assertEquals(40, values[byKey.getValue("app.limit")])
        assertEquals(2, values[byKey.getValue("lib.count")])
        assertEquals(1, values[byKey.getValue("shared.target")])
        assertEquals(false, values[byKey.getValue("bridge.badge")])
        assertEquals(5, values[byKey.getValue("hidden.discount")])
        val banner = values.inspect(byKey.getValue("binary.banner"))
        assertEquals(Source.FORCED, banner.source)
        assertEquals(values.isBannerEnabled(), banner.value)
    }
}
