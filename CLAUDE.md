# Featured

Start with [AGENTS.md](AGENTS.md) for the module map, build conventions, testing commands and contribution workflow. The [published alpha02 guide](docs/specs/2.0-alpha02/integration.md) follows the [2.0 branch contract](docs/specs/2.0/README.md). The [integration guide](docs/specs/2.0-alpha01/07-integration.md), [API](docs/specs/2.0-alpha01/08-api.md) and tests in the alpha01 specification describe alpha01. See the [Featured 2.0 Wiki](https://github.com/androidbroadcast/Featured/wiki/V2) for alpha02. Older RFCs, the 1.x Wiki pages and legacy module instructions describe earlier versions.

## Working rules

- Read the module guide and the relevant Gradle build file. Use JDK 17, the wrapper, Kotlin DSL and the version catalog. Keep public API types explicit and comments in English. Format with `./gradlew spotlessApply`.
- Own declarations in `featured { flags("Group") { ... } }`. Consumers import the generated object and `ConfigReader` extension functions. Each application key is unique. Use one exact variant of the owning module or one KMP target.
- Keep production free of the QA and testing dependencies. Reproduce integration from a fresh Maven Local directory with `scripts/check-consumer.py`. Verify the included Gradle build separately.
- Resolve in the order force, override, built-in policy. Preserve immutable snapshots, distinct observations and independent user sessions. Only an explicit `forceFor` can enable IR substitution.
- Keep `legacy-core` and its dependents isolated from alpha consumers. Retain the Android API gate, coverage floors, test fixtures and existing release infrastructure.
- Use [CONTRIBUTING.md](CONTRIBUTING.md) for PR and release policy. Branch changes target `develop`. The alpha test workflow publishes locally only.

## Compatibility policy

Run `./gradlew checkAndroidApi :android-api-compat:test` against the [Android ABI baselines](docs/specs/api-compat-gate.md) before delivery. A breaking stable Android API change requires a major release. The gate does not compute the version bump. For preview targets, iOS and JVM public API may change in a minor release without a major bump.
