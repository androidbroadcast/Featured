# Featured Gradle plugin · 2.0.0-alpha01

Apply `dev.androidbroadcast.featured` to each Kotlin library that owns declarations and `dev.androidbroadcast.featured.application` to the Android application. Use version `2.0.0-alpha01` for both. The application marker applies the same generator and enables application wiring even when the app has zero groups. Add `dev.androidbroadcast.featured:featured-core:2.0.0-alpha01` to the module. Use `api` for a library exposing parameters.

```kotlin
import dev.androidbroadcast.featured.gradle.FeaturedVisibility
import dev.androidbroadcast.featured.gradle.Resolver

featured {
    packageName = "example.checkout"
    flags("CheckoutFlags") {
        visibility = FeaturedVisibility.PUBLIC
        "entry"(key = "checkout.entry", default = false) {
            remoteKey("checkout_enabled")
            resolver(Resolver.RemoteRequired)
            forceFor("release", false)
        }
        "limit"(key = "checkout.limit", default = 20) {
            defaultFor("debug", 40)
            getter = "readLimit"
        }
    }
}
```

Here `debug` and `release` are complete variant names of an unflavored Android module. Use the actual variant names in a flavored module. KMP selects `target("jvm")` or another declared Kotlin target. Plain Kotlin/JVM uses base values. Build once to populate `build/generated/featured`. Import generated extensions alongside the group.

Android applications validate the active runtime graph via `verifyFeaturedKeys<Variant>` before packaging. JVM applications use `verifyFeaturedKeysJvm`. A second declaration of any key fails, including identical declarations. A shared producer reached by two dependency paths counts once. Different keys can read the same remote value.

Use `overrides { enableFor("qaDebug") }` only inside an Android application's `featured` block. Use `compilerPlugin { enabled = false }` to disable IR. Only Kotlin 2.4.21 loads the IR artifact. Only generated extension calls with an active `forceFor` can be folded.

- [Small Android example](../integration/android-quick-start)
- [Applied script and buildSrc classpath](../integration/maven-local/library/featured.gradle.kts)
- [KMP target rules](../integration/maven-local/shared/build.gradle.kts)
- [Integration and publication steps](../docs/specs/2.0-alpha01/07-integration.md)
- [Verification script](../scripts/check-consumer.py)
