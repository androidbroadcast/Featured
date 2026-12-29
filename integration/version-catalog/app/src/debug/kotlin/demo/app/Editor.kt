package demo.app

import dev.androidbroadcast.featured.ConfigValues
import dev.androidbroadcast.featured.overrides.OverrideChoice
import dev.androidbroadcast.featured.overrides.overrideEditor

internal suspend fun ConfigValues.verifyEditor() {
    val editor = overrideEditor()
    check(editor.rows().map { it.key }.toSet() == setOf("demo.banner", "demo.rollout", "demo.badge"))
    editor.select("demo.banner", OverrideChoice.On)
    check(editor.rows().single { it.key == "demo.banner" }.choice == OverrideChoice.On)
    editor.undo()
}
