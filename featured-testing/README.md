# featured-testing

Test helpers for code that depends on `ConfigValues`.

## Usage

Add as `testImplementation` only — never ship in production.

```kotlin
testImplementation("dev.androidbroadcast.featured:featured-testing")
```

```kotlin
val flags = fakeConfigValues {
    set(MyFlags.newCheckout, true)
}
val sut = MyViewModel(flags)
```

The suspend factories `fakeConfigValues` and `ConfigValues.fake` return a real
`ConfigValues`. A seeded REMOTE flag resolves with source REMOTE. Seeding LOCAL or
ANY sets a local override with source LOCAL. Unset flags resolve to their declared
defaults. Call `override` or `resetOverride` to change local overrides during a test.
