# Upgrading from Featured 1.2.0 to 2.0

> Earlier Featured contract. For 2.0.0-alpha01 use the [integration guide](specs/2.0-alpha01/07-integration.md) and [current API](specs/2.0-alpha01/08-api.md).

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
| Precompiled 1.2.0 local or remote declaration, or a module still using the 1.2.0 generator | `ANY:<public key>` | Local override, then remote, then declared default |
| Version 2-generated `localFlags` entry named `new_checkout` | `LOCAL:new_checkout` | Local override, then declared default |
| Version 2-generated `remoteFlags` entry named `new_checkout` | None | Remote value, then declared default |

The old generated code calls the unscoped factory. Updating the runtime alone leaves
those descriptors in ANY, including flags originally declared in `remoteFlags`. Use the
descriptor actually shipped by each module to choose the destination. If an owner
regenerates later, plan a second explicit move from ANY to its new scope or discard
the override for a regenerated remote flag.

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

1. Inventory **all** legacy public keys, including keys that will be left in place.
   Before any write, reject plans in which a destination equals any legacy key or
   several sources share a destination. For example, with legacy keys `x` and
   `LOCAL:x`, moving `x` would overwrite or remove another flag's value. Handle such
   stores with a separate, journaled migration that stages originals before moving them.
2. For each allowlisted key, read the old value in its original persisted type.
3. If the destination is missing, copy the value using the destination provider's
   representation. Preserve an existing destination, including `false`, zero or an empty string.
4. Commit the destination before removing the old key. Use one transaction when the
   store supports it, or flush the copy before deleting the original and flush again.
   Once the legacy key is gone, rerunning the migration leaves subsequent resets intact.
5. Initialize the container and warm its parameters before the first synchronous getter.

Use DataStore's migration facility for DataStore-backed Android applications. A
SharedPreferences migration can write the typed destination and remove the source
in a single editor commit, checking its result. For Java Preferences, the runnable
[upgrade consumer](../verification/upgrade-from-1.2/current/src/main/kotlin/Upgrade.kt)
shows a copy-and-flush migration. Keep the migration scoped to the application's owned
keys. A store-wide clear can remove unrelated preferences.

### NSUserDefaults ownership

The iOS provider's `clear()` removes only entries tracked in
`dev.androidbroadcast.featured.written_keys`, an array of strings in the same suite.
A raw copied value can be readable yet survive `clearOverrides()`. Run the migration
before any process writes to the suite, and keep the complete old index as the basis
for changes. For each migrated entry, preserve an existing destination, add the
destination to the index, remove the legacy value and remove its old name from the
index. Preserve every unrelated index entry and foreign preference. Exclude the
reserved index key itself from the mapping. UserDefaults has no multi-key transaction:
keep a durable migration plan with enough information to replay incomplete moves
and repair the index after interruption. Mark the migration complete only after
verifying values and index membership; a later launch must respect subsequent resets.
A stored destination owned by the app must remain indexed even if its value is false.

## Run the regression against published 1.2.0

From the repository root with JDK 17 and the Android SDK configured, run:

```sh
node="featured-upgrade-$(uuidgen)"
./gradlew -p verification/upgrade-from-1.2/published jar run --args="$node write"
./gradlew -p verification/upgrade-from-1.2/published run --args="$node restart"
./gradlew -p verification/upgrade-from-1.2/current run --args="$node migrate"
./gradlew -p verification/upgrade-from-1.2/current run --args="$node restart"
```

The first two processes use the published plugin, BOM, core and Java Preferences provider
from Maven Central. They write actual bare keys and check the cold and warmed generated
getter after restart. The third uses this checkout's generator and runtime against the
same preferences node and loads the original local and remote descriptors from the
1.2.0 consumer JAR alongside regenerated version 2 descriptors. It verifies the old
binary uses ANY for both, and rejects an overlapping migration without writing any
key. It checks values and sources before and after migration, resets
the local flag and changes the hand-written override. A fourth JVM opens the same node,
reruns the migration, verifies both edits survive and removes the test node.
