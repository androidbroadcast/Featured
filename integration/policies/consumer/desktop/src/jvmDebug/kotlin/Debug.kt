package probe.desktop

import dev.androidbroadcast.featured.inspector.GeneratedInspectorGroups

public fun main() {
    main(emptyArray())
    println("QA groups = " + GeneratedInspectorGroups.groups().keys.sorted())
}
