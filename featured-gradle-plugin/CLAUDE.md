# Featured Gradle build

Use [the module README](README.md) and [root workflow](../AGENTS.md). This plugin is an included build. Run `./gradlew :featured-gradle-plugin:test` from the repository root.

- `FeaturedExtension.kt` holds the DSL and validation. Reject unknown or duplicate rules, duplicate application keys, unsupported types and conflicting names before generation.
- `FeaturedPlugin.kt` wires Kotlin/JVM and KMP source directories. `AndroidWiring.kt` isolates AGP classes so a pure JVM consumer needs no AGP. Keep task inputs provider-backed and free of cross-project model reads.
- `GenerateConfigParamTask.kt` emits one group and typed snapshot per declaration set. KMP commonMain owns the group. Per-target actual factories and reader extensions select effective values and metadata.
- `VerifyKeys.kt` checks selected runtime binaries via ASM and the application's own DSL before packaging. Preserve cache behavior after ordinary body edits, changed declarations and removal of the final flag.
- `CompilerSupport.kt` checks the compiler version before resolving the optional IR plugin. Verify both modes with `bash scripts/verify-ir.sh` and the standalone AAR consumer.
- Preserve both plugin markers. Check `:featured-gradle-plugin:publishToMavenLocal` and the independent consumer after generator, classpath or publishing changes.
