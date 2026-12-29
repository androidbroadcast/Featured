@file:OptIn(FeaturedInternalApi::class)

package dev.androidbroadcast.featured

import app.cash.turbine.test
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal class ResolutionTest {
    private class Remote(
        initial: RemoteValues,
    ) : RemoteConfig {
        override val active = MutableStateFlow(initial)

        override suspend fun refresh(): UpdateResult = error("No commands during inspection")
    }

    private class Overrides : LayerBinding {
        override val state = MutableStateFlow(Layer(mapOf("number" to "6", "fixed" to "true")))

        override suspend fun prepare() {}
    }

    @Test
    fun everyPolicyMatchesTheRealReaderAndSkipsUnusedInputs() =
        runTest {
            val lookups = mutableListOf<String>()
            val remote =
                Remote(
                    StableValues {
                        lookups.add(it)
                        "true"
                    },
                )
            val params =
                Policy.entries.map { generatedParam(it.name, true, false, it.name, it) } +
                    generatedParam("fixed", true, remote = "opposite", fixed = false)
            val session =
                Featured.create {
                    provider(remote)
                    bind(Overrides())
                }
            val values = session.configValues
            val frame = values.diagnosticFrame(params)
            assertTrue(frame.stable && frame.connected)
            assertEquals(Policy.entries.filter { it != Policy.DefaultOnly }.map { it.name }, lookups)
            for ((param, row) in params.zip(frame.rows)) {
                assertEquals(values.inspect(param), row.reading)
                assertEquals(row.reading, row.automatic)
                assertEquals(if (row.reading.candidate == CandidateStatus.UNUSED) null else true, row.candidate)
            }
            assertEquals(ConfigValue(false, Source.FORCED), frame.rows.last().reading)
            assertFalse("opposite" in lookups)
            session.close()
            assertFailsWith<IllegalStateException> { values.requireOpen() }
        }

    @Test
    fun fixedAndLocalCatalogsDoNotReadOrSubscribeToActiveValues() =
        runTest {
            var accesses = 0
            val remote =
                object : RemoteConfig {
                    private val source = MutableStateFlow<RemoteValues>(activeValues(mapOf("opposite" to "true")))
                    override val active get() = source.also { accesses++ }

                    override suspend fun refresh(): UpdateResult = error("No remote commands")
                }
            val session =
                Featured.create {
                    provider(remote)
                    bind(Overrides())
                }
            accesses = 0
            val params =
                listOf(
                    generatedParam("fixed", true, remote = "opposite", fixed = false),
                    generatedParam("local", 4, remote = "unused", policy = Policy.DefaultOnly),
                )
            session.configValues.observeDiagnostics(params).test {
                val frame = awaitItem()
                assertEquals(ConfigValue(false, Source.FORCED), frame.rows.first().reading)
                assertEquals(ConfigValue(4, Source.DEFAULT), frame.rows.last().reading)
                assertTrue(frame.connected)
                expectNoEvents()
                session.close()
                awaitComplete()
            }
            assertEquals(0, accesses)
        }

    @Test
    fun previewSeesMaskedPublicationsWithoutAWrite() =
        runTest {
            val remote = Remote(activeValues(mapOf("r" to "42")))
            val layer = Overrides()
            val param = generatedParam("number", 20, 30, "r")
            val session =
                Featured.create {
                    provider(remote)
                    bind(layer)
                }
            val values = session.configValues
            values.observeDiagnostics(listOf(param)).test {
                val first = awaitItem()
                assertEquals(ConfigValue(6, Source.OVERRIDE), first.rows.single().reading)
                assertEquals(42, first.rows.single().candidate)
                remote.active.value = activeValues(mapOf("r" to "71"))
                val second = awaitItem()
                assertEquals(first.layer, second.layer)
                assertEquals(
                    42,
                    first.rows
                        .single()
                        .automatic.value,
                )
                assertEquals(ConfigValue(71, Source.REMOTE, CandidateStatus.PRESENT), second.rows.single().automatic)
                assertEquals(6, values[param])
                layer.state.value = Layer(emptyMap())
                assertEquals(second.rows.single().automatic, awaitItem().rows.single().reading)
                session.close()
                awaitComplete()
            }
        }

    @Test
    fun missingInvalidAndErrorsDoNotExposeRawPayloads() =
        runTest {
            val params = listOf(generatedParam("number", 0, remote = "n"))
            val absent = Featured.create().configValues.diagnosticFrame(params)
            assertFalse(absent.connected)
            assertEquals(
                CandidateStatus.DISCONNECTED,
                absent.rows
                    .single()
                    .reading.candidate,
            )
            val remote = Remote(RemoteValues { null })
            val values = Featured.create { provider(remote) }.configValues
            for ((status, lookup) in listOf(
                CandidateStatus.MISSING to RemoteValues { null },
                CandidateStatus.INVALID to RemoteValues { "secret" },
                CandidateStatus.ERROR to RemoteValues { error("secret") },
            )) {
                remote.active.value = lookup
                val frame = values.diagnosticFrame(params)
                assertFalse(frame.stable)
                assertNull(frame.rows.single().candidate)
                assertEquals(
                    status,
                    frame.rows
                        .single()
                        .reading.candidate,
                )
                assertFalse("secret" in frame.toString())
            }
            remote.active.value = RemoteValues { throw CancellationException() }
            assertFailsWith<CancellationException> { values.diagnosticFrame(params) }
        }
}
