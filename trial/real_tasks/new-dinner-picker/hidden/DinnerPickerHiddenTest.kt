package com.emilioeh.dinnerpicker

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextReplacement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w416dp-h657dp-xxhdpi")
class DinnerPickerHiddenTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private val addPattern = Regex("""\b(add|save|enter|plus|ok|submit|insert)\b|\+""", RegexOption.IGNORE_CASE)
    private val pickPattern = Regex("""\b(pick|choose|decide|spin|random|suggest|surprise|roll|dinner|select|go)\b""", RegexOption.IGNORE_CASE)
    private val avoidPickPattern = Regex("""\b(add|clear|delete|remove|reset|edit|cancel|back|save)\b|\+""", RegexOption.IGNORE_CASE)
    private val resultHintPattern = Regex("""\b(tonight|picked|selected|chosen|winner|try|eat|how about|result|suggestion|pick)\b""", RegexOption.IGNORE_CASE)

    private fun nodeLabel(node: SemanticsNode): String {
        val text = node.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }.orEmpty()
        val desc = node.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ").orEmpty()
        return "$text $desc".trim()
    }

    private fun isEditable(node: SemanticsNode): Boolean =
        node.config.contains(SemanticsActions.SetText)

    private fun isClickable(node: SemanticsNode): Boolean =
        node.config.contains(SemanticsActions.OnClick)

    private fun nonEditableTexts(): List<String> {
        val matcher = SemanticsMatcher("has text") { it.config.contains(SemanticsProperties.Text) && !isEditable(it) }
        return compose.onAllNodes(matcher, useUnmergedTree = true)
            .fetchSemanticsNodes()
            .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { a -> a.text } }
    }

    private fun findInputNodeIndex(): Int {
        val nodes = compose.onAllNodes(hasSetTextAction(), useUnmergedTree = true).fetchSemanticsNodes()
        assertTrue("Expected a text input field to type dinners into", nodes.isNotEmpty())
        return 0
    }

    private fun findButton(predicate: (String) -> Boolean): Int? {
        val clickable = compose.onAllNodes(
            SemanticsMatcher("clickable non-input") { isClickable(it) && !isEditable(it) },
            useUnmergedTree = false,
        ).fetchSemanticsNodes()
        val idx = clickable.indexOfFirst { predicate(nodeLabel(it)) }
        if (idx >= 0) return idx
        return null
    }

    private fun clickButtonAt(index: Int) {
        compose.onAllNodes(
            SemanticsMatcher("clickable non-input") { isClickable(it) && !isEditable(it) },
            useUnmergedTree = false,
        )[index].performClick()
        compose.waitForIdle()
    }

    private fun submitDinner(value: String) {
        val inputIdx = findInputNodeIndex()
        val input = compose.onAllNodes(hasSetTextAction(), useUnmergedTree = true)[inputIdx]
        input.performTextReplacement(value)
        compose.waitForIdle()

        val addIdx = findButton { addPattern.containsMatchIn(it) }
        if (addIdx != null) {
            clickButtonAt(addIdx)
        } else {
            runCatching { input.performImeAction() }
            compose.waitForIdle()
        }

        // If text is still un-added after trying Add button or IME, try the other once.
        val trimmed = value.trim()
        if (trimmed.isNotEmpty() && nonEditableTexts().none { it.contains(trimmed, ignoreCase = true) }) {
            runCatching { input.performImeAction() }
            compose.waitForIdle()
        }
    }

    private fun findPickButtonIndex(): Int {
        val matched = findButton { label -> pickPattern.containsMatchIn(label) && !avoidPickPattern.containsMatchIn(label) }
        if (matched != null) return matched
        val clickable = compose.onAllNodes(
            SemanticsMatcher("clickable non-input") { isClickable(it) && !isEditable(it) },
            useUnmergedTree = false,
        ).fetchSemanticsNodes()
        val fallback = clickable.indexOfFirst { node ->
            val label = nodeLabel(node)
            val isRoleButton = node.config.getOrNull(SemanticsProperties.Role) == Role.Button
            isRoleButton && label.isNotBlank() && !avoidPickPattern.containsMatchIn(label)
        }
        assertTrue("Expected a button to pick a dinner", fallback >= 0)
        return fallback
    }

    private fun countOccurrences(dinners: List<String>): Map<String, Int> {
        val texts = nonEditableTexts()
        return dinners.associateWith { d ->
            val pat = Regex("""\b${Regex.escape(d)}\b""", RegexOption.IGNORE_CASE)
            texts.count { pat.containsMatchIn(it) }
        }
    }

    private fun detectPickedDinner(dinners: List<String>, baselineCounts: Map<String, Int>, prevTexts: List<String>): String? {
        val currentTexts = nonEditableTexts()
        val counts = countOccurrences(dinners)

        // 1. Primary heuristic: dinner shown in a result card/banner/dialog in addition to the list.
        val increased = dinners.filter { (counts[it] ?: 0) > (baselineCounts[it] ?: 0) }
        if (increased.size == 1) return increased.single()

        // 2. If multiple matched (unlikely), prefer nodes containing result-like wording.
        if (increased.size > 1) {
            val hinted = increased.filter { d ->
                currentTexts.any { t -> t.contains(d, ignoreCase = true) && resultHintPattern.containsMatchIn(t) }
            }
            if (hinted.size == 1) return hinted.single()
        }

        // 3. Selected semantics state in-place on list row.
        val selectedNodes = compose.onAllNodes(
            SemanticsMatcher("selected or picked") {
                it.config.getOrNull(SemanticsProperties.Selected) == true ||
                    resultHintPattern.containsMatchIn(it.config.getOrNull(SemanticsProperties.StateDescription).orEmpty())
            },
            useUnmergedTree = false,
        ).fetchSemanticsNodes()
        val selectedMatches = dinners.filter { d ->
            selectedNodes.any { nodeLabel(it).contains(d, ignoreCase = true) }
        }
        if (selectedMatches.size == 1) return selectedMatches.single()

        // 4. Only one dinner currently visible (e.g., modal result screen hiding the list).
        val visibleNow = dinners.filter { d -> currentTexts.any { it.contains(d, ignoreCase = true) } }
        if (visibleNow.size == 1) return visibleNow.single()

        // 5. Exactly one dinner appears in newly added text compared to previous screen state.
        val addedTexts = currentTexts.toMutableList()
        for (old in prevTexts) addedTexts.remove(old)
        val newlyShown = dinners.filter { d -> addedTexts.any { it.contains(d, ignoreCase = true) } }
        if (newlyShown.size == 1) return newlyShown.single()

        return null
    }

    @Test fun appLaunchesCleanly() {
        compose.waitForIdle()
        findInputNodeIndex()
    }

    @Test fun addingDinnersShowsThemOnScreen() {
        submitDinner("Tacos")
        submitDinner("Pasta")
        val texts = nonEditableTexts()
        assertTrue("Expected Tacos to appear on screen; saw $texts", texts.any { it.contains("Tacos", ignoreCase = true) })
        assertTrue("Expected Pasta to appear on screen; saw $texts", texts.any { it.contains("Pasta", ignoreCase = true) })
    }

    @Test fun blankInputIsIgnored() {
        submitDinner("Tacos")
        val blanksBefore = nonEditableTexts().count { it.isBlank() }
        val baseline = countOccurrences(listOf("Tacos"))["Tacos"] ?: 0
        submitDinner("   ")
        val texts = nonEditableTexts()
        assertTrue("Expected Tacos to remain on screen after blank input", texts.any { it.contains("Tacos", ignoreCase = true) })
        assertEquals("Blank input should not add an empty dinner", blanksBefore, texts.count { it.isBlank() })
        val pickIdx = findPickButtonIndex()
        clickButtonAt(pickIdx)
        val firstCount = countOccurrences(listOf("Tacos"))["Tacos"] ?: 0
        if (firstCount > baseline) {
            repeat(5) {
                clickButtonAt(pickIdx)
                val countNow = countOccurrences(listOf("Tacos"))["Tacos"] ?: 0
                assertTrue("Blank input should not produce an empty pick (expected Tacos count > $baseline, got $countNow)", countNow > baseline)
            }
        }
    }

    @Test fun pickingWithOneDinnerWorks() {
        submitDinner("Ramen")
        val baseline = countOccurrences(listOf("Ramen"))
        val pickIdx = findPickButtonIndex()
        val prev = nonEditableTexts()
        clickButtonAt(pickIdx)
        val chosen = detectPickedDinner(listOf("Ramen"), baseline, prev)
        assertEquals("Ramen", chosen)
    }

    @Test fun pickingWithTwoDinnersNeverRepeatsBackToBack() {
        val dinners = listOf("Tacos", "Pasta")
        dinners.forEach { submitDinner(it) }
        val baseline = countOccurrences(dinners)
        val pickIdx = findPickButtonIndex()
        var last: String? = null
        val seen = mutableSetOf<String>()
        repeat(10) { step ->
            val prev = nonEditableTexts()
            clickButtonAt(pickIdx)
            val chosen = detectPickedDinner(dinners, baseline, prev)
            assertNotNull("Could not detect picked dinner on step ${step + 1}; texts=${nonEditableTexts()}", chosen)
            if (last != null) {
                assertNotEquals("Picked $chosen twice in a row on step ${step + 1}", last, chosen)
            }
            last = chosen
            seen += chosen!!
        }
        assertEquals(dinners.toSet(), seen)
    }

    @Test fun pickingWithThreeDinnersNeverRepeatsBackToBack() {
        val dinners = listOf("Tacos", "Pasta", "Ramen")
        dinners.forEach { submitDinner(it) }
        val baseline = countOccurrences(dinners)
        val pickIdx = findPickButtonIndex()
        var last: String? = null
        val seen = mutableSetOf<String>()
        repeat(15) { step ->
            val prev = nonEditableTexts()
            clickButtonAt(pickIdx)
            val chosen = detectPickedDinner(dinners, baseline, prev)
            assertNotNull("Could not detect picked dinner on step ${step + 1}; texts=${nonEditableTexts()}", chosen)
            if (last != null) {
                assertNotEquals("Picked $chosen twice in a row on step ${step + 1}", last, chosen)
            }
            last = chosen
            seen += chosen!!
        }
        assertTrue("Expected at least 2 distinct dinners picked, saw $seen", seen.size >= 2)
    }
}
