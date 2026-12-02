package dev.androidbroadcast.featured

import platform.Foundation.NSLog

internal actual fun logProviderError(e: Throwable) {
    // NSLog accepts a format string. Quote literal percent signs and pass no C varargs.
    val trace = e.stackTraceToString().replace("%", "%%")
    NSLog("Featured: Provider error — $trace")
}
