package com.emilioeh.cudo

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import com.emilioeh.cudo.edit.BoardEditor
import com.emilioeh.cudo.edit.TextHeight
import com.emilioeh.cudo.model.Board
import com.emilioeh.cudo.model.Camera
import com.emilioeh.cudo.model.Item
import com.emilioeh.cudo.model.ItemKind
import com.emilioeh.cudo.model.Palette
import com.emilioeh.cudo.ui.BoardScreen
import com.emilioeh.cudo.ui.CudoTheme
import com.emilioeh.cudo.ui.ToolDock
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.abs

private const val OUT = "build/outputs/roborazzi"

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class CudoDoubleLineHiddenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val now = 1_765_800_000_000L

    private fun makeEditor() = BoardEditor(
        listOf(Item("s1", ItemKind.Sticky, 0f, 0f, 120f, 100f, color = Palette.YELLOW, text = "Note")),
        mutableStateOf(Camera(0f, 0f, 1f)),
        TextHeight { 24f },
    ).apply { viewport(1000f, 2000f, 2f) }

    private fun colorDist(a: Int, b: Int): Int =
        abs(Color.red(a) - Color.red(b)) + abs(Color.green(a) - Color.green(b)) + abs(Color.blue(a) - Color.blue(b))

    private fun countDividerRuns(bmp: Bitmap, xStart: Int, xEnd: Int, yCenter: Int): Int {
        val lo = xStart.coerceIn(0, bmp.width - 1)
        val hi = xEnd.coerceIn(lo, bmp.width - 1)
        // Dock background is the most common pixel color along the scan row.
        val counts = HashMap<Int, Int>()
        for (x in lo..hi) {
            val px = bmp.getPixel(x, yCenter.coerceIn(0, bmp.height - 1))
            counts[px] = (counts[px] ?: 0) + 1
        }
        val bg = counts.maxByOrNull { it.value }!!.key
        var runs = 0
        var inside = false
        for (x in lo..hi) {
            val px = bmp.getPixel(x, yCenter.coerceIn(0, bmp.height - 1))
            val isLine = colorDist(px, bg) > 18
            if (isLine && !inside) {
                runs++
                inside = true
            } else if (!isLine) {
                inside = false
            }
        }
        return runs
    }

    @Test @Config(qualifiers = "w416dp-h657dp-xxhdpi") fun singleDividerBetweenModeAndUndo() {
        val editor = makeEditor()
        compose.setContent {
            CudoTheme(dark = false) {
                ToolDock(editor)
            }
        }
        compose.waitForIdle()
        val path = "$OUT/cudo-double-line-dock.png"
        compose.onRoot().captureRoboImage(path)
        val bmp = BitmapFactory.decodeFile(path)!!
        val density = Density(compose.activity.resources.displayMetrics.density)
        val modeNode = compose.onNodeWithContentDescription("Mode:", substring = true)
        val undoNode = compose.onNodeWithContentDescription("Undo")
        val modeBounds = modeNode.getUnclippedBoundsInRoot()
        val undoBounds = undoNode.getUnclippedBoundsInRoot()
        val xStart = with(density) { modeBounds.right.roundToPx() } + 2
        val xEnd = with(density) { undoBounds.left.roundToPx() } - 2
        val yCenter = with(density) { ((modeBounds.top + modeBounds.bottom) / 2).roundToPx() }
        val runs = countDividerRuns(bmp, xStart, xEnd, yCenter)
        assertEquals("Expected exactly 1 divider line between Mode and Undo, found $runs", 1, runs)
    }

    @Test @Config(qualifiers = "w711dp-h942dp-xxhdpi") fun modeUndoRedoStillFunctional() {
        val editor = makeEditor()
        var ed: BoardEditor? = null
        compose.setContent {
            CudoTheme(dark = true) {
                BoardScreen(
                    Board("b1", "Dock test", now, now, colorIndex = 0, camera = Camera(0f, 0f, 1f), items = editor.items),
                    onSaveCamera = {},
                    onSaveItems = {},
                    onRename = {},
                    onBack = {},
                    onEditor = { ed = it },
                )
            }
        }
        compose.waitForIdle()
        captureScreenRoboImage("$OUT/cudo-double-line-inner.png")
        assertTrue(File("$OUT/cudo-double-line-inner.png").length() > 0L)
        compose.onNodeWithContentDescription("Mode:", substring = true).assertExists()
        compose.onNodeWithContentDescription("Undo").assertExists()
        compose.onNodeWithContentDescription("Redo").assertExists()
        compose.runOnUiThread { ed!!.place(ItemKind.Box, 200f, 200f) }
        compose.waitForIdle()
        assertEquals("Expected 2 items after placing a box", 2, ed!!.items.size)
        compose.onNodeWithContentDescription("Undo").performClick()
        compose.waitForIdle()
        assertEquals("Expected Undo button to restore 1 item", 1, ed!!.items.size)
    }

    @Test @Config(qualifiers = "w416dp-h657dp-xxhdpi") fun boardScreenCapturesCoverShot() {
        compose.setContent {
            CudoTheme(dark = true) {
                BoardScreen(
                    Board("b1", "Dock test", now, now, colorIndex = 0, camera = Camera(0f, 0f, 1f), items = makeEditor().items),
                    onSaveCamera = {},
                    onSaveItems = {},
                    onRename = {},
                    onBack = {},
                )
            }
        }
        compose.waitForIdle()
        captureScreenRoboImage("$OUT/cudo-double-line-cover.png")
        assertTrue(File("$OUT/cudo-double-line-cover.png").length() > 0L)
        compose.onNodeWithContentDescription("Mode:", substring = true).assertExists()
    }
}
