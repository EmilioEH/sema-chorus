package com.emilioeh.voicenotes

import android.Manifest
import android.content.Intent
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w480dp-h758dp-notnight")
class VoxTodoDateHiddenTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val app get() = ApplicationProvider.getApplicationContext<VoiceNotesApp>()

    private val schedulePattern = Regex("""\b(schedule|date|calendar|due|day|when|plan|pick|set)\b""", RegexOption.IGNORE_CASE)
    private val avoidPattern = Regex("""\b(switch|notes|to-dos|show done|hide done|all|record|settings|source|jump|play|more|delete)\b""", RegexOption.IGNORE_CASE)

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

    private fun labelOf(n: SemanticsNode): String {
        val text = n.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }.orEmpty()
        val desc = n.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ").orEmpty()
        val tag = n.config.getOrNull(SemanticsProperties.TestTag).orEmpty()
        return "$text $desc $tag".trim()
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

    private fun openDatePicker(): Boolean {
        val clickable = compose.onAllNodes(
            SemanticsMatcher("clickable") { it.config.contains(SemanticsActions.OnClick) },
            useUnmergedTree = false,
        ).fetchSemanticsNodes()
        val idx = clickable.indexOfFirst {
            val l = labelOf(it)
            schedulePattern.containsMatchIn(l) && !avoidPattern.containsMatchIn(l)
        }
        if (idx >= 0) {
            compose.onAllNodes(
                SemanticsMatcher("clickable") { it.config.contains(SemanticsActions.OnClick) },
                useUnmergedTree = false,
            )[idx].performClick()
            repeat(20) {
                compose.mainClock.advanceTimeBy(150)
                if (compose.onAllNodesWithText("Tomorrow", substring = true).fetchSemanticsNodes().isNotEmpty() ||
                    compose.onAllNodesWithText("Today", substring = true).fetchSemanticsNodes().isNotEmpty()) {
                    return true
                }
            }
        }
        return false
    }

    private fun pickToday(): Boolean {
        val nodes = compose.onAllNodes(
            SemanticsMatcher("Today option") {
                it.config.contains(SemanticsActions.OnClick) &&
                    labelOf(it).contains("Today", ignoreCase = true)
            },
            useUnmergedTree = false,
        ).fetchSemanticsNodes()
        if (nodes.isEmpty()) return false
        compose.onAllNodes(
            SemanticsMatcher("Today option") {
                it.config.contains(SemanticsActions.OnClick) &&
                    labelOf(it).contains("Today", ignoreCase = true)
            },
            useUnmergedTree = false,
        )[0].performClick()
        repeat(25) {
            compose.mainClock.advanceTimeBy(150)
            Thread.sleep(20)
        }
        return true
    }

    private fun isUnderToday(todoText: String): Boolean {
        val all = compose.onAllNodes(
            SemanticsMatcher("has text") { it.config.contains(SemanticsProperties.Text) },
            useUnmergedTree = true,
        ).fetchSemanticsNodes()
        val todayNode = all.firstOrNull { n ->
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
