package com.emilioeh.voicenotes

import android.Manifest
import android.content.Intent
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.emilioeh.voicenotes.data.OutputType
import com.emilioeh.voicenotes.data.Recording
import com.emilioeh.voicenotes.ui.AppViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
class VoxUndoMessageHiddenTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val app get() = ApplicationProvider.getApplicationContext<VoiceNotesApp>()

    @Before fun setUp() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.RECORD_AUDIO)
        compose.mainClock.autoAdvance = false
    }

    private fun seed(core: VoiceNotesApp): Recording {
        core.store.recordings.value.forEach { core.store.delete(it.id) }
        val rec = core.store.create("Undo test", "recorded", "wav", titleBy = Recording.TITLE_AI)
        core.store.saveOutput(
            rec.id, OutputType.TODOS,
            "- [ ] First task (who: Ana)\n- [ ] Second task (who: Ana)\n",
        )
        return core.store.get(rec.id)!!
    }

    @Test fun secondFastUndoActionReplacesFirstMessage() {
        ActivityScenario.launch<MainActivity>(Intent(app, MainActivity::class.java)).use { s ->
            compose.mainClock.advanceTimeBy(500)
            s.onActivity { a ->
                val vm = ViewModelProvider(a)[AppViewModel::class.java]
                val rec = seed(vm.core)
                vm.scheduleTodo(rec.id, "k1", 100L, "First undo message")
                vm.scheduleTodo(rec.id, "k2", 101L, "Second undo message")
            }
            compose.mainClock.advanceTimeBy(500)
            assertTrue(
                "Expected 'Second undo message' to be showing after two fast actions",
                compose.onAllNodesWithText("Second undo message").fetchSemanticsNodes().isNotEmpty(),
            )
            assertTrue(
                "Expected 'First undo message' to be replaced",
                compose.onAllNodesWithText("First undo message").fetchSemanticsNodes().isEmpty(),
            )
        }
    }

    @Test fun tappingUndoRevertsSecondActionNotFirst() {
        lateinit var vm: AppViewModel
        lateinit var recId: String
        ActivityScenario.launch<MainActivity>(Intent(app, MainActivity::class.java)).use { s ->
            compose.mainClock.advanceTimeBy(500)
            s.onActivity { a ->
                vm = ViewModelProvider(a)[AppViewModel::class.java]
                val rec = seed(vm.core)
                recId = rec.id
                vm.scheduleTodo(rec.id, "k1", 100L, "First undo message")
                vm.scheduleTodo(rec.id, "k2", 101L, "Second undo message")
            }
            compose.mainClock.advanceTimeBy(500)
            assertTrue(compose.onAllNodesWithText("Second undo message").fetchSemanticsNodes().isNotEmpty())
            compose.onNodeWithText("Undo").performClick()
            compose.mainClock.advanceTimeBy(400)
            val schedules = vm.core.store.schedules(recId)
            assertEquals("Expected first scheduled item k1 to remain set", 100L, schedules["k1"])
            assertNull("Expected second scheduled item k2 to be undone", schedules["k2"])
        }
    }

    @Test fun singleUndoActionStillWorks() {
        lateinit var vm: AppViewModel
        lateinit var recId: String
        ActivityScenario.launch<MainActivity>(Intent(app, MainActivity::class.java)).use { s ->
            compose.mainClock.advanceTimeBy(500)
            s.onActivity { a ->
                vm = ViewModelProvider(a)[AppViewModel::class.java]
                val rec = seed(vm.core)
                recId = rec.id
                vm.tickTodo(rec.id, "k1", true)
            }
            compose.mainClock.advanceTimeBy(500)
            assertTrue(compose.onAllNodesWithText("Marked done").fetchSemanticsNodes().isNotEmpty())
            compose.onNodeWithText("Undo").performClick()
            compose.mainClock.advanceTimeBy(400)
            assertTrue("Expected k1 to be unticked after Undo", "k1" !in vm.core.store.ticks(recId))
        }
    }
}
