## Featured 2.0.0-rc01

This is a release candidate. Keep your production pin until you have tested your
configuration. The 2.0 API uses typed declarations, application profiles and generated
getters for Android, iOS and JVM/Desktop. Android has a compatibility gate.
iOS and JVM/Desktop are preview targets.

### Try it

[Run the quick start](https://github.com/androidbroadcast/Featured/blob/develop/docs/getting-started.md)
or check the [published Android, JVM and iOS results](https://github.com/androidbroadcast/Featured/blob/develop/docs/releases/2.0.0-rc01/consumers.md).

1. Add `mavenCentral()` to both plugin and dependency repositories. Use
   `dev.androidbroadcast.featured` for producers and
   `dev.androidbroadcast.featured.application` for final outputs. Set both to
   **2.0.0-rc01**. Import the [BOM](https://repo.maven.apache.org/maven2/dev/androidbroadcast/featured/featured-bom/2.0.0-rc01/featured-bom-2.0.0-rc01.pom)
   at the same version. Both plugin markers are available from Maven Central.
   Keep Central in `pluginManagement.repositories` even if you use the Gradle Plugin Portal.
2. Follow the [Android example](https://github.com/androidbroadcast/Featured/tree/v2.0.0-rc01/integration/version-catalog)
   or the [multiplatform sample](https://github.com/androidbroadcast/Featured/tree/v2.0.0-rc01/sample).
   Rebuild every producer and consumer when upgrading. Keep 1.x artifacts out of this graph.
3. Check [tested toolchains](https://github.com/androidbroadcast/Featured/blob/v2.0.0-rc01/docs/toolchains.md)
   and the [public API](https://github.com/androidbroadcast/Featured/blob/v2.0.0-rc01/docs/specs/2.0/public-api.md).
   Optional IR uses Kotlin 2.4.21. Inspector requires compileSdk 37.
   For SwiftPM use the exact version `2.0.0-rc01` and import `FeaturedCore`.

### Changes since alpha04

- Pending-update observers now receive provider cancellation. Closing a session
  still terminates observation normally.
- The [recipes](https://github.com/androidbroadcast/Featured/tree/v2.0.0-rc01/docs/cookbook)
  show offline startup, account isolation, exporting a single decision and
  requiring explicit server confirmation.
- The build checks the published API, toolchain matrix and all 32 supported
  coordinates. See the [changelog](https://github.com/androidbroadcast/Featured/blob/v2.0.0-rc01/CHANGELOG.md)
  for details.

### Before adopting the candidate

Measure build cost on your own graph. The [50-module experiment](https://github.com/androidbroadcast/Featured/blob/v2.0.0-rc01/benchmarks/results/2026-12-30/rc01.md)
met 12 of 14 time targets in each of two runs. Different cases exceeded the
limits in each run. Both runs passed the cache restoration and invalidation
checks. Renaming a key in the Gradle DSL required fresh configuration.

Check your production classpath for QA dependencies. Inspect the final DEX of a
minified build with a paired [fixed-on control](https://github.com/androidbroadcast/Featured/blob/v2.0.0-rc01/docs/specs/2.0/removal.md).
Compare the [DEX instructions and controls for this build](https://github.com/androidbroadcast/Featured/blob/develop/docs/releases/2.0.0-rc01/r8.md).
The [release record](https://github.com/androidbroadcast/Featured/wiki/V2-RC01-Release) lists the
publication checks, archive checksum and Plugin Portal status.
The [physical-device benchmark](https://github.com/androidbroadcast/Featured/issues/377)
is tracked separately.
