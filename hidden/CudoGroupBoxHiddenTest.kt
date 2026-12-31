package com.emilioeh.cudo

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.emilioeh.cudo.edit.BoardEditor
import com.emilioeh.cudo.model.Board
import com.emilioeh.cudo.model.Camera
import com.emilioeh.cudo.model.Item
import com.emilioeh.cudo.model.ItemKind
import com.emilioeh.cudo.model.Palette
import com.emilioeh.cudo.ui.BoardCanvas
import com.emilioeh.cudo.ui.BoardScreen
import com.emilioeh.cudo.ui.CudoTheme
import com.emilioeh.cudo.ui.rememberItemPainter
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
class CudoGroupBoxHiddenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val now = 1_765_800_000_000L

    private fun twoItems(group: String) = listOf(
        Item("a", ItemKind.Box, -120f, 0f, 80f, 80f, filled = true, color = Palette.YELLOW, group = group),
        Item("b", ItemKind.Box, 120f, 0f, 80f, 80f, filled = true, color = Palette.YELLOW, group = group),
    )

    private fun isSelectionColor(px: Int): Boolean {
        val r = Color.red(px)
        val g = Color.green(px)
        val b = Color.blue(px)
        return abs(r - 0x5B) < 45 && abs(g - 0x4B) < 45 && abs(b - 0xFF) < 45
    }

    private fun renderCanvasAndAssertThenShot(group: String, canvasPng: String, screenPng: String, check: (Bitmap, Float) -> Unit) {
        val items = twoItems(group)
        var showScreen by androidx.compose.runtime.mutableStateOf(false)
        compose.setContent {
            if (!showScreen) {
                val painter = rememberItemPainter()
                val cam = mutableStateOf(Camera(0f, 0f, 1f))
                val editor = BoardEditor(items, cam, painter).apply {
                    if (group.isNotEmpty()) select("a") else pickAll(listOf("a", "b"))
                }
                CudoTheme(dark = false) {
                    BoardCanvas(editor, painter, Modifier.size(500.dp, 300.dp))
                }
            } else {
                CudoTheme(dark = true) {
                    BoardScreen(
                        Board("b1", "Group test", now, now, colorIndex = 0, camera = Camera(0f, 0f, 1f), items = items),
                        onSaveCamera = {},
                        onSaveItems = {},
                        onRename = {},
                        onBack = {},
                        startSelected = "a",
                    )
                }
            }
        }
        compose.waitForIdle()
        val path = "$OUT/$canvasPng"
        compose.onRoot().captureRoboImage(path)
        val bmp = BitmapFactory.decodeFile(path)
        assertNotNull("Expected rendered PNG at $path", bmp)
        val d = compose.activity.resources.displayMetrics.density
        check(bmp!!, d)

        compose.runOnUiThread { showScreen = true }
        compose.waitForIdle()
        captureScreenRoboImage("$OUT/$screenPng")
        assertTrue(File("$OUT/$screenPng").length() > 0L)
    }

    private fun hasSelectionInRange(bmp: Bitmap, xRange: IntRange, yRange: IntRange): Boolean {
        for (y in yRange) {
            if (y !in 0 until bmp.height) continue
            for (x in xRange) {
                if (x !in 0 until bmp.width) continue
                if (isSelectionColor(bmp.getPixel(x, y))) return true
            }
        }
        return false
    }

    @Test @Config(qualifiers = "w416dp-h657dp-xxhdpi") fun groupedSelectionDrawsOuterGroupBoxAndCoverShot() {
        renderCanvasAndAssertThenShot("g1", "cudo-group-box-canvas-grouped.png", "cudo-group-box-cover.png") { bmp, d ->
            val cx = bmp.width / 2
            val cy = bmp.height / 2
            val topY = (cy - 46f * d).toInt()
            assertTrue(
                "Expected outer group bounding box at top edge between items",
                hasSelectionInRange(bmp, (cx - 10)..(cx + 10), (topY - 12)..(topY + 12)),
            )
        }
    }

    @Test @Config(qualifiers = "w711dp-h942dp-xxhdpi") fun groupedSelectionHidesInnerPerItemBoxesAndInnerShot() {
        renderCanvasAndAssertThenShot("g1", "cudo-group-box-canvas-inner-check.png", "cudo-group-box-inner.png") { bmp, d ->
            val cx = bmp.width / 2
            val cy = bmp.height / 2
            val leftInnerX = (cx - 80f * d).toInt()
            val rightInnerX = (cx + 80f * d).toInt()
            assertFalse(
                "Expected NO per-item selection box on left item's inner facing edge when grouped",
                hasSelectionInRange(bmp, (leftInnerX - 8)..(leftInnerX + 8), (cy - 10)..(cy + 10)),
            )
            assertFalse(
                "Expected NO per-item selection box on right item's inner facing edge when grouped",
                hasSelectionInRange(bmp, (rightInnerX - 8)..(rightInnerX + 8), (cy - 10)..(cy + 10)),
            )
        }
    }

    @Test @Config(qualifiers = "w711dp-h942dp-xxhdpi") fun ungroupedMultiSelectStillDrawsItemOutlines() {
        val items = twoItems("")
        compose.setContent {
            val painter = rememberItemPainter()
            val cam = mutableStateOf(Camera(0f, 0f, 1f))
            val editor = BoardEditor(items, cam, painter).apply {
                pickAll(listOf("a", "b"))
            }
            CudoTheme(dark = false) {
                BoardCanvas(editor, painter, Modifier.size(500.dp, 300.dp))
            }
        }
        compose.waitForIdle()
        val path = "$OUT/cudo-group-box-canvas-ungrouped.png"
        compose.onRoot().captureRoboImage(path)
        val bmp = BitmapFactory.decodeFile(path)!!
        val d = compose.activity.resources.displayMetrics.density
        val cx = bmp.width / 2
        val cy = bmp.height / 2
        val leftInnerX = (cx - 80f * d).toInt()
        assertTrue(
            "Expected ungrouped multi-select to still draw individual item outlines",
            hasSelectionInRange(bmp, (leftInnerX - 8)..(leftInnerX + 8), (cy - 10)..(cy + 10)),
        )
    }
}
