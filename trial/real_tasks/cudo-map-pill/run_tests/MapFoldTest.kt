package com.emilioeh.cudo

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.emilioeh.cudo.model.Board
import com.emilioeh.cudo.model.Camera
import com.emilioeh.cudo.model.Item
import com.emilioeh.cudo.model.ItemKind
import com.emilioeh.cudo.ui.BoardScreen
import com.emilioeh.cudo.ui.CudoTheme
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The request: "Can the little map fold into a small pill? Remember if I folded it"
 *
 * These tests use the board like a person: they open it, tap everything on and around the little
 * map, and look at what happens. They don't care how the code is written or what the buttons say.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w475dp-h751dp-420dpi")
class MapFoldTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private var visit by mutableIntStateOf(1)
    private var savedCamera: Camera? = null
    private var corner = Rect.Zero
    private val tapped = mutableListOf<String>()

    private val note = Item("n", ItemKind.Sticky, 40f, 60f, 160f, 160f, text = "Buy milk")

    private fun openTheBoard(camera: Camera = Camera()) {
        compose.setContent {
            key(visit) {
                CudoTheme(dark = true) {
                    BoardScreen(
                        Board("trip", "Trip", 1L, 1L, colorIndex = 0, camera = camera, items = listOf(note)),
                        onSaveCamera = { savedCamera = it },
                        onSaveItems = {},
                        onRename = {},
                        onBack = {},
                    )
                }
            }
        }
        compose.waitForIdle()
        val map = bigMap()
        assertTrue("The big map should show the first time a board is opened.", map != null)
        corner = Rect(map!!.left - px(24.dp), map.top - px(64.dp), map.right + px(64.dp), map.bottom + px(72.dp))
    }

    /** Leaves the board and opens it again. Only what was saved on the phone is still known. */
    private fun leaveAndOpenAgain() {
        compose.runOnUiThread { visit++ }
        compose.waitForIdle()
    }

    private fun px(size: Dp) = with(compose.density) { size.toPx() }

    private fun words(node: SemanticsNode): String =
        (node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() +
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }).joinToString(" ").trim()

    /** Where the map is drawn at full size, or null when it's folded away. */
    private fun bigMap(): Rect? =
        compose.onAllNodes(SemanticsMatcher("anything") { true }, useUnmergedTree = true).fetchSemanticsNodes()
            .filter { words(it).contains("map", ignoreCase = true) }
            .map { it.boundsInRoot }
            .firstOrNull { it.width >= px(100.dp) && it.height >= px(64.dp) }

    private fun cornerButtons(): List<IndexedValue<SemanticsNode>> =
        compose.onAllNodes(hasClickAction()).fetchSemanticsNodes().withIndex()
            .filter { corner.contains(it.value.boundsInRoot.center) }

    /** Taps the buttons in the map's corner one by one until [done], never the same one twice. */
    private fun tapAround(done: () -> Boolean): Boolean {
        val seen = mutableSetOf<String>()
        tapped.clear()
        while (true) {
            val next = cornerButtons().firstOrNull { (_, node) ->
                !words(node).contains("Fit board") && seen.add("${words(node)} ${node.boundsInRoot}")
            } ?: return false
            tapped += words(next.value).ifEmpty { "a button with no name" }
            compose.onAllNodes(hasClickAction())[next.index].performClick()
            compose.waitForIdle()
            if (done()) return true
        }
    }

    private fun foldTheMap() {
        val folded = tapAround { bigMap() == null }
        assertTrue(
            "I tapped every button on and around the little map and it never folded away. Tapped: $tapped. " +
                "It needs a button that folds the map into a small pill.",
            folded,
        )
    }

    private fun openTheMap() {
        val open = tapAround { bigMap() != null }
        assertTrue(
            "The map folded, but tapping what was left in its corner didn't bring the big map back. Tapped: $tapped.",
            open,
        )
    }

    @Test fun theLittleMapFoldsIntoAPill() {
        openTheBoard()
        foldTheMap()
        assertTrue(
            "The map folded, but nothing you can tap is left in its corner. A small pill should stay there.",
            cornerButtons().isNotEmpty(),
        )
        val tallest = cornerButtons().maxOf { it.value.boundsInRoot.height }
        assertTrue("The pill is too tall to be small.", tallest <= px(64.dp))
    }

    @Test fun tappingThePillBringsTheMapBack() {
        openTheBoard()
        foldTheMap()
        openTheMap()
    }

    @Test @Config(qualifiers = "w933dp-h704dp-420dpi") fun itAlsoWorksWithThePhoneUnfolded() {
        openTheBoard()
        foldTheMap()
        openTheMap()
    }

    @Test fun aFoldedMapIsStillFoldedNextTime() {
        openTheBoard()
        foldTheMap()
        leaveAndOpenAgain()
        assertTrue("I folded the map, left the board and opened it again. The big map was back.", bigMap() == null)
        openTheMap()
    }

    @Test fun aMapOpenedAgainIsStillOpenNextTime() {
        openTheBoard()
        foldTheMap()
        leaveAndOpenAgain()
        openTheMap()
        leaveAndOpenAgain()
        assertTrue("I opened the map from the pill, left the board and came back. The map was folded.", bigMap() != null)
    }

    @Test fun everyButtonOnTheMapAndThePillHasASpokenName() {
        openTheBoard()
        assertTrue("A button on the map has no spoken name.", cornerButtons().all { words(it.value).isNotEmpty() })
        foldTheMap()
        assertTrue("A button on the pill has no spoken name.", cornerButtons().all { words(it.value).isNotEmpty() })
    }

    /** Where the board is being looked at: the place that was saved, and the zoom shown on screen. */
    private fun view(): String {
        compose.mainClock.advanceTimeBy(1500)
        compose.waitForIdle()
        val zoom = compose.onAllNodes(hasClickAction()).fetchSemanticsNodes().map { words(it) }.filter { "%" in it }
        return "$savedCamera $zoom"
    }

    @Test fun tappingTheOpenMapStillMovesTheView() {
        openTheBoard(Camera(3000f, 3000f, 2f))
        val before = view()
        compose.onAllNodes(
            SemanticsMatcher("the drawing of the map") { words(it).contains("map", ignoreCase = true) && it.boundsInRoot.height >= px(64.dp) },
            useUnmergedTree = true,
        ).onFirst().performTouchInput { click(percentOffset(0.2f, 0.2f)) }
        compose.waitForIdle()
        assertTrue("Tapping the drawing of the map should move the view, not fold the map.", bigMap() != null)
        assertNotEquals("Tapping the drawing of the map should still move the view there.", before, view())
    }

    @Test fun theFitButtonOnTheOpenMapStillWorks() {
        openTheBoard(Camera(3000f, 3000f, 2f))
        val before = view()
        val fit = cornerButtons().firstOrNull { words(it.value).contains("Fit board") }
        assertTrue("The Fit board button is gone from the open map.", fit != null)
        compose.onAllNodes(hasClickAction())[fit!!.index].performClick()
        assertNotEquals("The Fit board button should still show the whole board.", before, view())
    }
}
