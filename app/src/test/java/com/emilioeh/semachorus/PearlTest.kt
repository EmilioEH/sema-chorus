package com.emilioeh.semachorus

import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import com.emilioeh.semachorus.ui.Idle
import com.emilioeh.semachorus.ui.PearlState
import com.emilioeh.semachorus.ui.THINKING
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

/** When the pearl moves, and when it keeps still. */
@OptIn(ExperimentalCoroutinesApi::class)
class PearlTest {
    private class Frames(val time: TestCoroutineScheduler) : MonotonicFrameClock {
        var drawn = 0
        override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R { delay(16); drawn++; return onFrame(time.currentTime * 1_000_000) }
    }
    private var work by mutableStateOf(false)
    private fun TestScope.set(on: Boolean) { work = on; Snapshot.sendApplyNotifications(); testScheduler.runCurrent() }

    @Test fun `it rests between idle moves, on a timer and not on frames, and never repeats one straight away`() = runTest {
        val frames = Frames(testScheduler); val pearl = PearlState()
        backgroundScope.launch(frames) { pearl.live { work } }
        val seen = mutableListOf<Idle>(); var still = 0; var moving = false; var drawn = 0
        repeat(15 * 60 * 10) {
            advanceTimeBy(100)
            val now = pearl.idleAt >= 0
            if (now && !moving) { if (seen.isNotEmpty()) assertTrue("rested only ${still * 100} ms", still >= 55); seen += pearl.idle }
            if (!now && !moving) assertEquals("drew while still", drawn, frames.drawn)
            still = if (now) 0 else still + 1; moving = now; drawn = frames.drawn
        }
        assertTrue(seen.size > 40)
        assertEquals(Idle.entries.toSet(), seen.toSet())
        seen.zipWithNext { a, b -> assertNotEquals(a, b) }
    }

    @Test fun `work starts it at once, even in the middle of an idle move`() = runTest {
        val pearl = PearlState()
        backgroundScope.launch(Frames(testScheduler)) { pearl.live { work } }
        while (pearl.idleAt < .5f) advanceTimeBy(16)
        set(true); advanceTimeBy(80)
        assertTrue(pearl.think >= 0)
        assertTrue("the idle move melts into the start", pearl.idleAt >= .5f)
        advanceTimeBy(300)
        assertEquals(-1f, pearl.idleAt)
    }

    @Test fun `when work ends, the round finishes and then it settles`() = runTest {
        val pearl = PearlState()
        backgroundScope.launch(Frames(testScheduler)) { pearl.live { work } }
        set(true); advanceTimeBy(1000); assertTrue(pearl.think in .8f..1f)
        set(false); advanceTimeBy(1000); assertTrue(pearl.think in 1.8f..2f)
        advanceTimeBy((THINKING * 1000).toLong() - 1900); assertEquals(-1f, pearl.think)
        advanceTimeBy(3500); assertEquals(-1f, pearl.idleAt); assertEquals(-1f, pearl.think)
    }

    @Test fun `work that goes on keeps it going round`() = runTest {
        val pearl = PearlState()
        backgroundScope.launch(Frames(testScheduler)) { pearl.live { work } }
        set(true)
        advanceTimeBy(9_000); assertTrue(pearl.think >= 0)
    }
}
