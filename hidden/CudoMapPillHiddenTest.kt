package com.emilioeh.cudo

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.emilioeh.cudo.model.Board
import com.emilioeh.cudo.model.Camera
import com.emilioeh.cudo.model.Item
import com.emilioeh.cudo.model.ItemKind
import com.emilioeh.cudo.model.Palette
import com.emilioeh.cudo.ui.BoardScreen
import com.emilioeh.cudo.ui.CudoTheme
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val OUT = "build/outputs/roborazzi"

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class CudoMapPillHiddenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val now = 1_765_800_000_000L
    private val sampleItems = listOf(
        Item("f1", ItemKind.Frame, -100f, 0f, 180f, 260f, title = "Home"),
        Item("s1", ItemKind.Sticky, -100f, 0f, 120f, 100f, color = Palette.YELLOW, text = "Note"),
        Item("b1", ItemKind.Box, 120f, 40f, 120f, 80f, filled = true, color = Palette.BLUE),
    )

    private val foldPattern = Regex("""\b(hide|fold|collapse|minimi[sz]e|shrink)\b""", RegexOption.IGNORE_CASE)
    private val unfoldPattern = Regex("""^\s*(mini\s*map|minimap|map)(\s*[·•,\-:]?\s*(zoom\s*)?\d+%)?\s*$|\b(show|open|expand|unfold|restore)\b.*\bmap\b|\b(expand|unfold)\b|show\s+map""", RegexOption.IGNORE_CASE)
    private val ignorePattern = Regex("""\b(back|menu|undo|redo|fit|settings|options|helper|layers|add|duplicate|delete|rename|more|style|board|zoom\s+\d+%,\s+tap)\b""", RegexOption.IGNORE_CASE)
    private val unfoldExcludePattern = Regex("""\b(hide|fold|collapse|tap to move|back|menu|undo|redo|fit|settings|options|helper|layers)\b""", RegexOption.IGNORE_CASE)

    @Before fun clearPrefs() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        ctx.getSharedPreferences("cudo_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun nodeLabel(node: SemanticsNode): String {
        val text = node.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }.orEmpty()
        val desc = node.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ").orEmpty()
        return "$text $desc".trim()
    }

    private fun clickableNodes(): List<SemanticsNode> = compose.onAllNodes(
        SemanticsMatcher("clickable") { it.config.contains(SemanticsActions.OnClick) },
        useUnmergedTree = false,
    ).fetchSemanticsNodes()

    private fun findFoldIndex(): Int {
        val nodes = clickableNodes()
        return nodes.indexOfFirst { node ->
            val lbl = nodeLabel(node)
            lbl.isNotBlank() && foldPattern.containsMatchIn(lbl) && !ignorePattern.containsMatchIn(lbl)
        }
    }

    private fun findUnfoldIndex(): Int {
        val nodes = clickableNodes()
        return nodes.indexOfFirst { node ->
            val lbl = nodeLabel(node)
            val text = node.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }.orEmpty()
            val desc = node.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ").orEmpty()
            lbl.isNotBlank() &&
                !unfoldExcludePattern.containsMatchIn(lbl) &&
                (unfoldPattern.containsMatchIn(text) || unfoldPattern.containsMatchIn(desc) || unfoldPattern.containsMatchIn(lbl))
        }
    }

    private fun clickAt(index: Int) {
        compose.onAllNodes(
            SemanticsMatcher("clickable") { it.config.contains(SemanticsActions.OnClick) },
            useUnmergedTree = false,
        )[index].performClick()
        compose.waitForIdle()
    }

    private fun mountBoard(camera: Camera = Camera(0f, 0f, 1f), gen: () -> Int) {
        compose.setContent {
            val g = gen()
            key(g) {
                CudoTheme(dark = true) {
                    BoardScreen(
                        Board("b1", "Test board", now, now, colorIndex = 0, camera = camera, items = sampleItems),
                        onSaveCamera = {},
                        onSaveItems = {},
                        onRename = {},
                        onBack = {},
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    @Test @Config(qualifiers = "w416dp-h657dp-xxhdpi") fun mapHasFoldControl() {
        mountBoard { 0 }
        val idx = findFoldIndex()
        val labels = clickableNodes().map { nodeLabel(it) }.filter { it.isNotBlank() }
        assertTrue("Expected a control to fold/hide the mini map; clickable labels=$labels", idx >= 0)
    }

    @Test @Config(qualifiers = "w416dp-h657dp-xxhdpi") fun tappingFoldShrinksMapToPillAndCapturesCoverShot() {
        mountBoard { 0 }
        val foldIdx = findFoldIndex()
        assertTrue("Expected a fold control on the mini map", foldIdx >= 0)
        captureScreenRoboImage("$OUT/cudo-map-pill-before-cover.png")
        clickAt(foldIdx)
        captureScreenRoboImage("$OUT/cudo-map-pill-after-cover.png")
        val unfoldIdx = findUnfoldIndex()
        val labels = clickableNodes().map { nodeLabel(it) }.filter { it.isNotBlank() }
        assertTrue("Expected a pill/show control after folding the mini map; labels=$labels", unfoldIdx >= 0)
        assertTrue("Expected fold control to disappear when folded", findFoldIndex() < 0)
    }

    @Test @Config(qualifiers = "w711dp-h942dp-xxhdpi") fun tappingPillRestoresMapAndCapturesInnerShot() {
        mountBoard { 0 }
        val foldIdx = findFoldIndex()
        assertTrue("Expected a fold control on the mini map", foldIdx >= 0)
        captureScreenRoboImage("$OUT/cudo-map-pill-before-inner.png")
        clickAt(foldIdx)
        captureScreenRoboImage("$OUT/cudo-map-pill-after-inner.png")
        val unfoldIdx = findUnfoldIndex()
        assertTrue("Expected a pill/show control after folding", unfoldIdx >= 0)
        clickAt(unfoldIdx)
        assertTrue("Expected fold control to return after restoring map", findFoldIndex() >= 0)
    }

    @Test @Config(qualifiers = "w416dp-h657dp-xxhdpi") fun foldedStatePersistsAcrossReopen() {
        var gen by mutableIntStateOf(0)
        mountBoard { gen }
        val foldIdx = findFoldIndex()
        assertTrue("Expected a fold control on the mini map", foldIdx >= 0)
        clickAt(foldIdx)
        assertTrue("Expected folded pill state before reopen", findUnfoldIndex() >= 0)

        // Recreate BoardScreen with fresh remember state, keeping SharedPreferences.
        compose.runOnUiThread { gen++ }
        compose.waitForIdle()
        val stillFolded = findUnfoldIndex() >= 0 && findFoldIndex() < 0
        assertNotNull(if (stillFolded) true else null)

        // Now unfold and confirm reopening remembers unfolded too.
        clickAt(findUnfoldIndex())
        assertTrue("Expected open map after tapping pill", findFoldIndex() >= 0)
        compose.runOnUiThread { gen++ }
        compose.waitForIdle()
        assertTrue("Expected map to stay unfolded after reopen", findFoldIndex() >= 0)
        assertNull(if (findUnfoldIndex() >= 0) true else null)
    }

    @Test @Config(qualifiers = "w416dp-h657dp-xxhdpi") fun fitBoardStillWorks() {
        var savedCam = Camera(5000f, 5000f, 3f)
        compose.setContent {
            CudoTheme(dark = true) {
                BoardScreen(
                    Board("b1", "Test board", now, now, colorIndex = 0, camera = Camera(5000f, 5000f, 3f), items = sampleItems),
                    onSaveCamera = { savedCam = it },
                    onSaveItems = {},
                    onRename = {},
                    onBack = {},
                )
            }
        }
        compose.waitForIdle()
        val zoomBefore = clickableNodes().map { nodeLabel(it) }.firstOrNull { it.contains("300%") }
        assertNotNull("Expected initial 300% zoom readout on mini map", zoomBefore)
        val fitIdx = clickableNodes().indexOfFirst { nodeLabel(it).contains("Fit board", ignoreCase = true) }
        assertTrue("Expected Fit board button on mini map", fitIdx >= 0)
        clickAt(fitIdx)
        compose.mainClock.advanceTimeBy(1500)
        compose.waitForIdle()
        val labelsAfter = clickableNodes().map { nodeLabel(it) }
        val zoomAfterMatch = labelsAfter.firstNotNullOfOrNull { Regex("""(\d+)%""").find(it)?.groupValues?.get(1)?.toIntOrNull() }
        assertTrue(
            "Expected Fit board to zoom out from 300% (savedCam=$savedCam, labels=$labelsAfter)",
            (zoomAfterMatch != null && zoomAfterMatch < 250) || savedCam.zoom < 2.5f || kotlin.math.abs(savedCam.centerX) < 1000f,
        )
    }
}
