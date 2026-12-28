# Featured

Featured gives Android, Kotlin Multiplatform and JVM apps type-safe feature flags that work offline. Start with a local default, then roll out a feature remotely without changing the Kotlin code that reads it.

[Documentation](https://github.com/androidbroadcast/Featured/wiki/V2) · [Sample app](sample/README.md) · [JVM setup](https://github.com/androidbroadcast/Featured/wiki/V2-Setup#kotlinjvm)

**[2.0.0-alpha02 on Maven Central](https://repo.maven.apache.org/maven2/dev/androidbroadcast/featured/featured-core/2.0.0-alpha02/)** · [Android integration guide (RU)](docs/specs/2.0-alpha02/integration.md) · [Migrating from alpha01](docs/specs/2.0-alpha02/integration.md#миграция-с-alpha01)

Use the same version for both Gradle plugins and all Featured dependencies. When upgrading,
regenerate declarations and rebuild every producer and consumer. Boolean decisions now use
generated getters on live values and snapshots. [Application profiles](docs/specs/2.0/dsl.md)
let each app fix or dynamically resolve flags in shared libraries.

## 1. Add Featured

In [`settings.gradle.kts`](https://github.com/androidbroadcast/Featured/wiki/V2-Setup#repositories), include `mavenCentral()` in both `pluginManagement.repositories` and `dependencyResolutionManagement.repositories`. Merge **one** snippet into your module’s `build.gradle.kts`.

**Android app** · minSdk 23+ · compileSdk 36+

```kotlin
plugins {
    id("dev.androidbroadcast.featured.application") version "2.0.0-alpha02"
}

dependencies {
    implementation("dev.androidbroadcast.featured:featured-core:2.0.0-alpha02")
}
```

**Kotlin Multiplatform library**

```kotlin
plugins {
    id("dev.androidbroadcast.featured") version "2.0.0-alpha02"
}

dependencies {
    commonMainImplementation("dev.androidbroadcast.featured:featured-core:2.0.0-alpha02")
}
```

## 2. Declare a flag

In the same `build.gradle.kts`, keep the classic checkout by default.

```kotlin
featured {
    packageName = "example.checkout"
    flags("CheckoutFlags") {
        "newCheckout"(key = "checkout.enabled", default = false) {
            remoteKey("checkout_enabled")
        }
    }
}
```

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

Call `tryCheckout()` from a coroutine. Change `default` to `true` and rebuild to see `checkout/v2`. In an app, open one session per user and close it on sign-out.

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
With profiles, select `inspector()` and `overrides()` in the QA profile instead.

## Configure the rollout

Only an explicit force can make a flag constant. For branch removal, keep the generated
getter directly in the condition and optimize the final application. See the
[platform requirements](docs/specs/2.0/removal.md).

For an uncategorized flag, add a snippet after `remoteKey(...)` inside `"newCheckout"`. Use your [Android variant](https://github.com/androidbroadcast/Featured/wiki/V2-Builds) or [Kotlin Multiplatform target](https://github.com/androidbroadcast/Featured/wiki/V2-Multiplatform) names.

```kotlin
// Android
defaultFor("debug", true)  // The server can still turn it off.
forceFor("release", false) // Always show the classic screen.
```

```kotlin
// Kotlin Multiplatform
defaultFor(target("jvm"), true) // Enable by default on JVM only.
```

For a [server-controlled rollout](https://github.com/androidbroadcast/Featured/wiki/V2-Resolution#choose-a-resolver), import `dev.androidbroadcast.featured.gradle.Resolver` in `build.gradle.kts`.

```kotlin
resolver(Resolver.RemoteRequired) // Off until the server returns true.
```

## How it works

- **Typed values.** Use a [default value](https://github.com/androidbroadcast/Featured/wiki/V2-Flags#add-more-types) of type `Boolean`, `Int`, `Long`, `Double` or `String`. Android and JVM app builds also catch [duplicate keys across modules](https://github.com/androidbroadcast/Featured/wiki/V2-Modules).
- **Reads stay in memory.** You decide when to [fetch and activate changes](https://github.com/androidbroadcast/Featured/wiki/V2-Updates) from [Firebase](https://github.com/androidbroadcast/Featured/wiki/V2-Firebase) or [your own provider](https://github.com/androidbroadcast/Featured/wiki/V2-Providers).
- **Snapshots.** [Take a snapshot](https://github.com/androidbroadcast/Featured/wiki/V2-Sessions#take-one-snapshot-per-order) to keep the same screen and cart limit for an entire order.
- **Test both paths.** [Set a flag in a test](https://github.com/androidbroadcast/Featured/wiki/V2-Testing) or [enable overrides in a QA build](https://github.com/androidbroadcast/Featured/wiki/V2-Overrides).
- **Inspect flags in a debug build.** [Featured Inspector](featured-inspector/README.md) groups flags by feature on Android, iOS and Desktop. Search by key or Kotlin name, open a flag to see how its value was resolved and test a local override.

[Contributing](CONTRIBUTING.md) · [Security](SECURITY.md) · [MIT license](LICENSE)
