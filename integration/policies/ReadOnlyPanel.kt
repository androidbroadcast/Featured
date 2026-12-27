package probe

import dev.androidbroadcast.featured.inspector.GeneratedInspectorGroups

public fun panelCheck(): String {
    check(GeneratedInspectorGroups.groups().keys == setOf("CheckoutFlags", "BridgeFlags"))
    return "QA passed"
}

public fun main() {
    println(panelCheck())
}
