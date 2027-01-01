# featured-platform

> This module requires `legacy-core`. In [Featured 2.0](../docs/getting-started.md), the host application owns its provider and [optional QA storage](../featured-overrides/README.md).

Platform-specific default provider resolution.

## Usage

```kotlin
implementation("dev.androidbroadcast.featured:featured-platform")
```

`DefaultLocalProvider()` returns the recommended `LocalConfigValueProvider` for the current platform:

| Platform | Provider |
|----------|---------|
| Android | DataStore |
| iOS | NSUserDefaults |
| JVM | Java Preferences |

```kotlin
val configValues = ConfigValues(
    localProvider = DefaultLocalProvider(),
    remoteProvider = firebaseProvider,
)
```

If you need custom local persistence (e.g. encrypted storage), implement `LocalConfigValueProvider` directly and skip this module.
