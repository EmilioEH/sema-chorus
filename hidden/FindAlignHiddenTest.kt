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
class FindAlignHiddenTest {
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

    private val shape = Item("s", ItemKind.Box, 0f, 0f, 300f, 260f)
    private val a = Item("a", ItemKind.Box, -70f, -60f, 40f, 30f, group = "g")
    private val b = Item("b", ItemKind.Sticky, 0f, -10f, 60f, 60f, group = "g")

    /** Opens the panel for what's picked, with its folded sections open. */
    private fun panel() {
        if (shows("Align left")) return
        tap("Style, arrange and align")
        val folded = SemanticsMatcher("folded section") { n ->
            n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it.startsWith("Open ") && it.endsWith(" section") }
        }
        repeat(12) {
            if (compose.onAllNodes(folded).fetchSemanticsNodes().isEmpty()) return
            compose.onAllNodes(folded)[0].performScrollTo().performClick()
            compose.waitForIdle()
        }
    }
    private fun align(how: String) {
        panel()
        compose.onNodeWithContentDescription(how).performScrollTo().performClick()
        compose.mainClock.advanceTimeBy(1_500)
        compose.waitForIdle()
    }

    private fun box(vararg ids: String): List<Float> = ids.map { find(it) }.let { l ->
        listOf(l.minOf { it.x - it.w / 2 }, l.minOf { it.y - it.h / 2 }, l.maxOf { it.x + it.w / 2 }, l.maxOf { it.y + it.h / 2 })
    }
    private fun near(x: Float, y: Float) = kotlin.math.abs(x - y) < 2f
    private fun mid(v: List<Float>, i: Int) = (v[i] + v[i + 2]) / 2
    private fun fits(how: String, inner: List<Float>, outer: List<Float>) = when (how) {
        "Align left" -> near(inner[0], outer[0])
        "Align right" -> near(inner[2], outer[2])
        "Align centers" -> near(mid(inner, 0), mid(outer, 0))
        "Align top" -> near(inner[1], outer[1])
        "Align bottom" -> near(inner[3], outer[3])
        else -> near(mid(inner, 1), mid(outer, 1))
    }
    private fun together() = near(find("b").x - find("a").x, 70f) && near(find("b").y - find("a").y, 50f)

    private fun inShape(vararg hows: String) {
        board(listOf(shape, a, b), listOf("s", "a", "b"))
        for (how in hows) {
            align(how)
            until("$how did not line the whole group up in the shape") { fits(how, box("a", "b"), box("s")) }
            assertTrue("$how pulled the group apart: $saved", together())
            assertTrue("$how moved the shape", near(find("s").x, 0f) && near(find("s").y, 0f))
        }
    }

    @Config(qualifiers = INNER) @Test fun groupStaysWholeSideToSide() = inShape("Align left", "Align right", "Align centers")
    @Config(qualifiers = INNER) @Test fun groupStaysWholeUpAndDown() = inShape("Align top", "Align bottom", "Align middles")
    @Config(qualifiers = COVER) @Test fun groupStaysWholeCover() = inShape("Align centers", "Align middles")

    @Config(qualifiers = INNER) @Test fun twoGroupsEachMoveAsOnePiece() {
        val c = Item("c", ItemKind.Box, 60f, 60f, 40f, 40f, group = "h")
        val d = Item("d", ItemKind.Box, 120f, 90f, 40f, 40f, group = "h")
        board(listOf(a, b, c, d), listOf("a", "b", "c", "d"))
        align("Align left")
        until("The groups' left sides do not line up") { near(box("a", "b")[0], box("c", "d")[0]) }
        assertTrue("The first group came apart: $saved", together())
        assertTrue("The second group came apart: $saved", near(find("d").x - find("c").x, 60f))
        assertTrue("A group moved up or down", near(find("a").y, -60f) && near(find("c").y, 60f))
    }

    @Config(qualifiers = INNER) @Test fun aLooseItemStillAlignsByItself() {
        val c = Item("c", ItemKind.Box, 60f, 60f, 40f, 40f)
        val d = Item("d", ItemKind.Box, 110f, 100f, 20f, 20f)
        board(listOf(shape, a, b, c, d), listOf("s", "a", "b", "c", "d"))
        align("Align left")
        until("The loose items do not line up by themselves") { near(box("c")[0], -150f) && near(box("d")[0], -150f) }
        assertTrue("The group does not line up as a whole: $saved", near(box("a", "b")[0], -150f) && together())
    }

    @Config(qualifiers = INNER) @Test fun looseItemsAlignAsBefore() {
        val loose = listOf(shape, a.copy(group = ""), b.copy(group = ""))
        board(loose, listOf("s", "a", "b"))
        align("Align right")
        until("Loose items do not align one by one") { near(box("a")[2], 150f) && near(box("b")[2], 150f) }
    }
}

private const val COVER = "w416dp-h657dp-xxhdpi"
private const val INNER = "w816dp-h616dp-xxhdpi"
