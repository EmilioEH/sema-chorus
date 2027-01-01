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
class FreshBHiddenTest {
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

    private fun openPanel() {
        tap("Style, arrange and align")
        val folded = SemanticsMatcher("folded section") { n ->
            n.config.getOrNull(SemanticsProperties.ContentDescription)?.any { it.startsWith("Open ") && it.endsWith(" section") } == true
        }
        repeat(12) {
            if (compose.onAllNodes(folded).fetchSemanticsNodes().isEmpty()) return
            compose.onAllNodes(folded)[0].performClick()
            compose.waitForIdle()
        }
    }

    private fun step(d: String) {
        val n = compose.onNodeWithContentDescription(d)
        runCatching { n.performScrollTo() }
        n.performClick()
        compose.waitForIdle()
    }

    private fun changes(name: String, by: Float, get: (Item) -> Float) {
        val before = get(find("i"))
        step((if (by > 0) "More " else "Less ") + name)
        until("$name did not change by $by from $before") { kotlin.math.abs(get(find("i")) - before - by) < 0.01f }
    }

    private val theBox = Item("i", ItemKind.Box, 210f, 133f, 123f, 87f)

    private fun sizes() {
        board(listOf(theBox), listOf("i"))
        openPanel()
        changes("width", 1f) { it.w }
        changes("width", 1f) { it.w }
        changes("height", -1f) { it.h }
    }

    @Config(qualifiers = INNER) @Test fun sizeStepsByOneInner() = sizes()
    @Config(qualifiers = COVER) @Test fun sizeStepsByOneCover() = sizes()

    @Config(qualifiers = INNER) @Test fun placeAndAngleStepByOne() {
        // The left edge sits at 149 and the top at 90, whole numbers.
        board(listOf(theBox.copy(x = 210f, w = 122f, y = 133f, h = 86f)), listOf("i"))
        openPanel()
        changes("left", 1f) { it.x - it.w / 2f }
        changes("top", -1f) { it.y - it.h / 2f }
        changes("angle", 1f) { it.rotation }
    }

    @Config(qualifiers = INNER) @Test fun textSizeStepsByOne() {
        board(listOf(Item("i", ItemKind.Text, 210f, 133f, 200f, 40f, text = "Hello", fontSize = 20f)), listOf("i"))
        openPanel()
        changes("text size", 1f) { it.fontSize }
        changes("text size", -1f) { it.fontSize }
        changes("text size", -1f) { it.fontSize }
    }
}

private const val COVER = "w416dp-h657dp-xxhdpi"
private const val INNER = "w816dp-h616dp-xxhdpi"
