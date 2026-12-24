@file:Suppress("ktlint:standard:function-naming")

package dev.androidbroadcast.featured

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.window.ComposeUIViewController
import androidx.compose.ui.window.DialogProperties
import dev.androidbroadcast.featured.overrides.FeaturedOverrides
import dev.androidbroadcast.featured.overrides.FileOverrideStorage
import platform.Foundation.NSHomeDirectory
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUUID
import platform.UIKit.UIViewController

// A UI test must never clear the tester's persisted overrides on an existing simulator.
private val installation by lazy {
    val path =
        if ("-checkoutLabUITest" in NSProcessInfo.processInfo.arguments) {
            NSTemporaryDirectory() + "/checkout-${NSUUID().UUIDString}.flags"
        } else {
            NSHomeDirectory() + "/Library/Application Support/Featured/overrides.flags"
        }
    FeaturedOverrides(FileOverrideStorage(path))
}

public fun DebugViewController(): UIViewController =
    ComposeUIViewController {
        DebugSampleApp(
            installation,
            inspectorProperties =
                DialogProperties(
                    usePlatformDefaultWidth = false,
                    usePlatformInsets = false,
                    useSoftwareKeyboardInset = false,
                    scrimColor = Color.Transparent,
                ),
        )
    }
