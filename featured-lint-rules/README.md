# featured-lint-rules

> These rules target the legacy API. See the [Featured 2.0 publication list](../CONTRIBUTING.md#check-the-20-publication-bundle) for supported artifacts.

Android Lint rule set that mirrors `featured-detekt-rules` for teams using Lint.

## Setup

```kotlin
lintChecks("dev.androidbroadcast.featured:featured-lint-rules")
```

## Rules

| Detector | Issue |
|----------|-------|
| `HardcodedFlagValueDetector` | Boolean/value literal used instead of reading from `ConfigValues` |

More rules are being added to reach parity with the detekt set.
