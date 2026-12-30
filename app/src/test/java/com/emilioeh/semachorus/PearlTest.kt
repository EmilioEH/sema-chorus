package com.emilioeh.semachorus

import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import com.emilioeh.semachorus.ui.Idle
import com.emilioeh.semachorus.ui.Move
import com.emilioeh.semachorus.ui.PearlState
import com.emilioeh.semachorus.ui.THINKING
import com.emilioeh.semachorus.ui.quickRest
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
    private var move by mutableStateOf(Move.REST)
    private fun TestScope.set(on: Boolean) = set(if (on) Move.WORK else Move.REST)
    private fun TestScope.set(to: Move) { move = to; Snapshot.sendApplyNotifications(); testScheduler.runCurrent() }

    @Test fun `it rests between idle moves, on a timer and not on frames, and never repeats one straight away`() = runTest {
        val frames = Frames(testScheduler); val pearl = PearlState()
        backgroundScope.launch(frames) { pearl.live { move } }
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
        backgroundScope.launch(Frames(testScheduler)) { pearl.live { move } }
        while (pearl.idleAt < .5f) advanceTimeBy(16)
        set(true); advanceTimeBy(80)
        assertTrue(pearl.think >= 0)
        assertTrue("the idle move melts into the start", pearl.idleAt >= .5f)
        advanceTimeBy(300)
        assertEquals(-1f, pearl.idleAt)
    }

    @Test fun `when work ends, the round finishes and then it settles`() = runTest {
        val pearl = PearlState()
        backgroundScope.launch(Frames(testScheduler)) { pearl.live { move } }
        set(true); advanceTimeBy(1000); assertTrue(pearl.think in .8f..1f)
        set(false); advanceTimeBy(1000); assertTrue(pearl.think in 1.8f..2f)
        advanceTimeBy((THINKING * 1000).toLong() - 1900); assertEquals(-1f, pearl.think)
        advanceTimeBy(3500); assertEquals(-1f, pearl.idleAt); assertEquals(-1f, pearl.think)
    }

    @Test fun `work that goes on keeps it going round`() = runTest {
        val pearl = PearlState()
        backgroundScope.launch(Frames(testScheduler)) { pearl.live { move } }
        set(true)
        advanceTimeBy(9_000); assertTrue(pearl.think >= 0)
    }

    @Test fun `a simple answer leaps, lands when the answer is there, and rests`() = runTest {
        val pearl = PearlState()
        backgroundScope.launch(Frames(testScheduler)) { pearl.live { move } }
        set(Move.LEAP); advanceTimeBy(1500); assertEquals(Move.LEAP, pearl.quick); assertTrue(pearl.quickAt in 1.4f..1.5f); assertEquals(-1f, pearl.think)
        set(Move.REST); advanceTimeBy(100); assertTrue("the line in the air still lands", pearl.quickEnd in 1.4f..1.6f && pearl.quick == Move.LEAP)
        advanceTimeBy((quickRest(Move.LEAP, pearl.quickEnd) * 1000).toLong()); assertEquals(Move.REST, pearl.quick); assertEquals(-1f, pearl.quickAt)
        // Even an answer that takes no time gets one whole hop, and it is over in about a second.
        assertTrue(quickRest(Move.LEAP, 0f) in .8f..1.1f); assertTrue(quickRest(Move.SPLIT, 0f) in 1.2f..1.6f)
    }

    @Test fun `real work takes over from a quick move at once`() = runTest {
        for (quick in listOf(Move.LEAP, Move.SPLIT)) {
            val pearl = PearlState(); val running = backgroundScope.launch(Frames(testScheduler)) { pearl.live { move } }
            set(quick); advanceTimeBy(700); set(Move.WORK); advanceTimeBy(60)
            assertTrue(pearl.think >= 0); assertEquals("it melts into the big move", quick, pearl.quick)
            advanceTimeBy(6_000); assertTrue(pearl.think >= 0); assertEquals(Move.REST, pearl.quick)
            running.cancel(); set(Move.REST); advanceTimeBy(100)
        }
    }

    @Test fun `a lookup in the middle of an answer goes from leap to split`() = runTest {
        val pearl = PearlState()
        backgroundScope.launch(Frames(testScheduler)) { pearl.live { move } }
        set(Move.LEAP); advanceTimeBy(400); set(Move.SPLIT); advanceTimeBy(1_500)
        assertEquals(Move.SPLIT, pearl.quick); assertEquals(-1f, pearl.quickEnd)
    }
}
