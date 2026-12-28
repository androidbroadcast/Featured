# JVM inspector and warm-up baseline

> Legacy tooling outside the [2.0.0-alpha03 release](../docs/specs/2.0-alpha03/README.md).

Run the following command using JDK 17. The XML report under
`featured-debug-ui/build/test-results/jvmTest` contains CSV records with flag count,
iteration, phase, nanoseconds, provider reads and allocated bytes on the test thread.

```sh
./gradlew :featured-debug-ui:jvmTest --tests '*InspectorBaselineTest' --rerun
```

Measured on macOS 27.0.1 arm64 with JetBrains Runtime 17.0.9 and a single-threaded
coroutine test dispatcher. Each iteration starts with a fresh container over a seeded
in-memory benchmark provider. Its counter increments at the map lookup shared by explicit reads, initial observations and change-triggered observations. Warm-up reads all parameters. Initialization starts the same
state collector as the screen and drains pending observer work. Update writes one flag
and drains all notifications. The measurements exclude Compose rendering, disk and
network latency. Medians use five measured iterations after one discarded iteration.

| Flags | Phase | Milliseconds | Provider reads | Allocated bytes |
|---:|---|---:|---:|---:|
| 100 | warm | 0.79 | 100 | 407,192 |
| 100 | init | 4.78 | 500 | 3,432,096 |
| 100 | update | 0.36 | 3 | 66,936 |
| 1000 | warm | 8.42 | 1000 | 25,904,592 |
| 1000 | init | 65.62 | 5000 | 252,133,024 |
| 1000 | update | 2.84 | 3 | 975,000 |

At 1,000 flags, prioritize inspector initialization before optimizing single-flag updates. Reuse resolved observer emissions and avoid copying a full row map for unchanged rows in a follow-up. Compare that change against this baseline and the scoped-row regression tests.
