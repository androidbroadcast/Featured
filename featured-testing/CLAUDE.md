# Testing helpers

Keep the common API independent of disk, DI, Compose, JUnit and Firebase. See [README](README.md) and the [testing contract](../docs/specs/2.0-alpha01/03-testing.md). Use the actual runtime resolver. Fixed values reject seeds. TestRemoteConfig owns immutable full responses. JUnit installation belongs in the separate `:featured-testing-junit4` module. Run `./gradlew :featured-testing:jvmTest :featured-testing:koverVerify :featured-testing-junit4:test` and the simulator and Activity tests.
