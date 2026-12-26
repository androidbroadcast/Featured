# Compose Multiplatform

For Maven Central alpha01, add `dev.androidbroadcast.featured:featured-compose:2.0.0-alpha01` to `commonMain` or the Android application. With the [local alpha02 candidate](../docs/specs/2.0-alpha02/integration.md), use `2.0.0-alpha02` for the adapter as well as the plugins and other libraries. The adapter depends on Compose Runtime.

```kotlin
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import dev.androidbroadcast.featured.ConfigValues
import dev.androidbroadcast.featured.compose.collectAsState
import example.checkout.CheckoutFlags

@Composable
fun Checkout(values: ConfigValues, showLimit: @Composable (Int) -> Unit) {
    val limit by values.collectAsState(CheckoutFlags.maxItems)
    showLimit(limit)
}
```

The first committed frame reads the current value synchronously. Changing the session or parameter creates a fresh state holder. For related fields use `values.collectAsState(CheckoutFlags)`, initially null, or `values.collectAsState(CheckoutFlags, initial)` with a group snapshot for this account. Each subsequent emission represents one coherent set of fields. A source change with an equal value produces no emission.

Use `CompositionLocalProvider(LocalConfigValues provides values)` when passing values through a subtree. The owner creates and closes the session outside the collector. No collector fetches data.

## Boolean flags in the local alpha02 candidate

With the matching generator and runtime, subscribe to the group and branch directly on
the generated getter. If you use a custom provider, the initial and every subsequent
active version must implement `StableValues` for group snapshots, for example by
publishing `activeValues(map)`.

```kotlin
val checkout: ConfigReader = values.collectAsState(CheckoutFlags).value ?: values
if (checkout.isNewCheckoutEnabled()) NewCheckoutScreen() else ClassicCheckoutScreen()
```

Only changes within the subscribed group invalidate this state. For a second group,
subscribe to it separately. The subscription itself can survive branch removal.

See [Checkout lab](../sample/shared/src/commonMain/kotlin/dev/androidbroadcast/featured/SampleApp.kt) and the [first-frame test](src/commonTest/kotlin/dev/androidbroadcast/featured/compose/CollectAsStateTest.kt).
