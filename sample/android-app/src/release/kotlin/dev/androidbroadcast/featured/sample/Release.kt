package dev.androidbroadcast.featured.sample

import androidx.activity.compose.setContent
import dev.androidbroadcast.featured.SampleApp

internal fun MainActivity.renderSample() {
    setContent { SampleApp() }
}
