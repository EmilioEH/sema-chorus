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
import org.junit.Assert.assertTrue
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
        sees("Sema is busy: Thinking"); rule.onNodeWithTag("dots").assertExists(); not("Sema is answering"); picture("cover-70-waiting")
        model.doing.value = listOf(Did(What.READ, ms = 200), Did(What.WRITE)); model.saying.value = "They can, and"; rule.waitForIdle()
        rule.onNodeWithTag("saying").assertTextEquals("They can, and"); not("Sema is busy"); picture("cover-71-words-grow")
        model.saying.value = "They can, and they look very smug about it."; rule.waitForIdle()
        rule.onNodeWithTag("saying").assertTextEquals("They can, and they look very smug about it.")
        // The words are there, and the check still runs: the dots stay, and the label under the pearl is gone.
        model.doing.value = listOf(Did(What.READ, ms = 200), Did(What.WRITE, ms = 1500), Did(What.CHECK)); rule.waitForIdle(); not("Sema is busy"); picture("cover-72-checking")
        brain.answer.complete(Reply("They can, and they look very smug about it.", took = "2.0 seconds: 1.8 writing, 0.2 checking. B wrote it.", did = listOf(Did(What.READ, ms = 200), Did(What.WRITE, ms = 1800)))); rule.waitForIdle()
        rule.onNodeWithTag("saying").assertDoesNotExist(); sees("Sema: They can, and they look very smug about it."); not("See how it"); not("2.0 seconds"); sees("Copy"); picture("cover-73-under-an-answer")
    }

    @Test fun `the words move in one place only, and a tap on the pearl shows every step`() {
        val model = open(Slow())
        model.director.say("what is the newest fold?"); model.doing.value = listOf(Did(What.READ, ms = 200), Did(What.SEARCH, "newest Galaxy Z Fold")); model.lookingUp.value = "newest Galaxy Z Fold"; rule.waitForIdle()
        rule.onNodeWithContentDescription("Sema's pearl").assert(SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.StateDescription, "Searching “newest Galaxy Z Fold”")); sees("Sema is busy: Searching the web"); picture("cover-74a-label")
        rule.onNodeWithContentDescription("Sema is busy: Searching the web").performClick(); sees("What I'm doing"); sees("Read your message"); sees("0.2 s"); sees("just watched a squirrel"); picture("cover-74-panel-while-it-works")
        // However long it gets, the handle stays above the bar. It once lay behind the tabs, and a tap on it opened the Inbox.
        model.doing.value = List(16) { Did(What.SEARCH, "newest fold $it", ms = 400) }; rule.waitForIdle(); picture("cover-74b-long-panel")
        fun edge(what: String) = rule.onNodeWithContentDescription(what).fetchSemanticsNode().boundsInRoot
        assertTrue("${edge("Close the panel")} and ${edge("Ask Sema or start something")}", edge("Close the panel").bottom <= edge("Ask Sema or start something").top)
        rule.onNodeWithContentDescription("Close the panel").performClick(); rule.waitForIdle(); not("What I'm doing")
    }

    @Test fun `an old answer keeps its steps, with what Sema almost said`() {
        open(Slow()); not("2.2 seconds"); rule.onNodeWithContentDescription("Sema's pearl").performClick(); sees("2.2 seconds")
        for (t in listOf("How I got there", "just watched a squirrel", "Not sent: I had said that before", "What I almost said", "Squirrels, huh?", "97% sure", "Download chat", "Share")) sees(t)
        picture("cover-75-panel-of-an-answer")
    }

    @Test fun `at rest, the pearl opens the last answer`() {
        open(Slow(), "w880dp-h664dp-land-xhdpi"); rule.onNodeWithContentDescription("Sema's pearl").performClick(); sees("How I got there"); sees("Squirrels, huh?")
    }

    @Test fun `a job shows its step there too`() {
        val job = Job(5, "habit", "Bigger bars", ask = "bigger bars", phase = Phase.WORKING, steps = listOf(Step(6, "Bars", "Make the bars bigger", group = 1), Step(7, "Check", "Open it and press every button", group = 2)))
        val model = open(Slow(), world = SampleWorld.make(System.currentTimeMillis()).let { w -> w.copy(chat = w.chat + before.chat.map { it.copy(id = it.id + 900) }, nextId = 950, jobs = w.jobs.map { it.copy(phase = Phase.DONE) } + job) })
        rule.waitUntil(5000) { model.world.value.jobs.last().steps[0].log.isNotEmpty() }; rule.waitForIdle()
        rule.onNodeWithContentDescription("Sema's pearl").assert(SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.StateDescription, "Changed 2 files")); sees("Sema is busy: Building Habit App"); rule.onNodeWithTag("dots", useUnmergedTree = true).assertExists(); picture("cover-76a-label-of-a-job"); rule.onNodeWithContentDescription("Sema's pearl").performClick()
        for (t in listOf("What I'm working on", "Bigger bars", "Make the bars bigger", "Changed 2 files", "Comes next")) sees(t)
        picture("cover-76-panel-of-a-job")
    }

    private val now = System.currentTimeMillis()
    private val page = WebPage("Planning an app", "https://plan.example.com/a")
    private val looked = World(welcomed = true, nextId = 9, settings = Settings(online = true), chat = listOf(old, before.chat[1], Msg(3, true, "how do people build big android apps? look at a few sources", now),
        Msg(4, false, "They plan it first, and then they build it in small pieces.\n\n1. Plan: write down who it's for.\n2. Draw: put every screen on paper.\n3. Build: one screen at a time.\n\nI'd start with the paper.", now, took = "41.3 seconds: 30.0 writing, 6.0 checking. Written from what the pages say.", from = "2 pages", searched = "plan a big android app”, “release android app", pages = listOf(page, page.copy(address = "https://ship.example.com/b")), study = 5, did = listOf(Did(What.SPLIT, end = "“How do you build a big Android app?”", ms = 900), Did(What.SEARCH, "plan a big android app", "Found 4 to read", ms = 800), Did(What.PAGE, "plan.example.com", "Wrote down 2 things", pages = listOf(page), ms = 5000)))),
        studies = listOf(Study(5, "How do you build a big Android app?", listOf(Point("Write down who the app is for before any code.", page, "planning it"), Point("Google Play takes a one-time fee of \$25.", page.copy(address = "https://ship.example.com/b"), "releasing it")), listOf("What it costs"), now)))

    @Test fun `an answer says where it came from, and its notes open`() {
        val model = open(Slow(), world = looked); not("41.3 seconds"); not("I searched for"); sees("2 notes from 2 pages"); picture("cover-77-researched"); rule.onNodeWithContentDescription("Sema's pearl").performClick(); sees("41.3 seconds · 2 pages"); rule.onNodeWithContentDescription("Close the panel").performClick(); rule.waitForIdle()
        rule.onAllNodesWithText("Open").onFirst().performClick(); rule.waitForIdle(); sees("How do you build a big Android app?"); sees("Write down who the app is for before any code."); sees("ship.example.com"); sees("Nothing solid found on: what it costs."); picture("cover-78-notes")
        model.open(Place.Projects); rule.waitForIdle(); sees("2 notes from 2 pages")
    }

    @Test fun `the buttons under an answer do what they say`() {
        val brain = Slow(); val model = open(brain, world = looked)
        // The newest answer stands lowest. The one before it has the same buttons.
        fun last(what: String) = rule.onAllNodes(hasClickAction() and hasContentDescription(what)).let { all -> all[all.fetchSemanticsNodes().withIndex().maxBy { it.value.positionInRoot.y }.index] }
        last("Bad answer").performClick(); rule.waitForIdle(); sees("What was off?"); picture("cover-79-what-was-off"); rule.onNodeWithText("Too long").fetchSemanticsNode().boundsInRoot.let { b -> val bar = rule.onNodeWithContentDescription("Ask Sema or start something").fetchSemanticsNode().boundsInRoot; assertTrue("$b and $bar", b.bottom <= bar.top && b.height > 0) }; rule.onNodeWithText("Too long").performClick(); rule.waitForIdle()
        org.junit.Assert.assertEquals("Too long", model.world.value.chat.last().off); sees("Noted: too long.")
        last("Good answer").performClick(); rule.waitForIdle(); org.junit.Assert.assertEquals(true, model.world.value.chat.last().good); not("Noted: too long.")
        last("Copy").performClick(); rule.waitForIdle(); sees("Copied")
        org.junit.Assert.assertTrue((ApplicationProvider.getApplicationContext<Application>().getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).primaryClip!!.getItemAt(0).text.startsWith("They plan it first"))
        last("More").performClick(); rule.waitForIdle(); for (t in listOf("Reply", "Fork", "Check this online")) sees(t); picture("cover-80-more")
        rule.onNodeWithText("Reply").performClick(); rule.waitForIdle(); org.junit.Assert.assertEquals(4, model.quoting); sees("About “They plan it first"); model.quoting = null
        last("Try again").performClick(); rule.waitForIdle()
        model.world.value.chat.last().let { org.junit.Assert.assertTrue(it.mine && it.waiting && it.tries == 1 && it.again!!.startsWith("They plan it first")) }
    }

    @Test fun `a fork is a new chat, and the old one is still there`() {
        val model = open(Slow(), world = looked)
        model.director.fork(2); rule.waitForIdle(); org.junit.Assert.assertEquals(listOf(1, 2), model.world.value.chat.map { it.id }); org.junit.Assert.assertEquals(listOf(1, 2, 3, 4), model.world.value.shelf.single().chat.map { it.id })
        rule.onNodeWithContentDescription("Chats").performClick(); rule.waitForIdle(); sees("New chat"); sees("4 messages"); picture("cover-81-chats")
        rule.onNodeWithText("4 messages", substring = true).performClick(); rule.waitForIdle(); org.junit.Assert.assertEquals(4, model.world.value.chat.size); org.junit.Assert.assertEquals("Fork: just watched a squirrel steal an entire", model.world.value.shelf.single().name.trimEnd('…'))
    }
}
