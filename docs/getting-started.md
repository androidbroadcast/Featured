# Read your first Featured flag

Use **2.0.0-rc01** for both Gradle plugins, the BOM and the libraries. This
release candidate supports Android and includes preview support for iOS and
JVM/Desktop. See the [toolchain matrix](toolchains.md) and [API reference](specs/2.0/public-api.md).

Build a small Android project with one decision, `isNewCheckoutEnabled()`.
Choose the behavior at build time. The Kotlin function stays the same.

| Android variant | Profile | Missing remote key | Remote true | Remote false |
|---|---|---|---|---|
| `debug` | `localDemo` | New | New | New |
| `staging` | `pilot` | Classic | New | Classic |
| `release` | `production` | Classic | Classic | Classic |

The example runs as local unit tests. You need JDK 17, Android SDK 37 and the
Gradle 9.4.1 wrapper. Start in an empty directory outside this repository.
Copy `gradlew`, `gradlew.bat` and `gradle/wrapper/` from the release checkout.
There is no backend, Android device or Firebase configuration to set up.

## 1. Configure the plugin and the BOM

Create `settings.gradle.kts`. Both repository lists include Maven Central because
Gradle resolves plugin markers before it builds your dependency graph.
The two marker POMs are on Maven Central. A missing Plugin Portal listing
does not prevent installation with these settings.

```kotlin
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "Checkout"
```

Create `build.gradle.kts`. AGP supplies built-in Kotlin. The versioned Kotlin
plugin on the classpath selects the tested compiler. The BOM aligns
`featured-core` and the test library.

```kotlin
import dev.androidbroadcast.featured.gradle.Resolver

plugins {
    id("com.android.application") version "9.2.1"
    id("org.jetbrains.kotlin.android") version "2.4.21" apply false
    id("dev.androidbroadcast.featured.application") version "2.0.0-rc01"
}

android {
    namespace = "example.checkout"
    compileSdk = 37
    defaultConfig { minSdk = 23 }
    buildFeatures { buildConfig = true }
    buildTypes {
        create("staging") { initWith(getByName("debug")) }
        getByName("release") {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
}

dependencies {
    implementation(platform("dev.androidbroadcast.featured:featured-bom:2.0.0-rc01"))
    implementation("dev.androidbroadcast.featured:featured-core")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    testImplementation("dev.androidbroadcast.featured:featured-testing")
    testImplementation("junit:junit:4.13.2")
}

featured {
    packageName = "example.checkout"
    flags("CheckoutFlags") {
        "newCheckout"(key = "checkout.enabled", default = true) { requireConfig() }
    }
    config {
        "checkout.enabled" {
            local()
            profile("pilot") { remote("checkout_enabled", Resolver.RemoteRequired) }
            profile("production") { force(false) }
        }
    }
    profiles {
        android("debug", "localDemo")
        android("staging", "pilot")
        android("release", "production")
    }
}
```

Create `gradle.properties`.

```properties
android.useAndroidX=true
android.onlyEnableUnitTestForTheTestedBuildType=false
org.gradle.jvmargs=-Xmx2g
```

Create `src/main/AndroidManifest.xml`. There is no launcher activity in this test project.

```xml
<manifest xmlns:android="http://schemas.android.com/apk/res/android"><application /></manifest>
```

## 2. Call the generated getter

Put the following in `src/main/kotlin/example/checkout/Checkout.kt`.

```kotlin
package example.checkout

import dev.androidbroadcast.featured.ConfigReader
import dev.androidbroadcast.featured.Featured

internal fun checkout(values: ConfigReader): String =
    if (values.isNewCheckoutEnabled()) "New" else "Classic"

internal suspend fun offlineCheckout(): String =
    Featured.create().use { session -> checkout(session.configValues) }
```

The build generates the getter in `example.checkout`. Import
`example.checkout.isNewCheckoutEnabled` when calling it from another package.
`Featured.create` suspends while preparing the session. A synchronous read
consults memory. Keep the session open for the account's lifetime in an app.
If an order must keep the same decisions, take one snapshot in a coroutine and
pass it to `checkout` throughout the order. The snapshot stays readable after
the session closes. A provider must publish immutable `StableValues` for this
operation. The `activeValues(map)` helper copies the map for you.

## 3. Exercise all three variants

Put the test in `src/test/kotlin/example/checkout/CheckoutTest.kt`.

```kotlin
package example.checkout

import dev.androidbroadcast.featured.Featured
import dev.androidbroadcast.featured.UpdateResult
import dev.androidbroadcast.featured.testing.TestRemoteConfig
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class CheckoutTest {
    @Test
    fun selectedProfile() = runBlocking {
        val expected = when (BuildConfig.BUILD_TYPE) {
            "debug" -> listOf("New", "New", "New")
            "staging" -> listOf("Classic", "New", "Classic")
            "release" -> listOf("Classic", "Classic", "Classic")
            else -> error(BuildConfig.BUILD_TYPE)
        }
        assertEquals(expected.first(), offlineCheckout())
        val remote = TestRemoteConfig()
        Featured.create { provider(remote) }.use { session ->
            val values = session.configValues
            assertEquals(expected[0], checkout(values))
            remote.respondWith(mapOf("checkout_enabled" to "true"))
            assertEquals(UpdateResult.Success, session.refresh())
            assertEquals(expected[1], checkout(values))
            val order = values.snapshot()
            remote.respondWith(mapOf("checkout_enabled" to "false"))
            assertEquals(UpdateResult.Success, session.refresh())
            assertEquals(expected[2], checkout(values))
            assertEquals(expected[1], checkout(order))
        }
    }
}
```

Run from the new project's root.

```sh
./gradlew testDebugUnitTest testStagingUnitTest testReleaseUnitTest assembleRelease
```

Check each test report under `build/reports/tests/`. The release policy in
`build/featured/release/policy.txt` must identify `checkout.enabled` as forced off.
The [verification script](../scripts/check-getting-started.py) runs these same files
from a clean directory and checks all three results.

## 4. Adapt the example

- **Keys and profiles.** `newCheckout` names the Kotlin declaration. The application
  key `checkout.enabled` has one owner across the dependency graph. Multiple flags
  may read the same provider key `checkout_enabled`. Each profile replaces the
  complete base mode. Here `localDemo` inherits `local()`. `RemoteRequired` requires
  a positive remote value even with a true declaration default. See the
  [DSL reference](specs/2.0/dsl.md) and [confirmed rollout](cookbook/confirmed-rollout.md).
- **Several modules.** Apply `dev.androidbroadcast.featured` in producers and
  libraries with isolated flag tests. Publish a group with `FeaturedVisibility.PUBLIC`
  and `api` on core, or [expose a single decision](cookbook/export-a-decision.md).
  The final app applies `dev.androidbroadcast.featured.application`. Bind every
  enabled variant, including flavors. See the [version catalog and build logic](../integration/version-catalog/README.md).
- **QA only.** Replace the debug binding with
  `android("debug", profile("localDemo") { overrideEditor() })` and attach
  [one coordinator per shared store](../featured-overrides/README.md).
  The [editor test](../integration/version-catalog/app/src/testDebug/kotlin/demo/app/EditorTest.kt)
  shows the installation. For a Compose screen see [Inspector](../featured-inspector/README.md).
  Keep editors, overrides and testing libraries off the production classpath.
  A forced decision always wins over a QA edit.
- **Providers.** Use a [Firebase adapter](../providers/firebase/README.md) or
  publish complete immutable versions from your own provider. The host chooses
  when to refresh, persist and expire data. A [cached confirmation](cookbook/offline.md)
  belongs to its original account. On [account change](cookbook/sessions.md), close
  the reader and invalidate outstanding work before accepting another response.

## Platforms and binary checks

| Target | Example | What to check |
|---|---|---|
| Android | [Plugin, BOM and convention plugin](https://github.com/androidbroadcast/Featured/tree/v2.0.0-rc01/integration/version-catalog) | Compare debug and release policy reports and production dependencies. |
| JVM/Desktop | [JVM entry point](../integration/policies/consumer/launcher/src/jvmMain/kotlin/Main.kt) and [Desktop sample](../sample/desktop) | Map `desktop("local", …)` and `desktop("distribution", …)` separately. |
| iOS | [Kotlin framework](../integration/policies/consumer/launcher/src/iosMain/kotlin/Host.kt) and [Swift caller](../integration/policies/Smoke.swift) | Bind `debugFramework` and `releaseFramework` separately for `iosArm64` and `iosSimulatorArm64`. |

See the shared [output mappings](../integration/policies/consumer/launcher/build.gradle.kts)
and [runs against the published candidate](releases/2.0.0-rc01/consumers.md).

A minified release can remove a branch guarded by a generated getter fixed to
`false`. Put a distinctive observable operation inside it. Inspect the instructions
in **every final DEX** and prove the operation remains in the same code built
with `force(true)`. A missing method name can also mean inlining. A dynamic
remote flag can change after startup, so both paths must stay reachable.
Compare the [paired RC binaries](releases/2.0.0-rc01/r8.md) from
[#408](https://github.com/androidbroadcast/Featured/issues/408) and follow the
[removal recipe](specs/2.0/removal.md) for your application.

## Troubleshooting

| Symptom | First check |
|---|---|
| Unresolved getter | Check the producer plugin, declaration spelling, `packageName`, generated import and group visibility. Compile the owning variant once. |
| Missing binding | Confirm the final-output plugin is applied. Use the exact enabled Android variant or KMP target and output. Check `requireConfig()` against the effective dependency graph. |
| Duplicate key | Find both owners in the build error. Keep one declaration and depend on that producer from both paths. Identical declarations in two artifacts still conflict. |
| Unexpected value | Inspect the policy report, QA override and active provider version. A fetched update needs activation. For a consistent group, take one snapshot. |
| Plugin resolution fails | Add `mavenCentral()` inside `pluginManagement.repositories`, including in convention builds. For group filters, allow `dev.androidbroadcast.featured` and `dev.androidbroadcast.featured.application`. Align both plugin versions, the BOM and the libraries. |
| IR disabled or Inspector rejected | Use the [tested combinations](toolchains.md). IR is optional and requires Kotlin 2.4.21. Inspector needs compileSdk 37. |
