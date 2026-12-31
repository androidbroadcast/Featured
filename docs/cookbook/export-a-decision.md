# Export one decision from a Kotlin feature

A checkout module owns `express`, `gift` and `limit`. The app needs to decide whether
to offer express checkout. Keep the [group](../../integration/policies/producer/build.gradle.kts)
internal and publish [one function](../../integration/policies/producer/src/commonMain/kotlin/Express.kt)
in the feature's common source set.

```kotlin
package probe

import dev.androidbroadcast.featured.ConfigReader

public fun ConfigReader.canUseExpressCheckout(): Boolean = isExpressEnabled()
```

Expose `featured-core` with `api` in the feature. Its `ConfigReader` appears in the
public signature. Import the function from the application and pass a live reader
or a snapshot. Do not copy the declaration or its key into the consumer's flags.

```kotlin
import probe.canUseExpressCheckout

if (session.configValues.canUseExpressCheckout()) showExpressDelivery()
```

The [app profile](../../integration/policies/consumer/app/build.gradle.kts) can configure
the **existing** key `checkout.express` without importing the group. The same producer
binary works with a fixed decision or a remote key. Without a catalog entry this
optional declaration uses its local default of false. Use `requireConfig()` when
the application must make an explicit choice.

## What becomes public

| Choice | Kotlin surface | Work per decision |
|---|---|---|
| Module `visibility = FeaturedVisibility.PUBLIC` | All groups inheriting the module setting, including the generated members | None |
| Group-level `visibility = FeaturedVisibility.PUBLIC` | Only the selected groups and all their generated members | None, move flags to their own group for finer control |
| Internal group and public feature function | One named Boolean decision, independent of generator names | One ordinary function, no registration |

Group visibility overrides the module setting. The default is internal. Making the
group public also exposes its snapshot API, opaque flag references and any scalar
parameters in it. The function alone keeps the raw getter, sibling and backing
group internal to Kotlin. It does not expose a stream, an editor or a typed handle
for overrides. Keep those responsibilities inside the producer when needed.
A non-inline function can call the internal getter without `@PublishedApi`.

Kotlin visibility is not an access-control boundary. Metadata remains available to
key validation, policy binding and the optional generated QA registry. The
[debug test](../../integration/policies/consumer/app/src/testDebug/kotlin/PolicyTest.kt)
discovers the sibling through that registry and observes an override through the
public function. Keep the inspector and overrides out of release builds. The one-line
function gives sufficient control here without another DSL visibility setting.

For a decision with two independent inputs, see the [confirmed rollout](confirmed-rollout.md).
It keeps the build gate first so an unsupported build can skip the remote read.

## Verify the boundary and the optimized branch

Use a fresh staging directory, the repository wrapper, JDK 17 and the Android SDK.

```sh
repo=$(mktemp -d)
python3 -B scripts/stage-publications.py --repo "$repo"
python3 -B scripts/verify-application-policies.py --repo "$repo" --negative --panel
python3 -B scripts/verify-application-policies.py --repo "$repo" --ir
```

The test publishes a KMP feature once, hides its source and builds a separate
[Android app](../../integration/policies/consumer/app/src/main/kotlin/MainActivity.kt).
It checks the producer's base decision, then runs the consumer with both remote
values. The [negative source](../../integration/policies/HiddenFlags.kt) must fail
compilation specifically for `CheckoutFlags`, `isExpressEnabled` and `isGiftEnabled`.
Normal compilation must succeed again after removing that source.

The [binary check](../../scripts/verify-application-policies.py) inspects string loads
in every DEX in the minified APK and AAB with IR off and on.

| Profile | Decision | `FT_PRIORITY_8410` | `FT_ECONOMY_3512` |
|---|---|---|---|
| alpha | Fixed off | Absent | Present |
| beta | Fixed on | Present | Absent |
| control | Remote | Present | Present |

R8 can see through this direct function and the selected policy when optimizing the
complete app. Other references or keep rules can retain the branch. Repeat the
[final binary check](../specs/2.0/removal.md) for your application.
