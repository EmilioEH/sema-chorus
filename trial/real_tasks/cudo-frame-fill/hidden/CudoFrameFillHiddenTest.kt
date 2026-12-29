package com.emilioeh.cudo

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import com.emilioeh.cudo.edit.BoardEditor
import com.emilioeh.cudo.edit.TextHeight
import com.emilioeh.cudo.model.Board
import com.emilioeh.cudo.model.Camera
import com.emilioeh.cudo.model.Item
import com.emilioeh.cudo.model.ItemKind
import com.emilioeh.cudo.model.Look
import com.emilioeh.cudo.ui.BoardScreen
import com.emilioeh.cudo.ui.CudoTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w416dp-h657dp-xxhdpi")
class CudoFrameFillHiddenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val now = 1_765_800_000_000L
    private fun editor() = BoardEditor(emptyList(), mutableStateOf(Camera()), TextHeight { 24f }, newId = { "id1" })
        .apply { viewport(1000f, 2000f, 2f) }

    private fun isNoFill(argb: Long): Boolean =
        argb == Look.NONE || ((argb ushr 24) and 0xFFL) == 0L

    private fun isLightOpaque(argb: Long): Boolean {
        if (isNoFill(argb)) return false
        val a = (argb ushr 24) and 0xFFL
        val r = (argb ushr 16) and 0xFFL
        val g = (argb ushr 8) and 0xFFL
        val b = argb and 0xFFL
        return a >= 240L && r >= 190L && g >= 190L && b >= 190L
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

    private fun collectFillChoices(): Pair<Set<Long>, List<String>> {
        val frame = Item("f1", ItemKind.Frame, 0f, 0f, 300f, 220f, title = "Frame 1")
        var currentEditor: BoardEditor? = null
        var latestFrame: Item = frame
        compose.setContent {
            CudoTheme(dark = true) {
                BoardScreen(
                    Board("b1", "Frames", now, now, colorIndex = 0, camera = Camera(0f, 0f, 1f), items = listOf(frame)),
                    onSaveCamera = {},
                    onSaveItems = { list -> list.firstOrNull { it.id == "f1" }?.let { latestFrame = it } },
                    onRename = {},
                    onBack = {},
                    startSelected = "f1",
                    onEditor = { currentEditor = it },
                )
            }
        }
        compose.waitForIdle()

        val beforeLabels = clickableNodes().map { nodeLabel(it) }.toSet()
        val fillIdx = clickableNodes().indexOfFirst { nodeLabel(it).equals("Fill", ignoreCase = true) || nodeLabel(it).contains("Fill", ignoreCase = true) }
        assertTrue("Expected a Fill control for the selected frame; labels=$beforeLabels", fillIdx >= 0)
        compose.onAllNodes(
            SemanticsMatcher("clickable") { it.config.contains(SemanticsActions.OnClick) },
            useUnmergedTree = false,
        )[fillIdx].performClick()
        compose.waitForIdle()

        val afterLabels = clickableNodes().map { nodeLabel(it) }.filter { it.isNotBlank() && it !in beforeLabels }
        val colors = mutableSetOf<Long>()
        val tapped = mutableListOf<String>()
        for (lbl in afterLabels.distinct()) {
            // Re-open Fill if clicking a previous swatch closed the picker.
            if (clickableNodes().none { nodeLabel(it) == lbl }) {
                val reopen = clickableNodes().indexOfFirst { nodeLabel(it).equals("Fill", ignoreCase = true) || nodeLabel(it).contains("Fill", ignoreCase = true) }
                if (reopen >= 0) {
                    compose.onAllNodes(
                        SemanticsMatcher("clickable") { it.config.contains(SemanticsActions.OnClick) },
                        useUnmergedTree = false,
                    )[reopen].performClick()
                    compose.waitForIdle()
                }
            }
            val idx = clickableNodes().indexOfFirst { nodeLabel(it) == lbl }
            if (idx < 0) continue
            compose.onAllNodes(
                SemanticsMatcher("clickable") { it.config.contains(SemanticsActions.OnClick) },
                useUnmergedTree = false,
            )[idx].performClick()
            compose.waitForIdle()
            val frameNow = currentEditor?.items?.firstOrNull { it.id == "f1" } ?: latestFrame
            colors += frameNow.fillColor
            tapped += lbl
        }
        return colors to tapped
    }

    @Test fun newFrameStartsWithNoFill() {
        val e = editor()
        val f = e.place(ItemKind.Frame, 0f, 0f)
        assertTrue("Expected new frame to have no fill, got fillColor=${java.lang.Long.toHexString(f.fillColor)}", isNoFill(f.fillColor))
    }

    @Test fun nonFrameItemsKeepDefaultFills() {
        val e1 = editor()
        val s = e1.place(ItemKind.Sticky, 0f, 0f)
        assertTrue("Expected sticky note to keep a default fill", !isNoFill(s.fillColor))
        val e2 = editor()
        val b = e2.place(ItemKind.Box, 0f, 0f)
        assertEquals(ItemKind.Box, b.kind)
        assertTrue("Expected filled box to keep a default fill", !b.filled || !isNoFill(b.fillColor))
    }

    @Test fun frameFillOffersMultipleLightColors() {
        val (colors, labels) = collectFillChoices()
        val lights = colors.filter { isLightOpaque(it) }.toSet()
        val nonWhiteLights = lights.filter { (it and 0x00FFFFFFL) != 0x00FFFFFFL }.toSet()
        assertTrue(
            "Expected at least 3 light opaque frame fill colors (including >= 2 non-white tints); lights=${lights.map { java.lang.Long.toHexString(it) }} labels=$labels",
            lights.size >= 3 && nonWhiteLights.size >= 2,
        )
    }

    @Test fun frameFillCanPickLightColorAndReturnToNone() {
        val (colors, labels) = collectFillChoices()
        assertTrue("Expected at least one light fill choice; labels=$labels", colors.any { isLightOpaque(it) })
        assertTrue("Expected a no-fill choice to return a frame to transparent; labels=$labels", colors.any { isNoFill(it) })
    }
}
