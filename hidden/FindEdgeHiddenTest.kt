package com.emilioeh.cudo

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.emilioeh.cudo.model.Board
import com.emilioeh.cudo.model.Camera
import com.emilioeh.cudo.model.Item
import com.emilioeh.cudo.model.ItemKind
import com.emilioeh.cudo.ui.BoardScreen
import com.emilioeh.cudo.ui.CudoTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class FindEdgeHiddenTest {
    @get:Rule val compose = createComposeRule()
    private var saved: List<Item> = emptyList()
    private var cam = Camera(30f, 20f, 1f)

    private fun board(items: List<Item>, picked: List<String> = emptyList()) {
        saved = items
        compose.setContent {
            CudoTheme {
                BoardScreen(
                    Board("h", "Hidden", 0L, 0L, camera = Camera(30f, 20f, 1f), items = items),
                    onSaveCamera = { cam = it }, onSaveItems = { saved = it }, onRename = {}, onBack = {},
                    startSelected = picked.singleOrNull(), startPicked = if (picked.size > 1) picked else emptyList(),
                )
            }
        }
        compose.waitForIdle()
    }

    private fun shows(d: String) = compose.onAllNodesWithContentDescription(d).fetchSemanticsNodes().isNotEmpty()
    private fun tap(d: String) { compose.onNodeWithContentDescription(d).performClick(); compose.waitForIdle() }
    private fun menu() { compose.waitForIdle(); if (shows("Open menu")) tap("Open menu") }
    private fun find(id: String) = saved.first { it.id == id }

    /** Waits for the save, which comes a moment after the change. */
    private fun until(what: String, ok: () -> Boolean) {
        try { compose.waitUntil(5_000) { ok() } } catch (e: Throwable) { throw AssertionError(what + ". Saved: " + saved, e) }
    }

    private val start = Item("n", ItemKind.Box, 30f, 20f, 120f, 90f, filled = true) // in the middle of the view

    private fun frames(n: Int) = repeat(n) { compose.mainClock.advanceTimeByFrame() }

    /** Drags the picked item by its middle to a spot on the screen (shares of its size), with tiny moves while there. */
    private fun dragTo(fx: Float, fy: Float, hold: Int) {
        board(listOf(start), listOf("n"))
        compose.mainClock.autoAdvance = false
        var to = Offset.Zero
        compose.onRoot().performTouchInput {
            to = Offset((width * fx).coerceIn(4f, width - 4f), (height * fy).coerceIn(4f, height - 4f))
            down(center)
        }
        frames(2)
        for (i in 1..20) {
            compose.onRoot().performTouchInput { moveTo(center + (to - center) * (i / 20f)) }
            frames(1)
        }
        for (i in 1..hold) {
            compose.onRoot().performTouchInput { moveTo(to + Offset(if (i % 2 == 0) 0f else 1f, 0f)) }
            frames(4)
        }
        compose.onRoot().performTouchInput { up() }
        frames(2)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        until("The item did not move") { find("n").x != start.x || find("n").y != start.y }
        compose.mainClock.advanceTimeBy(3_000)
        compose.waitForIdle()
    }

    /** dx, dy: which way the view has to travel over the board. */
    private fun edge(fx: Float, fy: Float, dx: Int, dy: Int, wide: Float, high: Float) {
        dragTo(fx, fy, 30)
        val movedX = (cam.centerX - 30f) * dx
        val movedY = (cam.centerY - 20f) * dy
        if (dx != 0) assertTrue("The board did not move along: $cam", movedX > 40f)
        if (dy != 0) assertTrue("The board did not move along: $cam", movedY > 40f)
        // The item is still under the finger, give or take the first bit of the drag.
        val n = find("n")
        val sx = (n.x - cam.centerX) * cam.zoom + wide / 2
        val sy = (n.y - cam.centerY) * cam.zoom + high / 2
        assertTrue("The item left the finger: $sx, $sy", kotlin.math.abs(sx - wide * fx) < 45f && kotlin.math.abs(sy - high * fy) < 45f)
        assertEquals("The zoom changed", 1f, cam.zoom, 0.001f)
        assertEquals("The item changed size", 120f, n.w, 0.5f)
    }

    @Config(qualifiers = INNER) @Test fun leftEdge() = edge(0f, 0.5f, -1, 0, 816f, 616f)
    @Config(qualifiers = INNER) @Test fun rightEdge() = edge(1f, 0.5f, 1, 0, 816f, 616f)
    @Config(qualifiers = INNER) @Test fun topEdge() = edge(0.5f, 0f, 0, -1, 816f, 616f)
    @Config(qualifiers = INNER) @Test fun bottomEdge() = edge(0.5f, 1f, 0, 1, 816f, 616f)
    @Config(qualifiers = COVER) @Test fun leftEdgeCover() = edge(0f, 0.5f, -1, 0, 416f, 657f)
    @Config(qualifiers = COVER) @Test fun rightEdgeCover() = edge(1f, 0.5f, 1, 0, 416f, 657f)

    @Config(qualifiers = INNER) @Test fun awayFromTheEdgeTheBoardStays() {
        dragTo(0.6f, 0.4f, 30)
        assertEquals("The board moved", Camera(30f, 20f, 1f), cam)
        assertEquals("The item is not where the finger took it", 30f + 81.6f, find("n").x, 20f)
        assertEquals("The item is not where the finger took it", 20f - 61.6f, find("n").y, 20f)
    }

    @Config(qualifiers = INNER) @Test fun theBoardStopsWhenTheFingerLifts() {
        dragTo(0f, 0.5f, 30)
        val after = cam
        compose.mainClock.advanceTimeBy(3_000)
        compose.waitForIdle()
        assertEquals("The board kept moving", after, cam)
    }

    @Config(qualifiers = INNER) @Test fun draggingEmptyBoardStillMovesItPlainly() {
        board(listOf(start.copy(x = 30f, y = -180f)))
        compose.mainClock.autoAdvance = false
        compose.onRoot().performTouchInput { down(center) }
        for (i in 1..20) { compose.onRoot().performTouchInput { moveTo(center + Offset(-width / 2f + 4f, 0f) * (i / 20f)) }; frames(1) }
        frames(60)
        compose.onRoot().performTouchInput { up() }
        compose.mainClock.autoAdvance = true
        compose.mainClock.advanceTimeBy(3_000)
        compose.waitForIdle()
        assertEquals("The board did not just follow the finger", 30f + 406.7f, cam.centerX, 25f)
    }
}

private const val COVER = "w416dp-h657dp-xxhdpi"
private const val INNER = "w816dp-h616dp-xxhdpi"
