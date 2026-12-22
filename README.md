# Featured

Featured gives Android, Kotlin Multiplatform and JVM apps type-safe feature flags that work offline. Start with a local default, then roll out a feature remotely without changing the Kotlin code that reads it.

[Documentation](https://github.com/androidbroadcast/Featured/wiki/V2) · [Sample app](sample/README.md) · [JVM setup](https://github.com/androidbroadcast/Featured/wiki/V2-Setup#kotlinjvm)

## 1. Add Featured

In [`settings.gradle.kts`](https://github.com/androidbroadcast/Featured/wiki/V2-Setup#repositories), include `mavenCentral()` in both `pluginManagement.repositories` and `dependencyResolutionManagement.repositories`. Merge **one** snippet into your module’s `build.gradle.kts`.

**Android app** · minSdk 23+ · compileSdk 36+

```kotlin
plugins {
    id("dev.androidbroadcast.featured.application") version "2.0.0-alpha01"
}

dependencies {
    implementation("dev.androidbroadcast.featured:featured-core:2.0.0-alpha01")
}
```

**Kotlin Multiplatform library**

```kotlin
plugins {
    id("dev.androidbroadcast.featured") version "2.0.0-alpha01"
}

dependencies {
    commonMainImplementation("dev.androidbroadcast.featured:featured-core:2.0.0-alpha01")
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

Add `implementation("dev.androidbroadcast.featured:featured-compose:2.0.0-alpha01")` to your Compose module. Pass `session.configValues` as `values` to your composable. [Full example with imports](https://github.com/androidbroadcast/Featured/wiki/V2-Compose#switch-checkout-screens)

```kotlin
val useNewCheckout by values.collectAsState(CheckoutFlags.newCheckout)
if (useNewCheckout) NewCheckoutScreen() else ClassicCheckoutScreen()
```

## Configure the rollout

Add a rule next to `remoteKey(...)` in the `"newCheckout"` block. Match your exact Android variant or Kotlin target name.

| Goal | Gradle Kotlin DSL |
| --- | --- |
| Default to the new screen in [Android debug builds](https://github.com/androidbroadcast/Featured/wiki/V2-Builds) | `defaultFor("debug", true)` |
| Always show the classic screen in Android release builds | `forceFor("release", false)` |
| Default to the new screen on the [KMP JVM target](https://github.com/androidbroadcast/Featured/wiki/V2-Multiplatform) | `defaultFor(target("jvm"), true)` |
| [Require server opt-in](https://github.com/androidbroadcast/Featured/wiki/V2-Resolution#choose-a-resolver) even with `default = true` | `resolver(Resolver.RemoteRequired)` |

For the last example, import `dev.androidbroadcast.featured.gradle.Resolver` in `build.gradle.kts`.

## How it works

- **Typed values.** Use a [default value](https://github.com/androidbroadcast/Featured/wiki/V2-Flags#add-more-types) of type `Boolean`, `Int`, `Long`, `Double` or `String`. Android and JVM app builds also catch [duplicate keys across modules](https://github.com/androidbroadcast/Featured/wiki/V2-Modules).
- **Reads stay in memory.** You decide when to [fetch and activate changes](https://github.com/androidbroadcast/Featured/wiki/V2-Updates) from [Firebase](https://github.com/androidbroadcast/Featured/wiki/V2-Firebase) or [your own provider](https://github.com/androidbroadcast/Featured/wiki/V2-Providers).
- **Snapshots.** [Take a snapshot](https://github.com/androidbroadcast/Featured/wiki/V2-Sessions#take-one-snapshot-per-order) to keep the same screen and cart limit for an entire order.
- **Test both paths.** [Set a flag in a test](https://github.com/androidbroadcast/Featured/wiki/V2-Testing) or [enable overrides in a QA build](https://github.com/androidbroadcast/Featured/wiki/V2-Overrides).

[Contributing](CONTRIBUTING.md) · [Security](SECURITY.md) · [MIT license](LICENSE)
