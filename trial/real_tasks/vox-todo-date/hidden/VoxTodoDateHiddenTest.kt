package com.emilioeh.voicenotes

import android.Manifest
import android.content.DialogInterface
import android.content.Intent
import android.os.Looper
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.emilioeh.voicenotes.data.OutputType
import com.emilioeh.voicenotes.data.Recording
import com.emilioeh.voicenotes.data.Segment
import com.emilioeh.voicenotes.ui.AppViewModel
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w480dp-h758dp-notnight")
class VoxTodoDateHiddenTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val app get() = ApplicationProvider.getApplicationContext<VoiceNotesApp>()

    private val schedulePattern = Regex("""\b(schedule|date|calendar|due|day|when|plan|pick|set|unscheduled|no date|add date)\b""", RegexOption.IGNORE_CASE)
    private val avoidPattern = Regex("""\b(switch|notes|to-dos|show done|hide done|all|record|settings|source|jump|play|more|delete)\b""", RegexOption.IGNORE_CASE)
    private val confirmPattern = Regex("""^\s*(ok|save|set|schedule|done|confirm|apply)\s*$""", RegexOption.IGNORE_CASE)
    private val navExcludePattern = Regex("""\b(tab-today|switch-|library)\b""", RegexOption.IGNORE_CASE)

    @Before fun setUp() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.RECORD_AUDIO)
        compose.mainClock.autoAdvance = false
    }

    private fun seed(a: VoiceNotesApp) {
        a.store.recordings.value.forEach { a.store.delete(it.id) }
        val rec = a.store.create("Planning call", "recorded", "wav", titleBy = Recording.TITLE_AI)
        a.store.save(rec.copy(durationMs = 30_000L))
        a.store.saveTranscript(rec.id, listOf(Segment(0, 5_000, "Let's review budget draft.", 0)), model = "seeded", language = "en")
        a.store.saveSpeakerNames(rec.id, mapOf(0 to "Ana"))
        a.store.saveOutput(
            rec.id, OutputType.TODOS,
            "- [ ] Send beta build (who: Ana; by: tomorrow)\n" +
                "- [ ] Review budget draft (who: Ana)\n",
        )
    }

    private fun textOf(n: SemanticsNode): String =
        n.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }.orEmpty()

    private fun tagOf(n: SemanticsNode): String =
        n.config.getOrNull(SemanticsProperties.TestTag).orEmpty()

    private fun labelOf(n: SemanticsNode): String {
        val text = textOf(n)
        val desc = n.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ").orEmpty()
        val tag = tagOf(n)
        return "$text $desc $tag".trim()
    }

    private fun isNavNode(n: SemanticsNode): Boolean {
        val tag = tagOf(n)
        val label = labelOf(n)
        return tag == "tab-today" || navExcludePattern.containsMatchIn(tag) || navExcludePattern.containsMatchIn(label)
    }

    private fun clickableNodes(): List<SemanticsNode> = compose.onAllNodes(
        SemanticsMatcher("clickable") { it.config.contains(SemanticsActions.OnClick) },
        useUnmergedTree = false,
    ).fetchSemanticsNodes()

    private fun clickAt(index: Int) {
        compose.onAllNodes(
            SemanticsMatcher("clickable") { it.config.contains(SemanticsActions.OnClick) },
            useUnmergedTree = false,
        )[index].performClick()
    }

    private fun waitForTodos() {
        compose.mainClock.advanceTimeBy(800)
        compose.onNodeWithTag("switch-todos").performClick()
        repeat(60) {
            if (compose.onAllNodesWithText("Review budget draft", substring = true).fetchSemanticsNodes().isNotEmpty()) return
            Thread.sleep(40)
            compose.mainClock.advanceTimeBy(100)
        }
        compose.mainClock.advanceTimeBy(500)
    }

    private fun isPickerOpen(): Boolean {
        if (ShadowDialog.getLatestDialog()?.isShowing == true) return true
        val nodes = clickableNodes()
        if (nodes.any { n ->
                if (isNavNode(n)) return@any false
                val lbl = labelOf(n)
                lbl.contains("Tomorrow", ignoreCase = true) || lbl.contains("Today", ignoreCase = true)
            }) return true
        if (nodes.any { n ->
                if (isNavNode(n)) return@any false
                val t = textOf(n).trim()
                confirmPattern.matches(t) || t.equals("Cancel", ignoreCase = true)
            }) return true
        return false
    }

    private fun openDatePicker(): Boolean {
        val clickable = clickableNodes()
        val idx = clickable.indexOfFirst {
            val l = labelOf(it)
            schedulePattern.containsMatchIn(l) && !avoidPattern.containsMatchIn(l) && !isNavNode(it)
        }
        if (idx >= 0) {
            clickAt(idx)
            repeat(25) {
                compose.mainClock.advanceTimeBy(150)
                shadowOf(Looper.getMainLooper()).idle()
                if (isPickerOpen()) return true
            }
        }
        return false
    }

    private fun pickToday(): Boolean {
        val today = LocalDate.now()
        // Case 1: Android framework DatePickerDialog.
        val dialog = ShadowDialog.getLatestDialog()
        if (dialog is android.app.DatePickerDialog && dialog.isShowing) {
            dialog.updateDate(today.year, today.monthValue - 1, today.dayOfMonth)
            dialog.getButton(DialogInterface.BUTTON_POSITIVE)?.performClick()
            shadowOf(Looper.getMainLooper()).idle()
            repeat(25) {
                compose.mainClock.advanceTimeBy(150)
                Thread.sleep(20)
            }
            return true
        }

        // Case 2: Compose quick-pick sheet OR Material 3 / custom DatePickerDialog.
        var acted = false
        var todayIdx = -1
        var dayIdx = -1
        val dayStr = today.dayOfMonth.toString()
        repeat(20) {
            shadowOf(Looper.getMainLooper()).idle()
            val nodes = clickableNodes()
            todayIdx = nodes.indexOfFirst { n ->
                !isNavNode(n) && labelOf(n).contains("Today", ignoreCase = true)
            }
            if (todayIdx >= 0) return@repeat
            dayIdx = nodes.indexOfFirst { n ->
                !isNavNode(n) && textOf(n).trim() == dayStr
            }
            if (dayIdx >= 0) return@repeat
            compose.mainClock.advanceTimeBy(150)
            Thread.sleep(20)
        }
        if (todayIdx >= 0) {
            clickAt(todayIdx)
            acted = true
            repeat(20) {
                compose.mainClock.advanceTimeBy(150)
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(20)
            }
        } else if (dayIdx >= 0) {
            clickAt(dayIdx)
            acted = true
            repeat(20) {
                compose.mainClock.advanceTimeBy(150)
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(20)
            }
        }

        // If a confirm button (OK/Save/Set/Schedule/Done/Confirm/Apply) is visible, click it.
        // Match only visible text (not icon-only contentDescription="Schedule" on todo rows).
        var confirmIdx = -1
        repeat(5) {
            shadowOf(Looper.getMainLooper()).idle()
            confirmIdx = clickableNodes().indexOfFirst { n ->
                if (isNavNode(n) || tagOf(n) == "schedule") return@indexOfFirst false
                val t = textOf(n).trim()
                if (t.isEmpty() || Regex("""(show|hide|marked)\s+done""", RegexOption.IGNORE_CASE).containsMatchIn(t)) {
                    return@indexOfFirst false
                }
                confirmPattern.matches(t)
            }
            if (confirmIdx >= 0) return@repeat
            compose.mainClock.advanceTimeBy(100)
        }
        if (confirmIdx >= 0) {
            clickAt(confirmIdx)
            acted = true
            repeat(25) {
                compose.mainClock.advanceTimeBy(150)
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(20)
            }
        }
        return acted
    }

    private fun isUnderToday(todoText: String): Boolean {
        val all = compose.onAllNodes(
            SemanticsMatcher("has text") { it.config.contains(SemanticsProperties.Text) },
            useUnmergedTree = true,
        ).fetchSemanticsNodes()
        val todayNode = all.firstOrNull { n ->
            tagOf(n) != "tab-today" &&
                n.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text.equals("Today", ignoreCase = true) }
        } ?: return false
        val soonNode = all.firstOrNull { n ->
            n.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text.equals("Next 7 days", ignoreCase = true) }
        }
        val itemNode = all.firstOrNull { n ->
            n.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text.contains(todoText, ignoreCase = true) }
        } ?: return false
        val topOk = itemNode.boundsInRoot.top >= todayNode.boundsInRoot.top
        val bottomOk = soonNode == null || itemNode.boundsInRoot.top < soonNode.boundsInRoot.top
        return topOk && bottomOk
    }

    @Test fun undatedTodoHasWayToSetDate() {
        ActivityScenario.launch<MainActivity>(Intent(app, MainActivity::class.java)).use { s ->
            compose.mainClock.advanceTimeBy(500)
            s.onActivity { a -> seed(ViewModelProvider(a)[AppViewModel::class.java].core) }
            waitForTodos()
            assertTrue("Expected a control on undated to-do to open date choices", openDatePicker())
        }
    }

    @Test fun settingDateToTodayMovesTodoToTodayGroup() {
        ActivityScenario.launch<MainActivity>(Intent(app, MainActivity::class.java)).use { s ->
            compose.mainClock.advanceTimeBy(500)
            s.onActivity { a -> seed(ViewModelProvider(a)[AppViewModel::class.java].core) }
            waitForTodos()
            assertTrue("Expected date picker control", openDatePicker())
            assertTrue("Expected a Today option in date picker", pickToday())
            assertTrue("Expected 'Review budget draft' under Today group", isUnderToday("Review budget draft"))
        }
    }

    @Test fun setDatePersistsAfterRelaunch() {
        ActivityScenario.launch<MainActivity>(Intent(app, MainActivity::class.java)).use { s ->
            compose.mainClock.advanceTimeBy(500)
            s.onActivity { a -> seed(ViewModelProvider(a)[AppViewModel::class.java].core) }
            waitForTodos()
            assertTrue("Expected date picker control", openDatePicker())
            assertTrue("Expected a Today option in date picker", pickToday())
            assertTrue("Expected 'Review budget draft' under Today before relaunch", isUnderToday("Review budget draft"))
        }
        ActivityScenario.launch<MainActivity>(Intent(app, MainActivity::class.java)).use {
            waitForTodos()
            assertTrue("Expected 'Review budget draft' to stay under Today after relaunch", isUnderToday("Review budget draft"))
        }
    }

    @Test fun alreadyDatedTodoStillInNext7Days() {
        ActivityScenario.launch<MainActivity>(Intent(app, MainActivity::class.java)).use { s ->
            compose.mainClock.advanceTimeBy(500)
            s.onActivity { a -> seed(ViewModelProvider(a)[AppViewModel::class.java].core) }
            waitForTodos()
            assertTrue(compose.onAllNodesWithText("Next 7 days").fetchSemanticsNodes().isNotEmpty())
            assertTrue(compose.onAllNodesWithText("Send beta build", substring = true).fetchSemanticsNodes().isNotEmpty())
        }
    }
}
