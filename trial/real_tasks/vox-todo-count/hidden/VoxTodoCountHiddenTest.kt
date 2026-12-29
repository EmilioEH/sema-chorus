package com.emilioeh.voicenotes

import android.Manifest
import android.content.Intent
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.emilioeh.voicenotes.data.OutputType
import com.emilioeh.voicenotes.data.Recording
import com.emilioeh.voicenotes.data.Segment
import com.emilioeh.voicenotes.ui.AppViewModel
import org.junit.Assert.assertFalse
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
class VoxTodoCountHiddenTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val app get() = ApplicationProvider.getApplicationContext<VoiceNotesApp>()

    @Before fun setUp() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.RECORD_AUDIO)
        compose.mainClock.autoAdvance = false
    }

    private fun seed(a: VoiceNotesApp) {
        a.store.recordings.value.forEach { a.store.delete(it.id) }
        val rec = a.store.create("Team sync", "recorded", "wav", titleBy = Recording.TITLE_AI)
        a.store.save(rec.copy(durationMs = 30_000L))
        a.store.saveTranscript(
            rec.id,
            listOf(Segment(0, 5_000, "Ana and Ben reviewed tasks.", 0)),
            model = "seeded",
            language = "en",
        )
        a.store.saveSpeakerNames(rec.id, mapOf(0 to "Ana", 1 to "Ben"))
        a.store.saveOutput(
            rec.id, OutputType.TODOS,
            "- [ ] Send deck to client (who: Ana; by: tomorrow)\n" +
                "- [ ] Book conference room (who: Ben; by: tomorrow)\n" +
                "- [ ] Update sprint board (who: Ben)\n",
        )
    }

    private fun visibleTexts(): List<String> = compose.onAllNodes(
        SemanticsMatcher("has text") { it.config.contains(SemanticsProperties.Text) },
        useUnmergedTree = true,
    ).fetchSemanticsNodes().flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { s -> s.text } }

    private fun summaryLine(): String = visibleTexts().firstOrNull {
        Regex("""\b\d+\s+(thing|things|to-do|to-dos|todo|todos|task|tasks|item|items|open|left)\b""", RegexOption.IGNORE_CASE).containsMatchIn(it) &&
            !it.contains("Show done", ignoreCase = true)
    }.orEmpty()

    private fun openTodos(block: () -> Unit) {
        ActivityScenario.launch<MainActivity>(Intent(app, MainActivity::class.java)).use { s ->
            compose.mainClock.advanceTimeBy(500)
            s.onActivity { a -> seed(ViewModelProvider(a)[AppViewModel::class.java].core) }
            compose.mainClock.advanceTimeBy(800)
            compose.onNodeWithTag("switch-todos").performClick()
            repeat(50) {
                if (compose.onAllNodesWithText("Send deck to client", substring = true).fetchSemanticsNodes().isNotEmpty()) return@repeat
                Thread.sleep(40)
                compose.mainClock.advanceTimeBy(100)
            }
            compose.mainClock.advanceTimeBy(500)
            block()
        }
    }

    @Test fun allFilterShowsTotalThree() = openTodos {
        val summary = summaryLine()
        assertTrue("Expected summary to say 3, got '$summary' in ${visibleTexts()}", Regex("""\b3\b""").containsMatchIn(summary))
        val texts = visibleTexts().joinToString("\n")
        assertTrue(texts.contains("Send deck to client"))
        assertTrue(texts.contains("Book conference room"))
        assertTrue(texts.contains("Update sprint board"))
    }

    @Test fun filterToAnaShowsCountOne() = openTodos {
        compose.onNodeWithTag("person-Ana").performClick()
        compose.mainClock.advanceTimeBy(400)
        val summary = summaryLine()
        assertTrue("Expected summary to say 1 for Ana, got '$summary'", Regex("""\b1\b""").containsMatchIn(summary))
        assertFalse("Expected summary not to keep unfiltered total 3, got '$summary'", Regex("""\b3\b""").containsMatchIn(summary))
        val texts = visibleTexts().joinToString("\n")
        assertTrue(texts.contains("Send deck to client"))
        assertFalse(texts.contains("Book conference room"))
    }

    @Test fun filterToBenShowsCountTwo() = openTodos {
        compose.onNodeWithTag("person-Ben").performClick()
        compose.mainClock.advanceTimeBy(400)
        val summary = summaryLine()
        assertTrue("Expected summary to say 2 for Ben, got '$summary'", Regex("""\b2\b""").containsMatchIn(summary))
        assertFalse("Expected summary not to keep unfiltered total 3, got '$summary'", Regex("""\b3\b""").containsMatchIn(summary))
        val texts = visibleTexts().joinToString("\n")
        assertTrue(texts.contains("Book conference room"))
        assertTrue(texts.contains("Update sprint board"))
        assertFalse(texts.contains("Send deck to client"))
    }

    @Test fun backToAllRestoresTotalThree() = openTodos {
        compose.onNodeWithTag("person-Ana").performClick()
        compose.mainClock.advanceTimeBy(300)
        compose.onNodeWithText("All").performClick()
        compose.mainClock.advanceTimeBy(400)
        val summary = summaryLine()
        assertTrue("Expected summary to return to 3, got '$summary'", Regex("""\b3\b""").containsMatchIn(summary))
        assertTrue(compose.onAllNodesWithTag("todos-list").fetchSemanticsNodes().isNotEmpty())
    }
}
