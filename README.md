# Featured

Featured gives Android, Kotlin Multiplatform and JVM apps type-safe feature flags that work offline. Start with a local default, then roll out a feature remotely without changing the Kotlin code that reads it.

**[Get started with Featured 2.0.0-rc01](docs/getting-started.md)** · [API](docs/specs/2.0/public-api.md) · [Tested toolchains](docs/toolchains.md) · [Wiki](https://github.com/androidbroadcast/Featured/wiki/V2) · [Release notes](docs/releases/2.0.0-rc01/notes.md)

The [quick start](docs/getting-started.md) tests one generated getter with a local default, a remote rollout and a fixed release decision. A feature owns the key. An application chooses the behavior for each output. The same compiled producer works in all three builds.

| Start from | Where to go |
|---|---|
| An existing Android project | [Plugin, BOM, build logic and a debug-only editor](https://github.com/androidbroadcast/Featured/tree/v2.0.0-rc01/integration/version-catalog) |
| Android, iOS or Desktop | [Checkout lab](sample/README.md) · [Published consumer results](docs/releases/2.0.0-rc01/consumers.md) |
| A rollout | [Offline startup](docs/cookbook/offline.md) · [Account changes](docs/cookbook/sessions.md) · [Explicit confirmation](docs/cookbook/confirmed-rollout.md) |
| A shared feature | [Expose one decision](docs/cookbook/export-a-decision.md) · [Profile bindings](docs/specs/2.0/dsl.md) |
| A production build | [R8 evidence with IR on and off](docs/releases/2.0.0-rc01/r8.md) · [Troubleshooting](docs/getting-started.md#troubleshooting) |

This is a release candidate. Keep both plugins, the BOM and all libraries at `2.0.0-rc01`. Rebuild every producer and consumer when upgrading. The [alpha04 guide](docs/specs/2.0-alpha04/README.md) documents the previous release.

## 1. Add Featured

For a new project, follow the [runnable three-profile guide](docs/getting-started.md).
The snippets below adapt an existing app with two variants. Its debug build uses a
remote decision and its release build always shows classic checkout.

In [`settings.gradle.kts`](https://github.com/androidbroadcast/Featured/wiki/V2-Setup#repositories), include `mavenCentral()` in both `pluginManagement.repositories` and `dependencyResolutionManagement.repositories`. Merge **one** snippet into your module’s `build.gradle.kts`.

**Android app** · minSdk 23+ · compileSdk 36+

```kotlin
plugins {
    id("dev.androidbroadcast.featured.application") version "2.0.0-rc01"
}

dependencies {
    implementation(platform("dev.androidbroadcast.featured:featured-bom:2.0.0-rc01"))
    implementation("dev.androidbroadcast.featured:featured-core")
}
```

**Kotlin Multiplatform library**

```kotlin
plugins {
    id("dev.androidbroadcast.featured") version "2.0.0-rc01"
}

dependencies {
    commonMainImplementation(platform("dev.androidbroadcast.featured:featured-bom:2.0.0-rc01"))
    commonMainImplementation("dev.androidbroadcast.featured:featured-core")
}
```

Apply `dev.androidbroadcast.featured` to a library whose JVM tests read flags from dependencies, even if it declares no flags. Each standalone sample app needs `dev.androidbroadcast.featured.application`. See [module roles](docs/getting-started.md#4-adapt-the-example) and [isolated tests](featured-testing/README.md).

## 2. Declare a flag

In the same `build.gradle.kts`, keep the classic checkout by default. Also add the [output bindings](#configure-the-rollout) to the application before the first build.

```kotlin
featured {
    packageName = "example.checkout"
    flags("CheckoutFlags") {
        "newCheckout"(key = "checkout.enabled", default = false) {
            description("New checkout flow")
            requireConfig()
        }
    }
    config {
        "checkout.enabled" {
            force(false)
            profile("development") { remote("checkout_enabled") }
        }
    }
}
```

The base mode fixes the flag to `false`. Only the development profile enables remote control.

For a local-only first run, omit both `requireConfig()` and the entire `config` block. The flag then uses its declared default and accepts QA overrides. For a shared catalog, move the entire `config` block to one library that the app depends on. Keep the declaration in the feature. [Module ownership and KMP](docs/specs/2.0/dsl.md)

## 3. Read it in Kotlin

Build once to generate the Kotlin API. Use `src/main/kotlin` on Android or `src/commonMain/kotlin` in a shared module.

```kotlin
import dev.androidbroadcast.featured.ConfigReader
import dev.androidbroadcast.featured.Featured
import example.checkout.isNewCheckoutEnabled

internal fun checkoutRoute(flags: ConfigReader): String =
    if (flags.isNewCheckoutEnabled()) "checkout/v2" else "checkout"

suspend fun tryCheckout() {
    Featured.create().use { session ->
        println(checkoutRoute(session.configValues)) // checkout
    }
}
```

Call `tryCheckout()` from a coroutine. With no provider in debug, change the declaration default to `true` and rebuild to see `checkout/v2`. Release stays fixed at `false`. In an app, open one session per user and close it on sign-out.

## Switch screens in Compose

With the current generator and the matching `featured-compose` module, subscribe to the group.
Read its flags through the same generated getter as in plain Kotlin. The live reader supplies
the first frame until the first group snapshot arrives. This requires an immutable provider
version. See the [sample](sample/shared/src/commonMain/kotlin/dev/androidbroadcast/featured/SampleApp.kt)
and the [Compose guide](https://github.com/androidbroadcast/Featured/wiki/V2-Compose#switch-checkout-screens).

```kotlin
val reader: ConfigReader = values.collectAsState(CheckoutFlags).value ?: values
if (reader.isNewCheckoutEnabled()) NewCheckoutScreen() else ClassicCheckoutScreen()
```

## Debug multiple modules

In a Compose Android application without profiles, add `inspector { enableFor("debug") }`
inside `featured`. Use the full variant name for flavors. Open `FeatureFlagsDebugScreen(session.configValues)`
from a debug-only route. Attach a [shared override store](featured-overrides/README.md) to enable edits.
The [Inspector](featured-inspector/README.md) requires compileSdk 37+ and AGP 9.1+.
For the profiled example below, replace the debug binding with these lines inside `profiles` and install the [override store](featured-overrides/README.md) on the debug session.

```kotlin
val development = profile("development") {
    inspector()
    overrides()
}
android("debug", development)
```

For a custom debug menu, use [`overrideEditor()`](featured-overrides/README.md#build-your-own-override-ui)
in the development profile. It supplies the selected groups, live rows, previews and undo
without requiring Compose. The [standalone Android example](integration/version-catalog/README.md)
also shows how to share one version between the application and its convention plugins.

## Configure the rollout

Only an explicit force can make a flag constant. For branch removal, keep the generated
getter directly in the condition and optimize the final application. See the
[platform requirements](docs/specs/2.0/removal.md).

In the final Android app, select one profile per enabled variant. Include the flavor in each name when applicable.

```kotlin
featured {
    profiles {
        android("debug", "development")
        android("release", "production")
    }
}
```

Debug uses the development profile and reads `checkout_enabled`. Release uses the base `force(false)`. A profile replaces the complete mode, including any remote key and resolver. See [catalog resolution and iOS/Desktop bindings](docs/specs/2.0/dsl.md). The build report at `app/build/featured/release/policy.txt` identifies the selected source for each flag.

Use [`requireConfigByDefault()` and `allowModes`](docs/specs/2.0-alpha04/README.md#проверка-каталога-и-профиля)
to catch missing entries and disallowed release decisions before packaging. The
[`compareFeaturedPolicies` task](docs/specs/2.0-alpha04/README.md#сравнение-двух-выходов)
compares two previously built outputs by application key.

## How it works

- **Typed values.** Use a [default value](https://github.com/androidbroadcast/Featured/wiki/V2-Flags#add-more-types) of type `Boolean`, `Int`, `Long`, `Double` or `String`. Catalog modes apply to Booleans. Configure other types inside their declarations. App builds catch [duplicate keys across modules](https://github.com/androidbroadcast/Featured/wiki/V2-Modules).
- **Reads stay in memory.** You decide when to [fetch and activate changes](https://github.com/androidbroadcast/Featured/wiki/V2-Updates) from [Firebase](https://github.com/androidbroadcast/Featured/wiki/V2-Firebase) or [your own provider](https://github.com/androidbroadcast/Featured/wiki/V2-Providers).
- **Snapshots.** [Take a snapshot](https://github.com/androidbroadcast/Featured/wiki/V2-Sessions#take-one-snapshot-per-order) to keep the same screen and cart limit for an entire order.
- **Test both paths.** [Set a flag in a test](https://github.com/androidbroadcast/Featured/wiki/V2-Testing) or [enable overrides in a QA build](https://github.com/androidbroadcast/Featured/wiki/V2-Overrides).
- **Inspect flags in a debug build.** [Featured Inspector](featured-inspector/README.md) groups flags by feature on Android, iOS and Desktop. Search by key or Kotlin name, open a flag to see how its value was resolved and test a local override.

[Contributing](CONTRIBUTING.md) · [Security](SECURITY.md) · [MIT license](LICENSE)
