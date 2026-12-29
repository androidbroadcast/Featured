# Verify fixed and dynamic reads in alpha01

> Archived alpha01 procedure. Use [the alpha03 binary checks](specs/2.0/removal.md) for catalog flags, R8, desktop and iOS.

Run these commands from the repository root with JDK 17.

```sh
bash scripts/verify-ir.sh
./gradlew :sample:android-app:assembleRelease :featured-shrinker-tests:test
./gradlew :featured-swift-dce-tests:test -PrequireSwiftDce=true
```

Inspect `sample/shared/build/ir-proof/off.txt` and `on.txt`. The JVM target fixes `restricted` to false. With the plugin enabled, `fixedProbe` still invokes its receiver once and returns the constant. With the plugin disabled it invokes the generated getter. Both versions call `isNewCheckoutEnabled` for the dynamic flag.

After [publishing locally](specs/2.0-alpha01/07-integration.md) run `python3 scripts/check-consumer.py`. Its temporary `logs/on.javap` and `logs/off.javap` compare Android bytecode from a release library and a transitive AAR. The tests exercise all five fixed types, both Boolean values, a dynamic default and a seeded DefaultOnly value.

R8 regression fixtures exercise synthetic bytecode. The Swift test compiles a guarded fixture twice and checks symbols. The sample inherits Swift conditions without deriving flags from defaults. Physical removal of a branch is outside the alpha guarantee.
