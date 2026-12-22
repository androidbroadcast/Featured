package dev.androidbroadcast.featured.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import dev.androidbroadcast.featured.ConfigGroup
import dev.androidbroadcast.featured.ConfigParam
import dev.androidbroadcast.featured.ConfigValues

public val LocalConfigValues: ProvidableCompositionLocal<ConfigValues> =
    staticCompositionLocalOf {
        error("Provide LocalConfigValues at the application root")
    }

/** Recreate the state holder itself on an account or parameter switch. */
@Composable
public fun <T : Any> ConfigValues.collectAsState(param: ConfigParam<T>): State<T> =
    key(this, param) {
        remember { observe(param) }.collectAsState(initial = remember { this[param] })
    }

@Composable
public fun <S : Any> ConfigValues.collectAsState(group: ConfigGroup<S>): State<S?> =
    key(this, group) {
        remember { snapshots(group) }.collectAsState(initial = null)
    }

@Composable
public fun <S : Any> ConfigValues.collectAsState(
    group: ConfigGroup<S>,
    initial: S,
): State<S> =
    key(this, group) {
        remember { snapshots(group) }.collectAsState(initial = initial)
    }
