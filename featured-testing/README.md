# Featured tests

For Maven Central alpha03, use `dev.androidbroadcast.featured:featured-testing:2.0.0-alpha03` in `commonTest` or the relevant test configuration and `dev.androidbroadcast.featured:featured-testing-junit4:2.0.0-alpha03` for JUnit 4 on Android or JVM. Neither belongs on a production runtime classpath.

## One decision

```kotlin
import dev.androidbroadcast.featured.testing.testConfigValues
import example.checkout.CheckoutFlags
import example.checkout.isNewCheckoutEnabled

val values = testConfigValues { set(CheckoutFlags.newCheckout, true) }
check(values.isNewCheckoutEnabled())
```

This synchronous helper creates isolated in-memory final values. An unset parameter follows its ordinary rules without a remote candidate. A forced parameter rejects any assignment, including an equal value.

In alpha03, `CheckoutFlags.newCheckout` is an opaque `FeatureFlag`.
The example above works unchanged. If you implement `TestValuesBuilder` yourself,
provide `set(flag: FeatureFlag, value: Boolean)` alongside the generic parameter overload.
To exercise both branches, run the test in a build where the flag is dynamic.

Apply `dev.androidbroadcast.featured` to a library running isolated tests, even when it only reads
another library's flags. Tests use the base mode of each available catalog entry by default.
See the [alpha03 example](../docs/specs/2.0-alpha03/integration.md#изолированные-тесты-в-alpha03).
In alpha04 development builds, use [`testProfile("development")`](../featured-gradle-plugin/README.md#isolated-library-tests-alpha04-development)
to select a dynamic rule while keeping a forced base for other outputs.

## A changing provider

```kotlin
import dev.androidbroadcast.featured.Featured
import dev.androidbroadcast.featured.testing.TestRemoteConfig
import example.checkout.getMaxItems

suspend fun checkStaging() {
    val remote = TestRemoteConfig(active = mapOf("size" to "20"))
    Featured.create { provider(remote) }.use { session ->
        remote.respondWith(mapOf("size" to "42"))
        session.fetch()
        remote.respondWith(mapOf("size" to "70"))
        check(session.configValues.getMaxItems() == 20)
        session.activate()
        check(session.configValues.getMaxItems() == 42)
        session.refresh()
        check(session.configValues.getMaxItems() == 70)
        check(remote.refreshCount == 1)
    }
}
```

Responses replace the whole server map. Use `failNextRefresh(cause)` for one failure. `fetchCount`, `activateCount` and `refreshCount` count explicit commands independently. `TestSession.create { remote { put("size", "20") } }` combines this provider with a private mutable in-memory layer for `set` and `reset`. Close the session after the test.

## Install before an Activity starts

Provide one stable `TestEnvironment` object per graph. Its `install(featured)` must atomically replace the session and return an `AutoCloseable` that restores the prior binding. A failed install must leave the graph unchanged. Run the DI rule first, Featured next, and the Activity rule last. Use JUnit 4.13+.

```kotlin
@get:Rule(order = 0)
val flags = FeaturedRule(environment) {
    set(CheckoutFlags.newCheckout, true)
    remote { put("size", "20") }
}

@get:Rule(order = 1)
val ui = createAndroidComposeRule<MainActivity>()
```

During the test use `flags.remote.respondWith(...)` and the application's refresh action, or suspend `flags.set` and `flags.reset`. A seeded value masks the resolver until reset. Installation and cleanup happen on the runner thread. The rule restores the graph and closes its isolated session on failure as well. A second simultaneous installation into the same environment is rejected. The rule leaves disk overrides alone and cannot replace references captured before installation.

[Working Android test](../sample/android-app/src/androidTest/kotlin/dev/androidbroadcast/featured/sample/CheckoutUiTest.kt) · [Rule source](../featured-testing-junit4/src/main/kotlin/dev/androidbroadcast/featured/testing/junit4/FeaturedRule.kt) · [Acceptance scenarios](../docs/specs/2.0-alpha01/03-testing.md)
