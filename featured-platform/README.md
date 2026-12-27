# featured-platform

> Earlier Featured contract. For 2.0.0-alpha01 use the [integration guide](../docs/specs/2.0-alpha01/07-integration.md) and [current API](../docs/specs/2.0-alpha01/08-api.md).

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
