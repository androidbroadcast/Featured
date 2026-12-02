import dev.androidbroadcast.featured.ConfigValues
import dev.androidbroadcast.featured.generated.GeneratedLocalFlagsRoot
import dev.androidbroadcast.featured.generated.getAuditCount
import dev.androidbroadcast.featured.generated.getAuditCount_remote

// References the auto-wired generated object so this fixture only compiles if the plugin wired
// build/generated/featured/commonMain into the `main` source set AND ran generateConfigParam
// first. The compile succeeding IS the wiring assertion (stronger than reading a src-dir probe).
internal val darkModeKey: String = GeneratedLocalFlagsRoot.darkMode.key

fun main() {
    val values = ConfigValues()
    check(values.getAuditCount() == 1)
    check(values.getAuditCount_remote().value == 2)
    val expected = "Use \"Beta\" | \$5\nC:\\path"
    check(GeneratedLocalFlagsRoot.checkoutLabel.defaultValue == expected)
    check(GeneratedLocalFlagsRoot.darkMode.description == expected)
    check(GeneratedLocalFlagsRoot.darkMode.category == expected)
}
