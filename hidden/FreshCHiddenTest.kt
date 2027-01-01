package com.emilioeh.cudo

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.click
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
class FreshCHiddenTest {
    @get:Rule val compose = createComposeRule()
    private var saved: List<Item> = emptyList()

    private fun board(items: List<Item>, picked: List<String> = emptyList()) {
        saved = items
        compose.setContent {
            CudoTheme {
                BoardScreen(
                    Board("h", "Hidden", 0L, 0L, camera = Camera(30f, 20f, 1f), items = items),
                    onSaveCamera = {}, onSaveItems = { saved = it }, onRename = {}, onBack = {},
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

    private val one = listOf(Item("b1", ItemKind.Box, 300f, 100f, 80f, 60f))

    /** A tap on the board itself, well away from the item, the panels, the map and the menu. */
    private fun tapBoard(x: Int, y: Int) {
        compose.onRoot().performTouchInput { click(Offset(x.dp.toPx(), y.dp.toPx())) }
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
    }

    @Config(qualifiers = INNER) @Test fun aTapOnTheBoardClosesTheLeftPanel() {
        board(one)
        tap("Frames and layers")
        assertTrue("The left panel did not open", shows("Hide frames and layers"))
        tapBoard(450, 380)
        assertTrue("The left panel is still open", !shows("Hide frames and layers"))
        assertTrue("The way back in is gone", shows("Frames and layers"))
    }

    @Config(qualifiers = INNER) @Test fun aTapOnTheBoardClosesTheRightPanel() {
        val far = one.map { it.copy(x = -178f, y = -138f) } // at the top left, far from the panel and the tap
        board(far, listOf("b1"))
        tap("Style, arrange and align")
        assertTrue("The right panel did not open", shows("Hide style panel"))
        tapBoard(330, 430)
        assertTrue("The right panel is still open", !shows("Hide style panel"))
        assertEquals("The tap changed the board", far, saved)
    }

    private fun arc(x: Int, y: Int) {
        board(one)
        tap("Open menu")
        assertTrue("The menu did not open", shows("Add items"))
        tapBoard(x, y)
        assertTrue("The menu is still open", !shows("Add items") && shows("Open menu"))
        assertEquals("The tap changed the board", one, saved)
    }

    @Config(qualifiers = COVER) @Test fun aTapOnTheBoardClosesTheMenuCover() = arc(90, 260)
    @Config(qualifiers = INNER) @Test fun aTapOnTheBoardClosesTheMenuInner() = arc(400, 250)

    @Config(qualifiers = INNER) @Test fun aTapOnAnItemStillPicksIt() {
        board(one.map { it.copy(x = 30f, y = 20f, w = 160f, h = 120f, filled = true) }) // an outlined box lets a tap inside it through
        tapBoard(408, 308)
        assertTrue("The item was not picked", shows("Delete"))
    }
}

private const val COVER = "w416dp-h657dp-xxhdpi"
private const val INNER = "w816dp-h616dp-xxhdpi"
