# Featured · 2.0.0-alpha01

[![CI](https://github.com/AndroidBroadcast/Featured/actions/workflows/ci.yml/badge.svg)](https://github.com/AndroidBroadcast/Featured/actions/workflows/ci.yml)
[![License MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)

Featured provides typed feature flags and configuration values for Android, iOS and JVM. Declare a group in Gradle, open a user session and read values from memory. Each session can have its own remote provider. A test installation can share persistent overrides across accounts.

**2.0.0-alpha01 is available from Maven Central.** [Core](https://repo.maven.apache.org/maven2/dev/androidbroadcast/featured/featured-core/2.0.0-alpha01/featured-core-2.0.0-alpha01.pom) · [BOM](https://repo.maven.apache.org/maven2/dev/androidbroadcast/featured/featured-bom/2.0.0-alpha01/featured-bom-2.0.0-alpha01.pom). Start with the [integration guide in Russian](docs/specs/2.0-alpha01/07-integration.md), [API reference](docs/specs/2.0-alpha01/08-api.md) and [acceptance report](docs/specs/2.0-alpha01/09-acceptance.md). The [1.x documentation](https://github.com/AndroidBroadcast/Featured/wiki) describes an earlier contract.

## Android quick start

Add `mavenCentral()` to both `pluginManagement.repositories` and `dependencyResolutionManagement.repositories`. When copying the [local example](integration/android-quick-start/settings.gradle.kts), remove both `mavenLocal { ... }` lines to use the published build. In the application module apply `dev.androidbroadcast.featured.application` version `2.0.0-alpha01` alongside the Android plugin. Use `dev.androidbroadcast.featured` in libraries. The [complete build script](integration/android-quick-start/build.gradle.kts) pins the tested Kotlin plugin.

```kotlin
dependencies {
    implementation("dev.androidbroadcast.featured:featured-core:2.0.0-alpha01")
}

featured {
    packageName = "example.checkout"
    flags("CheckoutFlags") {
        "maxItems"(key = "checkout.limit", default = 20) {
            remoteKey("size")
            defaultFor("debug", 40)
        }
    }
}
```

A plain Android rule selects an exact variant of the declaring module. Use `qaDebug` for a flavored app. A KMP rule selects a Kotlin target, for example `defaultFor(target("jvm"), 40)`. Export shared groups with `visibility = FeaturedVisibility.PUBLIC`.

```kotlin
import dev.androidbroadcast.featured.Featured
import example.checkout.CheckoutFlags
import example.checkout.getMaxItems

suspend fun checkoutLimit(): Int = Featured.create().use { session ->
    val values = session.configValues
    check(values[CheckoutFlags.maxItems] == values.getMaxItems())
    values.getMaxItems()
}
```

For a screen, keep the session for its owner's lifetime. Pass `session.configValues` to the screen and close the session on sign-out. Only explicit commands fetch or activate updates. `values.snapshot()` retains the active configuration and origins. `forceFor` alone allows compile-time substitution of generated readers. A default is still dynamic.

## Build and test a local copy

Use JDK 17 and the repository wrapper. Full publication including Apple targets needs macOS with Xcode. The two commands publish only to the local Maven repository. The second explicitly selects the included plugin build.

```sh
./gradlew publishToMavenLocal --max-workers=4
./gradlew :featured-gradle-plugin:publishToMavenLocal
python3 scripts/check-publications.py
python3 scripts/check-consumer.py --compatibility
```

The Python script creates standalone projects under the system temporary directory and prints their location. It installs a small test AAR locally, runs the apps' unit tests, checks negative builds and inspects bytecode and APK contents. Add `--offline` once Gradle distributions, SDKs and dependencies are cached. The [integration guide](docs/specs/2.0-alpha01/07-integration.md) shows how to verify a local build in an isolated Maven repository.

## Examples

| Goal | Start here |
|---|---|
| Run an app with two accounts, staged updates and snapshots | [Checkout lab](sample/README.md) |
| Use an applied Kotlin script, an AAR, a KMP library and a BOM | [Standalone consumer](integration/maven-local) |
| Observe flags in Compose | [featured-compose](featured-compose/README.md) |
| Load Remote Config on Android | [Firebase adapter](providers/firebase/README.md) |
| Enable persistent values in QA | [featured-overrides](featured-overrides/README.md) |
| Test a branch or install a JUnit 4 session before Activity launch | [featured-testing](featured-testing/README.md) |
| Validate declarations or inspect compiler output | [Gradle plugin](featured-gradle-plugin/README.md) |

Use the alpha BOM for the libraries in the guide. Older providers, the inspector and platform factories still build against `legacy-core`. They share package names with the new runtime and must stay out of an alpha application.

## Project

[Contributing](CONTRIBUTING.md) · [Security](SECURITY.md) · [MIT license](LICENSE) · [Changelog](CHANGELOG.md)

## Historical releases

### Swift package v1.2.0

The immutable v1.2.0 SwiftPM tag references the v1.1.1 binary. To use the v1.2.0 framework, download `FeaturedCore.xcframework.zip` from the [v1.2.0 release](https://github.com/AndroidBroadcast/Featured/releases/tag/v1.2.0), verify its SHA-256 is `a3a6237f766bc884bde21742429c60b9e6695a6af01c78b651be5a0802e826d2`, and add the extracted framework to your Xcode target in place of the package product. For subsequent releases, use an exact version whose tagged manifest references the matching asset.
