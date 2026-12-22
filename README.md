# Featured

Featured gives Android, Kotlin Multiplatform and JVM apps type-safe feature flags that work offline. Start with a local default, then roll out a feature remotely without changing the Kotlin code that reads it.

[Documentation](https://github.com/androidbroadcast/Featured/wiki/V2) · [Sample app](sample/README.md) · [JVM setup](https://github.com/androidbroadcast/Featured/wiki/V2-Setup#kotlinjvm)

## 1. Add Featured

Add `mavenCentral()` to both repository blocks in [`settings.gradle.kts`](https://github.com/androidbroadcast/Featured/wiki/V2-Setup#repositories). Merge **one** snippet into your module’s `build.gradle.kts`.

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

In the same `build.gradle.kts`, give the new checkout a safe default and a remote key.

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

Build the module once to generate the Kotlin API. Put this in `src/main/kotlin` on Android or `src/commonMain/kotlin` in a shared module.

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

Call `tryCheckout()` from a coroutine. Change `default` to `true` and rebuild to see `checkout/v2`. In an app, keep the session open until sign-out.

## How it works

- **Typed values.** Use `Boolean`, `Int`, `Long`, `Double` or `String`. The compiler checks each use.
- **Reads stay in memory.** You decide when to [fetch and activate changes](https://github.com/androidbroadcast/Featured/wiki/V2-Updates) from [Firebase](https://github.com/androidbroadcast/Featured/wiki/V2-Firebase) or [your own provider](https://github.com/androidbroadcast/Featured/wiki/V2-Providers).
- **Live or frozen.** [Observe changes in Compose](https://github.com/androidbroadcast/Featured/wiki/V2-Compose) or [take a snapshot](https://github.com/androidbroadcast/Featured/wiki/V2-Sessions) to keep one checkout consistent.
- **Test both paths.** [Set a flag in a test](https://github.com/androidbroadcast/Featured/wiki/V2-Testing) or [enable overrides in a QA build](https://github.com/androidbroadcast/Featured/wiki/V2-Overrides).

[Contributing](CONTRIBUTING.md) · [Security](SECURITY.md) · [MIT license](LICENSE)
