@file:OptIn(dev.androidbroadcast.featured.FeaturedInternalApi::class)

package dev.androidbroadcast.featured.inspector

import dev.androidbroadcast.featured.CandidateStatus
import dev.androidbroadcast.featured.ConfigGroup
import dev.androidbroadcast.featured.ConfigParam
import dev.androidbroadcast.featured.ConfigValues
import dev.androidbroadcast.featured.Featured
import dev.androidbroadcast.featured.Policy
import dev.androidbroadcast.featured.RemoteConfig
import dev.androidbroadcast.featured.RemoteValues
import dev.androidbroadcast.featured.Source
import dev.androidbroadcast.featured.UpdateResult
import dev.androidbroadcast.featured.activeValues
import dev.androidbroadcast.featured.generatedParam
import dev.androidbroadcast.featured.overrides.FeaturedOverrides
import dev.androidbroadcast.featured.overrides.OverrideStorage
import dev.androidbroadcast.featured.overrides.override
import dev.androidbroadcast.featured.overrides.overrides
import dev.androidbroadcast.featured.overrides.resetOverride
import dev.androidbroadcast.featured.testing.TestRemoteConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal class MemoryStore : OverrideStorage {
    val entries = mutableMapOf<String, String>()
    var fail: String? = null
    var writes = 0

    override suspend fun load(): Map<String, String> = entries

    override suspend fun set(
        key: String,
        value: String,
    ) {
        check(key != fail) { "SENTINEL" }
        writes++
        entries[key] = value
    }

    override suspend fun remove(key: String) {
        writes++
        entries.remove(key)
    }

    override suspend fun clear() = entries.clear()
}

internal fun groupOf(vararg params: ConfigParam<*>): ConfigGroup<Unit> = object : ConfigGroup<Unit>({}, { params.toList() }) {}

internal fun ConfigValues.present(
    flags: List<InspectorFlag>,
    favorites: Set<String> = emptySet(),
): List<FlagReading> {
    val frame = diagnosticFrame(flags.map { it.param })
    return flags.mapIndexed { index, flag -> flag.reading(frame.rows[index], defaultValue(flag.param), flag.param.key in favorites) }
}

internal class DiagnosticsTest {
    private val limit = generatedParam("limit", 20, 30, "size")
    private val another = generatedParam("another", 30, remote = "size")
    private val nearby = generatedParam("nearby", 0, remote = "size_limit")
    private val groups = mapOf("First" to groupOf(limit), "Second" to groupOf(another, nearby))
    private val flags = inspectorFlags(groups)
    private val storage = MemoryStore()
    private val remote = TestRemoteConfig()

    private suspend fun open() =
        Featured.create {
            provider(remote)
            overrides(FeaturedOverrides(storage))
        }

    @Test
    fun expressionsUseTheActualCandidateAndEveryPolicy() =
        runTest {
            val fields = Policy.entries.map { generatedParam(it.name, true, false, "enabled", it) }
            val testFlags = inspectorFlags(mapOf("Flags" to groupOf(*fields.toTypedArray())))
            val session = open()
            val values = session.configValues
            val missing = values.present(testFlags)
            assertTrue("false || MISSING (false) → false" in missing.last().explanation())
            remote.respondWith(mapOf("enabled" to "true"))
            session.refresh()
            val rows = values.present(testFlags)
            for ((param, row) in fields.zip(rows)) assertEquals(values.inspect(param), row.reading)
            assertTrue("false && true → false" in rows[3].explanation())
            assertTrue("false || true → true" in rows[4].explanation())
            assertEquals(CandidateStatus.UNUSED, rows[1].status)
            assertEquals(Source.REMOTE, rows[2].reading.source)
            values.override(fields.last(), false)
            val masked = values.present(testFlags).last()
            assertTrue("OVERRIDE → false" in masked.explanation())
            assertTrue("false || true → true" in masked.explanation())
            assertTrue(masked.overridden && masked.automatic.value == true)
        }

    @Test
    fun filtersCombineTypedBuildDefaultIssuesFavoritesAndExactRemoteKey() =
        runTest {
            val session = open()
            val values = session.configValues
            val different = InspectorFilter(different = true)
            val exact = InspectorFilter(remoteKey = "size")
            val missing = exact.copy(problem = CandidateStatus.MISSING)
            val initial = values.present(flags)
            assertEquals(listOf("limit", "another"), initial.filter(missing::matches).map { it.key })
            assertTrue(initial.none(different::matches))
            remote.respondWith(mapOf("size" to "invalid", "size_limit" to "0"))
            session.refresh()
            val invalid = values.present(flags)
            assertTrue(invalid.none(missing::matches))
            assertEquals(2, invalid.count(exact.copy(problem = CandidateStatus.INVALID)::matches))
            assertEquals(CandidateStatus.PRESENT, invalid.last().status)
            remote.respondWith(mapOf("size" to "30"))
            session.refresh()
            var saved = emptySet<String>()
            val prefs = InspectorPreferences(setOf("removed")) { saved = it }
            prefs.pin("limit")
            assertEquals(setOf("limit", "removed"), saved)
            val renamed = inspectorFlags(groups, mapOf("limit" to InspectorDeclaration("New.name", "getNewName", null)))
            val rows = values.present(renamed, prefs.favoriteKeys.value)
            assertFalse(different.matches(rows.first()))
            assertEquals(Source.REMOTE, rows.first().reading.source)
            assertEquals(0, storage.writes)
            assertEquals(2, remote.refreshCount)
            values.override(limit, 6)
            val filtered = different.copy(query = "getNew", group = "First", favoritesOnly = true, overridesOnly = true, remoteKey = "size")
            val active = values.present(renamed, saved)
            assertEquals("limit", active.single(filtered::matches).key)
            assertEquals(30, active[1].reading.value)
            assertTrue(active.none(filtered.copy(group = "Second")::matches))
            assertTrue(active.none(filtered.copy(problem = CandidateStatus.UNUSED)::matches))
            assertTrue(active.all(InspectorFilter()::matches))
            assertEquals(6, values[limit])
            prefs.pin("limit")
            assertTrue(values.present(renamed, saved).none(filtered::matches))
            assertEquals(1, storage.writes)
        }

    @Test
    fun reportsOmitValuesAndUntrustedTextAcrossSources() =
        runTest {
            val locked = generatedParam("fixed", "SENTINEL", fixed = "SENTINEL-fixed")
            val text = generatedParam("text", "SENTINEL", "SENTINEL-default", "SENTINEL-remote")
            val invalid = generatedParam("number", 0, remote = "bad")
            val missing = generatedParam("missing", 0, remote = "none")
            val fields =
                inspectorFlags(
                    mapOf("Test" to groupOf(locked, text, invalid, missing)),
                    mapOf(
                        "text" to InspectorDeclaration("name", "read", "SENTINEL-description", ":app / debug", "development", "base"),
                    ),
                )
            val session = open()
            val values = session.configValues
            remote.respondWith(mapOf("SENTINEL-remote" to "SENTINEL-candidate", "bad" to "SENTINEL-raw"))
            session.refresh()
            values.override(text, "SENTINEL-override")
            val rows = values.present(fields)
            for (row in rows) {
                assertFalse("SENTINEL" in row.report(ReportPolicy()))
                assertEquals("Type · ${row.flag.type}", row.report(ReportPolicy(setOf(ReportField.Type))))
            }
            assertTrue("FORCED" in rows.first().report(ReportPolicy()))
            assertTrue("development" in rows[1].report(ReportPolicy()))
            assertTrue("INVALID" in rows[2].report(ReportPolicy()))
            assertTrue("MISSING" in rows.last().report(ReportPolicy()))
            val safe = rows[1].report(ReportPolicy(allowValues = setOf("text")))
            assertTrue("SENTINEL-override" in safe && "SENTINEL-candidate" in safe)
            assertFalse("SENTINEL-remote" in safe || "SENTINEL-description" in safe)
            val limited = ReportPolicy(setOf(ReportField.Type, ReportField.Explanation), setOf("text"))
            assertEquals("Type · String", rows[1].report(limited))
            val omitBuild = ReportPolicy(ReportField.entries.toSet() - ReportField.Build, setOf("text"))
            assertFalse("SENTINEL-default" in rows[1].report(omitBuild))
            val omitCandidate = ReportPolicy(ReportField.entries.toSet() - ReportField.Candidate, setOf("text"))
            assertFalse("SENTINEL-candidate" in rows[1].report(omitCandidate))
            values.resetOverride(text)
            assertTrue("OVERRIDE" in safe)
            assertEquals(1, remote.refreshCount)
            assertEquals(2, storage.writes)
        }

    @Test
    fun historyKeepsImmutableFramesAndMaskedTransitionsWithinOneSession() =
        runTest {
            val session = open()
            val values = session.configValues
            val params = flags.map { it.param }
            val history = InspectorHistory(values, flags, 4)
            val first = checkNotNull(history.snapshot())
            history.observe(values.diagnosticFrame(params))
            remote.respondWith(mapOf("size" to "30", "size_limit" to "0"))
            session.fetch()
            history.track(Cause.Activate) { session.activate() == UpdateResult.Success }
            val second = checkNotNull(history.snapshot())
            assertEquals(3, history.entries.value.size)
            assertTrue(history.entries.value.all { it.cause == Cause.Activate })
            assertTrue(first.diff(second).all { it.sourceChanged && it.statusChanged && !it.valueChanged })
            history.track(Cause.Edit, setOf("limit")) {
                values.override(limit, 6)
                true
            }
            remote.respondWith(mapOf("size" to "71", "size_limit" to "0"))
            session.refresh()
            history.observe(values.diagnosticFrame(params))
            val masked = history.entries.value.single { it.cause == Cause.Unknown && it.change.key == "limit" }
            assertTrue(masked.change.automaticChanged && !masked.change.valueChanged)
            history.track(Cause.Reset, setOf("limit")) {
                values.resetOverride(limit)
                true
            }
            assertEquals(4, history.entries.value.size)
            assertEquals(
                71,
                history.entries.value
                    .last()
                    .change.after.value,
            )
            assertEquals(30, second.rows.getValue("limit").value)
            val other = InspectorHistory(Featured.create().configValues, flags, 4)
            assertTrue(other.entries.value.isEmpty())
            history.clear()
            assertTrue(history.entries.value.isEmpty())
        }

    @Test
    fun unstableSnapshotsAreUnavailableAndDisabledHistoryKeepsNoEvents() =
        runTest {
            val remote =
                object : RemoteConfig {
                    override val active = MutableStateFlow<RemoteValues>(RemoteValues { error("SENTINEL") })

                    override suspend fun refresh(): UpdateResult = UpdateResult.NoChanges
                }
            val values = Featured.create { provider(remote) }.configValues
            val history = InspectorHistory(values, flags, 0)
            assertNull(history.snapshot())
            history.observe(values.diagnosticFrame(listOf(limit)))
            val row = values.present(flags).first()
            assertTrue(InspectorFilter(problem = CandidateStatus.ERROR).matches(row))
            assertFalse("SENTINEL" in row.report(ReportPolicy(allowValues = setOf("limit"))))
            remote.active.value = activeValues(mapOf("size" to "6"))
            history.observe(values.diagnosticFrame(listOf(limit)))
            assertTrue(history.entries.value.isEmpty())
            val offline =
                Featured
                    .create()
                    .configValues
                    .present(flags)
                    .first()
            assertTrue(InspectorFilter(problem = CandidateStatus.DISCONNECTED).matches(offline))
        }
}
