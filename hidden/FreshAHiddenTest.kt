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
class FreshAHiddenTest {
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

    private val two = listOf(Item("b1", ItemKind.Box, 100f, 120f, 80f, 80f), Item("b2", ItemKind.Box, 220f, 120f, 80f, 80f))
    private fun grouped() = find("b1").group.isNotEmpty() && find("b1").group == find("b2").group

    private fun groupFromMenu() {
        board(two, listOf("b1", "b2"))
        menu()
        assertTrue("Group is not in the menu for picked items", shows("Group"))
        tap("Group")
        until("Group did not put both items in one group") { grouped() }
    }

    @Config(qualifiers = COVER) @Test fun groupFromTheMenuCover() = groupFromMenu()
    @Config(qualifiers = INNER) @Test fun groupFromTheMenuInner() = groupFromMenu()

    @Config(qualifiers = COVER) @Test fun aGroupCanBeTakenApartFromTheMenu() {
        board(two.map { it.copy(group = "g") }, listOf("b1", "b2"))
        menu()
        assertTrue("Ungroup is not in the menu for a picked group", shows("Ungroup"))
        tap("Ungroup")
        until("Ungroup did not let the items go") { saved.all { it.group.isEmpty() } }
    }
}

private const val COVER = "w416dp-h657dp-xxhdpi"
private const val INNER = "w816dp-h616dp-xxhdpi"
