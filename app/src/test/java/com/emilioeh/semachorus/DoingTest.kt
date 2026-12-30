package com.emilioeh.semachorus

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.emilioeh.semachorus.ai.*
import com.emilioeh.semachorus.talk.*
import com.emilioeh.semachorus.ui.*
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What you see while Sema answers. In build 113 the words never grew on the screen, and no test looked. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class)
class DoingTest {
    @get:Rule val rule = createComposeRule()

    private class Slow(val answer: CompletableDeferred<Reply> = CompletableDeferred()) : Brain {
        override suspend fun reply(said: Msg, world: World): Reply = answer.await()
        override suspend fun nextQuestion(job: Job, world: World): Question? = awaitCancellation()
        override suspend fun name(job: Job, world: World): String? = null
        override suspend fun plan(job: Job, world: World): Plan = awaitCancellation()
        override fun work(step: Step, job: Job, world: World): Flow<Work> = flow { emit(Work.Line("Changed 2 files")); awaitCancellation() }
    }
    private val old = Msg(1, true, "just watched a squirrel steal an entire bagel", System.currentTimeMillis())
    private val before = World(welcomed = true, nextId = 3, chat = listOf(old, Msg(2, false, "That squirrel has a better breakfast plan than I do.", System.currentTimeMillis(), took = "2.2 seconds: 2.0 writing, 0.2 checking. B wrote it.",
        did = listOf(Did(What.READ, ms = 180), Did(What.WRITE, end = "Not sent: I had said that before", thought = "Squirrels, huh?", ms = 700), Did(What.READ, ms = 90), Did(What.WRITE, ms = 1100), Did(What.CHECK, end = "Nothing wrong with it, 97% sure", ms = 200)))))
    private fun open(brain: Brain, size: String = "w416dp-h657dp-port-xhdpi", world: World = before): ChorusModel {
        RuntimeEnvironment.setQualifiers("+$size")
        val model = ChorusModel(ApplicationProvider.getApplicationContext(), brain, world, null, StillVoice(ModelState.Ready))
        rule.setContent { CompositionLocalProvider(LocalMotion provides false) { App(model) } }
        rule.waitForIdle(); return model
    }
    private fun picture(name: String) = rule.onRoot().captureRoboImage("build/pictures/$name.png")
    private fun sees(text: String) = rule.waitUntil(5000) { rule.onAllNodes(hasText(text, substring = true) or hasContentDescription(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }
    private fun not(text: String) = rule.onAllNodes(hasText(text, substring = true) or hasContentDescription(text, substring = true)).assertCountEquals(0)

    @Test fun `the words grow while they are written, and the answer takes their place`() {
        val brain = Slow(); val model = open(brain)
        model.director.say("Can squirrels swim?"); rule.waitForIdle()
        sees("Sema is busy: " + Waits.line(emptyList(), model.world.value.chat.last())); not("Sema is answering"); picture("cover-70-waiting")
        model.doing.value = listOf(Did(What.READ, ms = 200), Did(What.WRITE)); model.saying.value = "They can, and"; rule.waitForIdle()
        rule.onNodeWithTag("saying").assertTextEquals("They can, and"); picture("cover-71-words-grow")
        model.saying.value = "They can, and they look very smug about it."; rule.waitForIdle()
        rule.onNodeWithTag("saying").assertTextEquals("They can, and they look very smug about it.")
        brain.answer.complete(Reply("They can, and they look very smug about it.", took = "2.0 seconds: 1.8 writing, 0.2 checking. B wrote it.", did = listOf(Did(What.READ, ms = 200), Did(What.WRITE, ms = 1800)))); rule.waitForIdle()
        rule.onNodeWithTag("saying").assertDoesNotExist(); sees("Sema: They can, and they look very smug about it."); sees("2.0 seconds. See how")
    }

    @Test fun `the exact step stands under the pearl, and a tap shows all of them`() {
        val model = open(Slow())
        model.director.say("what is the newest fold?"); model.doing.value = listOf(Did(What.READ, ms = 200), Did(What.SEARCH, "newest Galaxy Z Fold")); model.lookingUp.value = "newest Galaxy Z Fold"; rule.waitForIdle()
        rule.onNodeWithContentDescription("Sema's pearl").assert(SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.StateDescription, "Searching “newest Galaxy Z Fold”")); picture("cover-72-step-under-the-pearl")
        rule.onNodeWithContentDescription("Sema's pearl").performClick(); sees("What I'm doing"); sees("Read your message"); sees("0.2 s")
        rule.onNodeWithText("Close").performClick(); rule.waitForIdle(); not("What I'm doing")
    }

    @Test fun `an old answer keeps its steps, with what Sema almost said`() {
        open(Slow()); rule.onNodeWithText("2.2 seconds. See how").performClick()
        for (t in listOf("How I got there", "just watched a squirrel", "Not sent: I had said that before", "What I almost said", "Squirrels, huh?", "97% sure")) sees(t)
        rule.onNode(isDialog()).captureRoboImage("build/pictures/cover-73-steps-of-an-answer.png")
    }

    @Test fun `at rest, the pearl opens the last answer`() {
        open(Slow(), "w880dp-h664dp-land-xhdpi"); rule.onNodeWithContentDescription("Sema's pearl").performClick(); sees("How I got there"); sees("Squirrels, huh?")
    }

    @Test fun `a job shows its step there too`() {
        val job = Job(5, "habit", "Bigger bars", ask = "bigger bars", phase = Phase.WORKING, steps = listOf(Step(6, "Bars", "Make the bars bigger", group = 1), Step(7, "Check", "Open it and press every button", group = 2)))
        val model = open(Slow(), world = SampleWorld.make(System.currentTimeMillis()).let { w -> w.copy(chat = w.chat + before.chat.map { it.copy(id = it.id + 900) }, nextId = 950, jobs = w.jobs.map { it.copy(phase = Phase.DONE) } + job) })
        rule.waitUntil(5000) { model.world.value.jobs.last().steps[0].log.isNotEmpty() }; rule.waitForIdle()
        rule.onNodeWithContentDescription("Sema's pearl").assert(SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.StateDescription, "Changed 2 files")).performClick()
        for (t in listOf("What I'm working on", "Bigger bars", "Make the bars bigger", "Changed 2 files", "Comes next")) sees(t)
        rule.onNode(isDialog()).captureRoboImage("build/pictures/cover-74-steps-of-a-job.png")
    }
}
