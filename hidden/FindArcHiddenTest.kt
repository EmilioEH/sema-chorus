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
class FindArcHiddenTest {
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

    private val other = setOf("Frames and layers", "Hide frames and layers")
    private fun nodes(words: Regex) = compose.onAllNodes(SemanticsMatcher("says $words") { n ->
        n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { words.containsMatchIn(it) && it !in other }
    })
    private fun at(words: Regex): Offset {
        val all = nodes(words).fetchSemanticsNodes()
        assertEquals("How many choices say $words", 1, all.size)
        return all[0].boundsInRoot.center
    }
    private val add = Regex("^Add items$|^Add$")
    private val sticky = Regex("sticky", RegexOption.IGNORE_CASE)
    private val draw = Regex("pencil|^Draw$", RegexOption.IGNORE_CASE)
    private val frame = Regex("frame", RegexOption.IGNORE_CASE)
    private val mode = Regex("^(Select|Move)( mode.*)?$")
    private val one = listOf(Item("b1", ItemKind.Box, -60f, -60f, 80f, 60f))

    private fun order() {
        board(one)
        tap("Open menu")
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
        val spots = listOf(add, sticky, draw, frame, mode).map { at(it) }
        // Top right to bottom left along the ring: each one further left and further down.
        spots.zipWithNext().forEachIndexed { i, (p, q) ->
            assertTrue("Choice ${i + 2} is not after choice ${i + 1}, going from top right to bottom left: $spots", q.x < p.x && q.y > p.y)
        }
    }
    @Config(qualifiers = COVER) @Test fun orderCover() = order()
    @Config(qualifiers = INNER) @Test fun orderInner() = order()

    @Config(qualifiers = COVER) @Test fun frameWorksFromTheTop() {
        board(one)
        tap("Open menu")
        at(frame)
        nodes(frame)[0].performClick()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        if (shows("iPhone")) tap("iPhone")
        assertTrue("No frame is ready to draw", compose.onAllNodesWithText("Drag to draw a frame", substring = true).fetchSemanticsNodes().isNotEmpty())
    }

    @Config(qualifiers = COVER) @Test fun addKeepsTheRest() {
        board(one)
        tap("Open menu")
        nodes(add)[0].performClick()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        for (d in listOf("Pictures", "Shapes", "Text", "Add an icon")) assertTrue("$d is gone from Add", shows(d))
        assertEquals("Frame is still under Add", 0, nodes(frame).fetchSemanticsNodes().size)
    }

    @Config(qualifiers = COVER) @Test fun moveAndSelectStillSwitch() {
        board(one)
        tap("Open menu")
        tap("Move mode, tap for select")
        assertTrue("Select is not on", shows("Select mode, tap for move"))
    }
}

private const val COVER = "w416dp-h657dp-xxhdpi"
private const val INNER = "w816dp-h616dp-xxhdpi"
