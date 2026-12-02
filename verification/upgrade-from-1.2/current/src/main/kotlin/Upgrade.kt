import dev.androidbroadcast.featured.ConfigParam
import dev.androidbroadcast.featured.ConfigValue
import dev.androidbroadcast.featured.ConfigValues
import dev.androidbroadcast.featured.javaprefs.JavaPreferencesConfigValueProvider
import fixture.regenerated.GeneratedLocalFlagsRoot
import fixture.regenerated.GeneratedRemoteFlagsRoot
import java.util.prefs.Preferences

// The inventory includes legacy keys that the migration leaves untouched.
private fun Preferences.migrateOverrides(
    legacyKeys: Set<String>,
    destinations: Map<String, String>,
) {
    require(legacyKeys.containsAll(destinations.keys)) { "Unknown legacy key" }
    require(destinations.values.none { it in legacyKeys }) { "Destination overlaps a legacy key" }
    require(destinations.values.toSet().size == destinations.size) { "Duplicate destination" }
    for ((legacy, destination) in destinations) {
        val value = get(legacy, null) ?: continue
        if (get(destination, null) == null) put(destination, value)
        flush()
        remove(legacy)
        flush()
    }
}

suspend fun main(args: Array<String>) {
    require(args.size == 2 && args[1] in setOf("migrate", "restart"))
    val nodeName = args[0]
    require(Regex("featured-upgrade-[A-Za-z0-9-]+").matches(nodeName))
    val node = Preferences.userRoot().node(nodeName)
    val legacyLocal = legacyLocalFlag()
    val legacyRemote = legacyRemoteFlag()
    val handwritten = ConfigParam("attempts", 1)
    val local = GeneratedLocalFlagsRoot.newCheckout
    val remote = GeneratedRemoteFlagsRoot.newCheckout

    suspend fun open() =
        ConfigValues(localProvider = JavaPreferencesConfigValueProvider(node)).also {
            it.initialize()
            it.warmUp(listOf(handwritten, local, remote, legacyLocal, legacyRemote))
        }

    fun migrate() {
        node.migrateOverrides(
            setOf("attempts", "new_checkout", "legacy_local", "legacy_remote"),
            mapOf(
                "attempts" to handwritten.localStorageKey(),
                "new_checkout" to local.localStorageKey(),
                "legacy_local" to legacyLocal.localStorageKey(),
                "legacy_remote" to legacyRemote.localStorageKey(),
            ),
        )
    }

    var keepForRestart = false
    try {
        if (args[1] == "restart") {
            migrate()
            val restarted = open()
            check(restarted.getValueCached(local) == ConfigValue(false, ConfigValue.Source.DEFAULT))
            check(restarted.getValueCached(handwritten) == ConfigValue(9, ConfigValue.Source.LOCAL))
            check(restarted.getValueCached(remote) == ConfigValue(false, ConfigValue.Source.DEFAULT))
            for (flag in listOf(legacyLocal, legacyRemote)) {
                check(restarted.getValueCached(flag) == ConfigValue(true, ConfigValue.Source.LOCAL))
            }
            return
        }
        check(node.getBoolean("new_checkout", false) && node.getInt("attempts", 0) == 8)
        // Even an unmigrated legacy key can collide with another flag's planned destination.
        val conflicts = node.node("overlap")
        conflicts.put("safe", "keep")
        conflicts.put("x", "first")
        conflicts.put("LOCAL:x", "second")

        fun stored() = conflicts.keys().associateWith { conflicts.get(it, null) }
        val original = stored()
        val failure =
            runCatching {
                conflicts.migrateOverrides(original.keys, mapOf("safe" to "ANY:safe", "x" to "LOCAL:x"))
            }.exceptionOrNull()
        check(failure is IllegalArgumentException && failure.message == "Destination overlaps a legacy key")
        check(stored() == original)
        check(legacyLocal.localStorageKey() == "ANY:legacy_local")
        check(legacyRemote.localStorageKey() == "ANY:legacy_remote")
        val before = open()
        check(before.getValueCached(local) == ConfigValue(false, ConfigValue.Source.DEFAULT))
        check(before.getValueCached(handwritten) == ConfigValue(1, ConfigValue.Source.DEFAULT))
        migrate()
        val after = open()
        check(after.getValueCached(local) == ConfigValue(true, ConfigValue.Source.LOCAL))
        check(after.getValueCached(handwritten) == ConfigValue(8, ConfigValue.Source.LOCAL))
        check(after.getValueCached(remote) == ConfigValue(false, ConfigValue.Source.DEFAULT))
        for (flag in listOf(legacyLocal, legacyRemote)) {
            check(after.getValueCached(flag) == ConfigValue(true, ConfigValue.Source.LOCAL))
        }
        after.resetOverride(local)
        after.override(handwritten, 9)
        node.flush()
        keepForRestart = true
    } finally {
        if (!keepForRestart) {
            node.removeNode()
            Preferences.userRoot().flush()
        }
    }
}
