# Upgrading from Featured 1.2.0 to 2.0

Version 2 changes which stored overrides apply on stable Android. An app can still compile
and link while a previously effective override stops influencing a flag. This behavioral
break requires a major release under the project's [versioning policy](../CONTRIBUTING.md#versioning-policy).
The development version is `2.0.0-SNAPSHOT`.

## Choose an owner for each existing override

Version 1.2.0 stored local overrides under bare keys such as `new_checkout`. Version 2
leaves those entries untouched and reads scoped slots. By default an upgrade starts
with fresh local override slots. Remote providers continue to query the public key.

| Declaration in version 2 | Storage destination for an old local override | Effective resolution with the default strategy |
|---|---|---|
| Hand-written `ConfigParam("attempts", 1)` | `ANY:attempts` | Local override, then remote, then declared default |
| Generated `localFlags` entry named `new_checkout` | `LOCAL:new_checkout` | Local override, then declared default |
| Generated `remoteFlags` entry named `new_checkout` | None | Remote value, then declared default |

When a bare key now has both LOCAL and REMOTE owners, only the local flag can inherit
the override. If the old override was intended to simulate a remote response, discard
it or move that behavior into a test remote provider. If the new declarations use
different types, validate the stored type against the chosen local owner before copying.
A hand-written parameter with explicit scope follows that scope's row.

## Migrate during application startup

Decide which overrides should survive before shipping the upgrade. Applications that
want fresh state can leave bare entries untouched. To preserve selected overrides,
use the storage backend's migration mechanism before constructing providers, starting
observers or allowing writes. Include an explicit mapping of old keys to destinations.

1. For each allowlisted key, read the old value in its original persisted type.
2. If the destination is missing, copy the value using the destination provider's
   representation. Preserve an existing destination, including `false`, zero or an empty string.
3. Commit the destination before removing the old key. Use one transaction when the
   store supports it, or flush the copy before deleting the original and flush again.
   Once the legacy key is gone, rerunning the migration leaves subsequent resets intact.
4. Initialize the container and warm its parameters before the first synchronous getter.

Use DataStore's migration facility for DataStore-backed Android applications. A
SharedPreferences migration can write the typed destination and remove the source
in a single editor commit, checking its result. For Java Preferences, the runnable
[upgrade consumer](../verification/upgrade-from-1.2/current/src/main/kotlin/Upgrade.kt)
shows a copy-and-flush migration. Keep the migration scoped to the application's owned
keys. A store-wide clear can remove unrelated preferences.

## Run the regression against published 1.2.0

From the repository root with JDK 17 and the Android SDK configured, run:

```sh
node="featured-upgrade-$(uuidgen)"
./gradlew -p verification/upgrade-from-1.2/published run --args="$node write"
./gradlew -p verification/upgrade-from-1.2/published run --args="$node restart"
./gradlew -p verification/upgrade-from-1.2/current run --args="$node"
```

The first two processes use the published plugin, BOM, core and Java Preferences provider
from Maven Central. They write actual bare keys and check the cold and warmed generated
getter after restart. The third uses this checkout's generator and runtime against the
same preferences node. It checks values and sources before and after migration, resets
the local flag, changes the hand-written override, then reruns the migration and verifies
both edits survive. It removes the test preferences node on exit.
