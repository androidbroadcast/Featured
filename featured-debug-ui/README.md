# featured-debug-ui

> Earlier Featured contract. For 2.0.0-alpha01 use the [integration guide](../docs/specs/2.0-alpha01/07-integration.md) and [current API](../docs/specs/2.0-alpha01/08-api.md).

Ready-made Compose screen for runtime flag inspection and override. Intended for debug builds only.

## Setup

```kotlin
debugImplementation("dev.androidbroadcast.featured:featured-debug-ui")
```

## Usage

Embed `FeatureFlagsDebugScreen` behind a dev-menu, shake gesture, or debug settings screen. Pass an explicit `List<ConfigParam<*>>` as the registry.

**Recommended — use the aggregator plugin** (multi-module projects): apply `dev.androidbroadcast.featured.application` in the app module and declare feature modules via `featuredAggregation(project(...))`. The plugin generates `GeneratedFeaturedRegistry.all` at build time.

```kotlin
FeatureFlagsDebugScreen(
    configValues = configValues,
    registry = GeneratedFeaturedRegistry.all,
)
```

**Alternative — inline list** (small / single-module projects):

```kotlin
FeatureFlagsDebugScreen(
    configValues = configValues,
    registry = listOf(MyFlags.flagA, MyFlags.flagB),
)
```

Rows display scope, public key, value and source. LOCAL and ANY flags support local
overrides stored by the configured provider. REMOTE rows are read-only and display the
remote provider result or the declared default when the provider has no value.

The generated registry carries base defaults for every Android build type. When its
source badge shows DEFAULT, the displayed value comes from that base default. An
Android accessor can use a different build-type default. A stored local override
appears with source LOCAL and the base default remains visible for reference.
