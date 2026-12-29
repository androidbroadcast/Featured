# Checkout lab

Follow the [sample guide](README.md). Declare flags and their catalog modes in the owning feature module. Keep shared groups public and `:sample:shared` independent of the product profile. Change the profiles and platform bindings together in [CheckoutPolicies](build-logic/src/main/kotlin/sample/CheckoutPolicies.kt).

The three launchers compile [the same debug screen](debug/kotlin/dev/androidbroadcast/featured/DebugSampleApp.kt) with a generated catalog. Share one QA coordinator across the two accounts per installation. Keep their provider state independent and the injected JUnit session isolated from real storage. Release must work without the inspector or overrides.

Only the in-repository sample substitutes the compiler and QA projects before publication. Keep the independent integration builds free of source substitution. Run the [UI and artifact checks](README.md#verify-the-sample) on all affected platforms and `bash scripts/verify-ir.sh` for changes to the JVM probe.
