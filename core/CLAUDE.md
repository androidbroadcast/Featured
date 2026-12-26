# Core

Follow [AGENTS.md](../AGENTS.md) and the [alpha contract](../docs/specs/2.0-alpha01/02-spec.md). Add portable tests under commonTest. Run `./gradlew :core:jvmTest :core:koverVerify :core:checkAndroidApi` plus applicable Apple checks.

Keep ConfigParam invariant and generated. Readers use memory only. Active versions and layers must be immutable for the double-collect snapshot algorithm. Keep typed decoding, source and candidate status in Frame. Avoid network serialization and implicit update commands. The app owns the remote provider. Bind QA behavior through the opt-in bridge in the separate overrides artifact.
