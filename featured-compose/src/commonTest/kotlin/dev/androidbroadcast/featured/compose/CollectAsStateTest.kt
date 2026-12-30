@file:OptIn(dev.androidbroadcast.featured.FeaturedInternalApi::class)

package dev.androidbroadcast.featured.compose

import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composition
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import dev.androidbroadcast.featured.ConfigGroup
import dev.androidbroadcast.featured.generatedParam
import dev.androidbroadcast.featured.testing.TestSession
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

internal class CollectAsStateTest {
    private object Applier : AbstractApplier<Unit>(Unit) {
        override fun insertBottomUp(
            index: Int,
            instance: Unit,
        ) {}

        override fun insertTopDown(
            index: Int,
            instance: Unit,
        ) {}

        override fun move(
            from: Int,
            to: Int,
            count: Int,
        ) {}

        override fun remove(
            index: Int,
            count: Int,
        ) {}

        override fun onClear() {}
    }

    @Test
    fun firstCommittedFrameBelongsToCurrentUserAndParameter() =
        runTest {
            val limit = generatedParam("limit", 20, remote = "size")
            val other = generatedParam("other", 7)
            val group = object : ConfigGroup<Int>({ it[limit] }, { listOf(limit) }) {}
            val fixed = generatedParam("fixedLimit", 30, remote = "size", fixed = 50)
            val fixedGroup = object : ConfigGroup<Int>({ it[fixed] }, { listOf(fixed) }) {}
            val selectedGroup = mutableStateOf<ConfigGroup<Int>>(group)
            val alice = TestSession.create { remote { put("size", "42") } }
            val bob = TestSession.create { set(limit, 6) }
            val user = mutableStateOf(alice.featured.configValues)
            val selected = mutableStateOf(limit)
            val frames = mutableListOf<Triple<Int, Int?, Int>>()
            val clock = BroadcastFrameClock()
            val recomposer = Recomposer(coroutineContext + clock)
            val runner = launch(clock) { recomposer.runRecomposeAndApplyChanges() }
            val composition = Composition(Applier, recomposer)
            var time = 0L

            fun frame() {
                testScheduler.runCurrent()
                Snapshot.sendApplyNotifications()
                testScheduler.runCurrent()
                clock.sendFrame(++time)
                testScheduler.runCurrent()
            }
            try {
                composition.setContent {
                    CompositionLocalProvider(LocalConfigValues provides user.value) {
                        val values = LocalConfigValues.current
                        val value = values.collectAsState(selected.value).value
                        val nullable = values.collectAsState(selectedGroup.value).value
                        val seeded = values.collectAsState(selectedGroup.value, -1).value
                        SideEffect { frames += Triple(value, nullable, seeded) }
                    }
                }
                assertEquals(Triple(42, null, -1), frames.first())
                repeat(3) { frame() }
                assertEquals(Triple(42, 42, 42), frames.last())
                frames.clear()
                user.value = bob.featured.configValues
                repeat(3) { frame() }
                assertEquals(Triple(6, null, -1), frames.first())
                assertEquals(Triple(6, 6, 6), frames.last())
                frames.clear()
                selected.value = other
                repeat(2) { frame() }
                assertEquals(Triple(7, 6, 6), frames.first())
                bob.set(limit, 9)
                repeat(2) { frame() }
                assertEquals(Triple(7, 9, 9), frames.last())
                frames.clear()
                selected.value = fixed
                selectedGroup.value = fixedGroup
                repeat(3) { frame() }
                assertEquals(Triple(50, null, -1), frames.first())
                assertEquals(Triple(50, 50, 50), frames.last())
                frames.clear()
                alice.set(limit, 92)
                selected.value = limit
                selectedGroup.value = group
                repeat(3) { frame() }
                assertEquals(Triple(9, null, -1), frames.first())
                assertEquals(Triple(9, 9, 9), frames.last())
                assertEquals(0, alice.remote.fetchCount + alice.remote.refreshCount + bob.remote.refreshCount)
            } finally {
                composition.dispose()
                recomposer.cancel()
                runner.join()
                alice.close()
                bob.close()
            }
        }
}
