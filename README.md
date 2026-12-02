# Featured

[![CI](https://github.com/AndroidBroadcast/Featured/actions/workflows/ci.yml/badge.svg)](https://github.com/AndroidBroadcast/Featured/actions/workflows/ci.yml)
[![Maven Central](https://img.shields.io/maven-central/v/dev.androidbroadcast.featured/featured-core.svg?label=Maven%20Central)](https://central.sonatype.com/search?q=dev.androidbroadcast.featured)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)

Featured is a type-safe, reactive feature-flag and configuration management library for Kotlin Multiplatform — Android, iOS (via SKIE), and JVM.

## Highlights

- **Type-safe flags** — declared in the Gradle DSL, accessed via generated typed extensions on `ConfigValues`. No string keys, no unchecked casts.
- **Dead-code elimination in release builds** — Android release R8 assumes a local flag's release effective default (the `defaultFor("release", ...)` override if one exists, otherwise the base `default`). A debug build-type default is not that constant. The Gradle plugin emits R8 `-assumevalues` rules from that release value, and an xcconfig with `DISABLE_<FLAG>` Swift compilation conditions from the base default, so the respective compilers strip disabled branches.
- **Reactive** — every value is observable via `Flow`; Compose adapters ship with the library. The [iOS sample](iosApp/iosApp/FeatureFlags.swift) defines the SwiftUI and Combine helpers, including `FeatureFlags.publisher(for:)`, against `FeaturedSampleApp`. SwiftPM ships the `FeaturedCore` framework with the Kotlin configuration APIs.
- **Multiple providers** — DataStore, SharedPreferences, NSUserDefaults, JavaPreferences, Firebase Remote Config, ConfigCat, or a custom one.
- **Debug UI** — a ready-made Compose screen for overriding flags at runtime.

## Platform stability

| Platform | Status |
|---|---|
| Android | **Stable** |
| iOS (SKIE / DCE) | **Preview** |
| JVM | **Preview** |

*Preview* means the platform is functional but its public API may change in minor releases without a major version bump. *Stable* platforms follow [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## Quick example

This standalone Kotlin/JVM example uses JDK 17 and the published **1.2.0** artifacts.

```kotlin
// settings.gradle.kts
pluginManagement { repositories { mavenCentral(); google(); gradlePluginPortal() } }
dependencyResolutionManagement { repositories { mavenCentral(); google() } }
rootProject.name = "checkout"
```

```kotlin
// build.gradle.kts
plugins {
    kotlin("jvm") version "2.3.21"
    id("dev.androidbroadcast.featured") version "1.2.0"
}

dependencies {
    implementation(platform("dev.androidbroadcast.featured:featured-bom:1.2.0"))
    implementation("dev.androidbroadcast.featured:featured-core")
    implementation("dev.androidbroadcast.featured:featured-javaprefs-provider")
}

featured { localFlags { boolean("new_checkout", default = false) } }

// 1.2.0 needs this explicit link from compilation to the generator.
kotlin.sourceSets.named("main") {
    kotlin.srcDir(tasks.named("generateConfigParam").map { it.outputs.files.singleFile })
}
```

```kotlin
// src/main/kotlin/Checkout.kt
import dev.androidbroadcast.featured.ConfigValues
import dev.androidbroadcast.featured.generated.GeneratedLocalFlagsRoot
import dev.androidbroadcast.featured.generated.isNewCheckoutEnabled
import dev.androidbroadcast.featured.javaprefs.JavaPreferencesConfigValueProvider

suspend fun checkoutEnabledAtStartup(): Boolean {
    val values = ConfigValues(localProvider = JavaPreferencesConfigValueProvider())
    values.initialize()
    values.warmUp(listOf(GeneratedLocalFlagsRoot.newCheckout))
    return values.isNewCheckoutEnabled()
}
```

Call the suspend startup function before displaying UI that depends on the synchronous getter.
A cold getter returns the declared default even when the previous session persisted an override.
The generated object suffix is `Root` in this single-project build and follows the module path
in a multi-project build.

The **2.0.0-SNAPSHOT development build** wires generated code into Kotlin/JVM, KMP and Android
compilations automatically. Omit the `kotlin.sourceSets.named("main")` block when using that
plugin. To resolve the development artifacts, use the [checkout-backed composite settings](verification/upgrade-from-1.2/current/settings.gradle.kts) and [consumer build](verification/upgrade-from-1.2/current/build.gradle.kts). The settings include this checkout's plugin build and substitute its runtime projects for Maven dependencies. Snapshot publication is disabled. Scoped storage changes how existing overrides resolve. See the [1.2.0 upgrade guide](docs/upgrade-from-1.2.md).

## Customizing generated code

By default the plugin generates `internal` objects named `GeneratedLocalFlags<ModuleSuffix>` /
`GeneratedRemoteFlags<ModuleSuffix>` in the `dev.androidbroadcast.featured.generated` package.
The `generation { }` block overrides the package, class names, and visibility — module-wide in
`featured { }` and per section inside `localFlags { }` / `remoteFlags { }` (section values win):

```kotlin
import dev.androidbroadcast.featured.gradle.FeaturedVisibility

featured {
    generation {                                  // module-wide defaults
        packageName = "com.example.checkout.flags"
        visibility = FeaturedVisibility.INTERNAL
    }
    localFlags {
        generation {                              // overrides for local flags only
            className = "CheckoutLocalFlags"      // exact name, no module suffix appended
            visibility = FeaturedVisibility.PUBLIC
        }
        boolean("new_checkout", default = false)
    }
}
```

The generated `.kt` file is named after the custom class name. With a custom name the
module-suffix-based JVM-name uniqueness no longer applies — make sure two modules don't
generate the same package + class name. ProGuard/R8 `-assumevalues` rules and the iOS
const-val files automatically follow the local section's effective package, so release-build
dead-code elimination keeps working with custom packages.

## Multi-module pattern

In a multi-module app, construct one `ConfigValues` per feature module plus one debug aggregator,
all sharing the same `LocalConfigValueProvider`:

```kotlin
// Construct one ConfigValues per feature module + one debug aggregator, all over a shared provider
val sharedLocal: LocalConfigValueProvider = defaultLocalProvider(applicationContext)

val checkoutConfig = ConfigValues(localProvider = sharedLocal)
val promotionsConfig = ConfigValues(localProvider = sharedLocal)
val uiConfig = ConfigValues(localProvider = sharedLocal)

// Debug-only aggregator that the FeatureFlagsDebugScreen drives
val debugConfig = ConfigValues(localProvider = sharedLocal)

FeatureFlagsDebugScreen(
    configValues = debugConfig,
    registry = GeneratedFeaturedRegistry.all,
)
```

Each feature module owns its own `ConfigValues` and observes only its own flags (via public
observe-bridge extensions). The generated `GeneratedLocalFlagsX` / `GeneratedRemoteFlagsX` objects
are `internal` to their module — cross-module flag listing flows exclusively through
`GeneratedFeaturedRegistry.all`, which is built from the per-module manifests by the aggregator
plugin. The single source of truth for stored overrides is the shared `LocalConfigValueProvider`,
so writes from any instance propagate to every other one through its reactive `observe` flow.

If features also share a remote provider, have the session owner call `checkoutConfig.fetch()`
once and then `refresh()` on each other container using that provider. Each refresh re-reads
its warmed flags and notifies its active observers using the already activated data. Register
each feature’s synchronous flags with `warmUp` at startup.

## Documentation

Full documentation lives in the [Wiki](https://github.com/AndroidBroadcast/Featured/wiki):

- [Getting Started](https://github.com/AndroidBroadcast/Featured/wiki/Getting-Started)
- [Installation](https://github.com/AndroidBroadcast/Featured/wiki/Installation)
- [Providers](https://github.com/AndroidBroadcast/Featured/wiki/Providers)
- [Remote provider values and defaults](docs/remote-provider-values.md)
- [Release Optimization (DCE)](https://github.com/AndroidBroadcast/Featured/wiki/Release-Optimization) — how flags get stripped from release binaries
- [Sample flag-stripping runbook](docs/flag-stripping-runbook.md) — commands that show a disabled local flag absent from the sample apps
- [iOS Usage](https://github.com/AndroidBroadcast/Featured/wiki/iOS-Usage)
- [Best Practices](https://github.com/AndroidBroadcast/Featured/wiki/Best-Practices)

## Contributing

See [CONTRIBUTING.md](CONTRIBUTING.md).

## Security

See [SECURITY.md](SECURITY.md).

## License

MIT — see [LICENSE](LICENSE).


### Swift package v1.2.0

The immutable v1.2.0 SwiftPM tag references the v1.1.1 binary. To use the v1.2.0 framework, download `FeaturedCore.xcframework.zip` from the [v1.2.0 release](https://github.com/AndroidBroadcast/Featured/releases/tag/v1.2.0), verify its SHA-256 is `a3a6237f766bc884bde21742429c60b9e6695a6af01c78b651be5a0802e826d2`, and add the extracted framework to your Xcode target in place of the package product. For subsequent releases, use an exact version whose tagged manifest references the matching asset.
