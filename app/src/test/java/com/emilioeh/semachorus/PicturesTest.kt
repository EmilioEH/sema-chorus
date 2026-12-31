package com.emilioeh.semachorus

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import com.emilioeh.semachorus.ai.*
import com.emilioeh.semachorus.talk.*
import com.emilioeh.semachorus.ui.*
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Stands still in the middle of a step, so a picture of it can be taken. */
private object Still : Brain {
    override suspend fun reply(said: Msg, world: World): Reply = awaitCancellation()
    override suspend fun nextQuestion(job: Job, world: World): Question? = awaitCancellation()
    override suspend fun name(job: Job, world: World): String? = null
    override suspend fun plan(job: Job, world: World): Plan = awaitCancellation()
    override fun work(step: Step, job: Job, world: World): Flow<Work> = flow { emit(Work.Line("Changed 2 files")); awaitCancellation() }
}

/** Pictures of every screen at the Fold 8's two sizes. They check nothing by themselves: someone looks at them. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class)
class PicturesTest {
    @get:Rule val rule = createComposeRule()

    private val cover = "w416dp-h657dp-port-xhdpi"
    private val open = "w880dp-h664dp-land-xhdpi"
    private val tall = "w664dp-h880dp-port-xhdpi"

    private fun after(from: World = SampleWorld.make(System.currentTimeMillis()), play: suspend TestScope.(Director) -> Unit): World {
        var out = from
        runTest { val d = Director(backgroundScope, SampleBrain(), from); testScheduler.runCurrent(); play(d); out = d.world.value }
        return out
    }

    private fun shoot(name: String, size: String, world: World = SampleWorld.make(System.currentTimeMillis()), here: Here = Here(), font: Float = 1f, pearl: PearlState? = null, voice: Voice = StillVoice(ModelState.Ready), then: (ChorusModel) -> Unit = {}) {
        RuntimeEnvironment.setQualifiers("+$size")
        val model = ChorusModel(ApplicationProvider.getApplicationContext(), Still, world, null, voice)
        model.here = here
        rule.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalMotion provides false, LocalPearlFrame provides pearl, LocalDensity provides Density(d.density, font)) { App(model) }
        }
        rule.waitForIdle()
        then(model)
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("build/pictures/$name.png")
    }

    private fun at(vararg p: Place, chat: Boolean = false, tallChat: Boolean = false, drafts: Map<String, String> = emptyMap()) = Here(p.toList(), chat, tallChat, drafts)
    private val habit = Place.InProject("habit")
    private val inbox = at(Place.Inbox)
    private fun thinking(t: Float) = PearlState().apply { think = t }
    private val team = Place.InProject("chorus")

    private val talking by lazy { after { d -> d.say("Can you make those bars brighter?", "habit", 20); testScheduler.advanceTimeBy(2000) } }
    private val running by lazy { after { d -> d.approve(23); testScheduler.advanceTimeBy(7500) } }
    private val single by lazy { after { d -> d.fix(20, "Fix the bars"); testScheduler.advanceTimeBy(2000) } }
    private val stuck by lazy { after { d -> d.trouble { copy(stickNext = true) }; d.decide(21, "Merge into one"); testScheduler.advanceTimeBy(5000) } }
    private val fresh by lazy { after(World(welcomed = true)) { d -> d.newProject("Pantry", "A pantry tracker that warns me before food goes bad"); testScheduler.advanceTimeBy(3000) } }
    private val quiet by lazy { after { d -> d.world.value.waitingItems().forEach { d.replace(d.world.value.copy(items = d.world.value.items.map { it.copy(outcome = it.outcome ?: "You kept it") }, jobs = d.world.value.jobs.map { it.copy(phase = Phase.DONE) })) } } }
    private fun tried() = SampleWorld.make(System.currentTimeMillis()).let { w -> w.copy(items = w.items.map { if (it.id == 20) it.copy(tried = true) else it }) }

    @Test fun a01() = shoot("cover-01-welcome", cover, World())
    @Test fun a02() = shoot("cover-02-inbox", cover, here = inbox)
    @Test fun a03() = shoot("cover-03-projects", cover, here = at(Place.Projects))
    @Test fun a04() = shoot("cover-04-build", cover, here = at(Place.Inbox, Place.Review(20)))
    @Test fun a05() = shoot("cover-05-build-tried", cover, tried(), at(Place.Inbox, Place.Review(20)))
    @Test fun a06() = shoot("cover-06-chat-over-build", cover, talking, at(Place.Projects, habit, Place.Review(20), chat = true))
    @Test fun a07() = shoot("cover-07-chat-tall", cover, talking, at(Place.Projects, habit, chat = true, tallChat = true))
    @Test fun a08() = shoot("cover-08-question", cover, here = at(Place.Inbox, Place.Review(21)))
    @Test fun a09() = shoot("cover-09-pick", cover, here = at(Place.Inbox, Place.Review(22)))
    @Test fun a10() = shoot("cover-10-plan-to-read", cover, here = at(Place.Inbox, Place.Review(23)))
    @Test fun a11() = shoot("cover-11-project-one-agent", cover, single, at(Place.Projects, habit))
    @Test fun a12() = shoot("cover-12-project-team", cover, running, at(Place.Projects, team))
    @Test fun a13() = shoot("cover-13-project-plan", cover, running, at(Place.Projects, team.copy(tab = Tab.PLAN)))
    @Test fun a14() = shoot("cover-14-project-notes", cover, here = at(Place.Projects, habit.copy(tab = Tab.NOTES)))
    @Test fun a15() = shoot("cover-15-answer-waits", cover, running, at(Place.Projects, team, chat = true)) { it.director.say("How is it going?", "chorus") }
    @Test fun a16() = shoot("cover-16-new-project", cover, here = at(Place.Inbox, Place.NewProject))
    @Test fun a17() = shoot("cover-17-github", cover, here = at(Place.Inbox, Place.NewProject, drafts = mapOf("new.from" to "github")))
    @Test fun a18() = shoot("cover-18-settings", cover, here = at(Place.Inbox, Place.Options))
    @Test fun a19() = shoot("cover-19-stuck", cover, stuck, stuck.waitingItems().first { it.kind == Kind.STUCK }.let { at(Place.Inbox, Place.Review(it.id)) })
    @Test fun a20() = shoot("cover-20-hot", cover, running.copy(trouble = Trouble(hot = true)), at(Place.Projects, team))
    @Test fun a21() = shoot("cover-21-empty", cover, World(welcomed = true))
    @Test fun a22() = shoot("cover-22-new-project-chat", cover, fresh, at(Place.Projects, Place.InProject(fresh.projects[0].id), chat = true))
    @Test fun a23() = shoot("cover-23-all-clear", cover, quiet, inbox)
    @Test fun a24() = shoot("cover-24-try", cover, tried(), at(Place.Inbox, Place.Review(20), Place.TryBuild(20)))
    @Test fun a25() = shoot("cover-25-done-item", cover, here = at(Place.Inbox, Place.Review(24)))
    @Test fun a26() = shoot("cover-26-light", cover, SampleWorld.make(System.currentTimeMillis()).copy(settings = Settings(Shade.LIGHT)), inbox)
    @Test fun a27() = shoot("cover-27-big-text", cover, here = inbox, font = 1.5f)
    @Test fun a28() = shoot("cover-28-big-text-build", cover, tried(), at(Place.Inbox, Place.Review(20)), 1.5f)

    @Test fun a29() = shoot("cover-29-typing", cover, here = at(Place.Projects, habit, drafts = mapOf("habit" to "Add a weekly summary that shows my best day and my worst day")))
    @Test fun a30() = shoot("cover-30-kept", cover, tried(), at(Place.Inbox, Place.Review(20))) { m -> m.act("Kept") { m.director.keep(20) }; m.back() }

    // The model Sema talks with: not there, on its way, damaged, there, and waking up.
    private val half = ModelState.Downloading(1_410_000_000, 240.0)
    @Test fun a31() = shoot("cover-41-model-missing", cover, World(welcomed = true), voice = StillVoice())
    @Test fun a32() = shoot("cover-42-model-missing-chat", cover, voice = StillVoice())
    @Test fun a33() = shoot("cover-43-model-downloading", cover, voice = StillVoice(half))
    @Test fun a34() = shoot("cover-44-model-broken", cover, voice = StillVoice(ModelState.Broken(failedBecause(1006))))
    @Test fun a35() = shoot("cover-45-model-waking", cover, voice = StillVoice(ModelState.Ready, waking = true)) { it.director.say("How is it going?") }
    @Test fun a36() = shoot("cover-46-settings-model-missing", cover, here = at(Place.Inbox, Place.Options), voice = StillVoice())
    @Test fun a37() = shoot("cover-47-settings-downloading-big-text", cover, here = at(Place.Inbox, Place.Options), font = 1.5f, voice = StillVoice(half))
    @Test fun a38() = shoot("cover-48-model-new", cover, voice = StillVoice(old = true))
    @Test fun a39() = shoot("cover-49-model-old-can-go", cover, voice = StillVoice(ModelState.Ready, old = true, offer = true))
    @Test fun a40() = shoot("cover-50-settings-model-speed", cover, here = at(Place.Inbox, Place.Options), voice = StillVoice(ModelState.Ready, old = true, speed = Speed(2.4, true))) { rule.onNodeWithText("Talks with you").performScrollTo() }
    @Test fun a41() = shoot("cover-51-settings-model-no-chip", cover, here = at(Place.Inbox, Place.Options), voice = StillVoice(ModelState.Ready, speed = Speed(11.8, false), noChip = "it got a test question wrong")) { rule.onNodeWithText("Talks with you").performScrollTo() }
    @Test fun b20() = shoot("open-20-model-downloading", open, voice = StillVoice(half))

    @Test fun b01() = shoot("open-01-inbox", open, here = inbox)
    @Test fun b02() = shoot("open-02-chat-beside-build", open, talking, at(Place.Projects, habit, Place.Review(20), chat = true))
    @Test fun b03() = shoot("open-03-project-one-agent", open, single, at(Place.Projects, habit))
    @Test fun b04() = shoot("open-04-project-team", open, running, at(Place.Projects, team))
    @Test fun b05() = shoot("open-05-team-chat", open, running, at(Place.Projects, team, chat = true)) { it.director.say("How is it going?", "chorus") }
    @Test fun b06() = shoot("open-06-inbox-chat", open, talking, at(Place.Inbox, Place.Review(20), chat = true))
    @Test fun b07() = shoot("open-07-plan", open, here = at(Place.Inbox, Place.Review(23)))
    @Test fun b08() = shoot("open-08-new-project", open, here = at(Place.Inbox, Place.NewProject))
    @Test fun b09() = shoot("open-09-settings", open, here = at(Place.Inbox, Place.Options))
    @Test fun b10() = shoot("open-10-welcome", open, World())
    @Test fun b11() = shoot("open-11-light", open, talking.copy(settings = Settings(Shade.LIGHT)), at(Place.Projects, habit, Place.Review(20), chat = true))
    @Test fun b12() = shoot("open-12-all-clear", open, quiet, inbox)
    @Test fun b13() = shoot("open-13-notes", open, here = at(Place.Projects, habit.copy(tab = Tab.NOTES)))
    @Test fun b14() = shoot("open-14-try", open, tried(), at(Place.Inbox, Place.TryBuild(20)))
    @Test fun c01() = shoot("tall-01-inbox", tall, here = inbox)
    @Test fun c02() = shoot("tall-02-chat-beside-build", tall, talking, at(Place.Projects, habit, Place.Review(20), chat = true))
    @Test fun c03() = shoot("tall-03-project-team", tall, running, at(Place.Projects, team))

    // The Sema page
    private val asked by lazy { after { d -> d.say("How is the recipe app going?", null); testScheduler.advanceTimeBy(100) } }
    @Test fun d01() = shoot("cover-31-sema", cover)
    @Test fun d02() = shoot("cover-32-sema-thinking", cover, asked, pearl = thinking(1f))
    @Test fun d03() = shoot("cover-33-sema-light", cover, asked.copy(settings = Settings(Shade.LIGHT)), pearl = thinking(1.2f))
    @Test fun d04() = shoot("cover-34-sema-big-text", cover, font = 1.5f)
    @Test fun d05() = shoot("open-15-sema", open)
    @Test fun d06() = shoot("open-16-projects", open, here = at(Place.Projects))
    @Test fun d07() = shoot("open-17-sema-empty", open, World(welcomed = true))
    @Test fun d08() = shoot("tall-04-sema", tall, asked, pearl = thinking(.8f))
    private val planning by lazy { after(World(welcomed = true)) { d -> d.say("Build me a pantry tracker", null); while (d.world.value.projects.isEmpty()) testScheduler.advanceTimeBy(50); testScheduler.advanceTimeBy(100) } }
    @Test fun d10() = shoot("cover-36-sema-reads", cover, planning, pearl = thinking(1.1f))
    @Test fun d09() = shoot("cover-35-projects-light", cover, SampleWorld.make(System.currentTimeMillis()).copy(settings = Settings(Shade.LIGHT)), at(Place.Projects))

    // Real work in a project of your own, next to what is missing for it.
    private fun own(phase: Phase, item: Item? = null, change: Job.() -> Job = { this }, more: Project.() -> Project = { this }) = World(welcomed = true, nextId = 900,
        projects = listOf(Project("p1", "Dinner Split", "Splits the bill", lastBuild = 1).more()),
        jobs = listOf(Job(1, "p1", "Dinner Split", "I want an app that splits the dinner bill", phase = phase, workspaceId = "job-1", newProject = true, steps = listOf(
            Step(1, "Plan", "Write the plan", Hat.PLANNER, 1, StepState.DONE), Step(2, "Write", "Write the page and the sums", group = 2, state = StepState.DONE), Step(3, "Build", "Open it and press every button", Hat.CHECKER, 3, StepState.DONE))).change()),
        items = listOfNotNull(item))
    private fun build(findings: List<Finding>, change: Item.() -> Item = { this }) = Item(5, "p1", 1, Kind.BUILD, "Dinner Split is ready to try", "It opens and works as far as I can check.", findings = findings, build = 1, tried = true, realBuild = true, webPreviewPath = "/x", at = System.currentTimeMillis()).change()
    private val fine = listOf(Finding("It opens without errors", good = true), Finding("I pressed all 6 buttons, and nothing broke", good = true), Finding("I can't tell if it looks right or does what you meant. That part is yours"))
    @Test fun f01() = shoot("cover-52-real-build", cover, own(Phase.REVIEW, build(fine)), at(Place.Inbox, Place.Review(5)))
    @Test fun f02() = shoot("cover-53-kept-app", cover, own(Phase.DONE, build(fine).copy(outcome = "You kept it"), more = { copy(kept = "job-1") }), at(Place.Projects, Place.InProject("p1")))
    @Test fun f03() = shoot("cover-54-needs-coder", cover, own(Phase.PLANNING, change = { copy(steps = emptyList(), paused = true, waitsFor = Missing.CODER) }), at(Place.Projects, Place.InProject("p1")))
    @Test fun f04() = shoot("cover-55-on-github", cover, own(Phase.REVIEW, build(listOf(Finding("All of GitHub's checks passed (2 passed)", good = true), Finding("It isn't in your main version yet. That happens when you press Keep it"))) { copy(title = "Dark mode is ready", sub = "It's change #7 on GitHub.", webPreviewPath = null, tried = false, prUrl = "https://github.com/x/y/pull/7") }, { copy(title = "Dark mode", prNumber = 7, branch = "chorus/job-1") }) { copy(name = "emilio/cudo", repo = "emilio/cudo") }, at(Place.Inbox, Place.Review(5)))
    // Looking something up: the question whether it may, and an answer with its pages.
    private fun talked(vararg more: Msg) = own(Phase.DONE).copy(chat = listOf(Msg(20, true, "when did the first foldable phone come out?", System.currentTimeMillis())) + more)
    @Test fun f06() = shoot("cover-56-may-i-look", cover, talked(Msg(21, false, com.emilioeh.semachorus.talk.Lookup.ASK, System.currentTimeMillis(), chips = listOf(com.emilioeh.semachorus.talk.Lookup.YES, com.emilioeh.semachorus.talk.Lookup.NO), await = Await.LOOKUP, replyTo = 20)), at(Place.Sema))
    @Test fun f07() = shoot("cover-57-looked-up", cover, talked(Msg(21, false, "The first one you could buy came out in late 2018. Samsung's first Galaxy Fold followed in September 2019.", System.currentTimeMillis(), searched = "first foldable phone release date", pages = listOf(WebPage("First foldable", "https://www.example.com/first"), WebPage("Fold history", "https://phones.example.org/history")))), at(Place.Sema))
    @Test fun f05() = shoot("open-18-real-build", open, own(Phase.REVIEW, build(fine)), at(Place.Inbox, Place.Review(5)))

    // A change to an app of yours, made with the bench: pictures of before and after, the build to install, and where it goes.
    private fun drawn(name: String, wide: Float): String = java.io.File(java.io.File("build/drawn").apply { mkdirs() }, name).also { f ->
        val b = android.graphics.Bitmap.createBitmap(420, 640, android.graphics.Bitmap.Config.ARGB_8888); val c = android.graphics.Canvas(b); val p = android.graphics.Paint()
        c.drawColor(0xFFF4F0E8.toInt()); p.color = 0xFF3F6B50.toInt(); c.drawRect(40f, 180f, 40f + wide, 260f, p); f.outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) } }.absolutePath
    private fun benched(change: Item.() -> Item = { this }) = own(Phase.REVIEW, build(listOf(Finding("The text box keeps the width you drag it to", good = true), Finding("All 212 of the app's own tests pass", good = true), Finding("Not tried with a pen"))) {
        copy(title = "Text box width is ready", sub = "Built and tried on GitHub", webPreviewPath = null, tried = false, pictures = listOf(drawn("before.png", 120f), drawn("after.png", 330f)), install = "https://github.com/x/y/releases/1").change() },
        { copy(title = "Text box width", newProject = false, steps = listOf(Step(1, "Change", "Write the change, build Drawing and try it out", group = 1, state = StepState.DONE, instructions = com.emilioeh.semachorus.ai.BenchBrain.BENCH))) }, { copy(name = "Drawing", repo = "x/y") })
    @Test fun g01() = shoot("cover-58-bench-build", cover, benched(), at(Place.Inbox, Place.Review(5)))
    @Test fun g02() = shoot("cover-59-bench-keep", tall, benched { copy(tried = true) }, at(Place.Inbox, Place.Review(5))) { rule.onNodeWithText("Keep it").performScrollTo().performClick() }
    @Test fun g03() = shoot("cover-60-settings-second-model", tall, here = at(Place.Inbox, Place.Options)) { m -> rule.onNodeWithText("Writes the code").performScrollTo().performClick(); rule.waitForIdle(); rule.onNodeWithText("To change your own apps").assertDoesNotExist(); m.hasBench.value = true; rule.waitForIdle(); rule.onNodeWithText("To change your own apps").performScrollTo() }

    /** The pearl's moves, frame by frame: thinking first, then one row for each idle move. */
    private fun frames(name: String, size: Dp, cell: Dp, dark: Boolean) {
        RuntimeEnvironment.setQualifiers("+w880dp-h880dp-port-xxhdpi")
        fun row(from: Float, to: Float, make: (Float) -> PearlState) = (0 until 8).map { make(from + (to - from) * it / 7) }
        val rows = listOf(row(0f, .5f, ::thinking), row(.57f, 1.25f, ::thinking), row(1.35f, 2.2f, ::thinking)) +
            Idle.entries.map { move -> row(.08f * move.seconds, .92f * move.seconds) { t -> PearlState().apply { idle = move; idleAt = t } } }
        rule.setContent {
            Paper(dark) {
                Column(Modifier.testTag("frames").background(paint.back)) {
                    rows.forEach { r -> Row { r.forEach { Box(Modifier.size(cell), contentAlignment = Alignment.Center) { Pearl(size, paint.back, it) } } } }
                }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithTag("frames").captureRoboImage("build/pictures/$name.png")
    }
    @Test fun e04() {
        RuntimeEnvironment.setQualifiers("+w880dp-h880dp-port-xxhdpi")
        fun row(move: Move, from: Float, to: Float, end: Float = -1f, grown: Boolean = false) = (0 until 8).map { i -> (from + (to - from) * i / 7).let { t -> PearlState().apply { quick = move; if (grown) { quickAt = 1.1f; think = t } else { quickAt = t; quickEnd = if (end >= 0 && t >= end) end else -1f } } } }
        val rows = listOf(row(Move.LEAP, .05f, .9f), row(Move.LEAP, .95f, 1.9f), row(Move.LEAP, 1.2f, 2.3f, 1.25f), row(Move.LEAP, .02f, .41f, grown = true), row(Move.SPLIT, .05f, .6f), row(Move.SPLIT, .7f, 1.6f), row(Move.SPLIT, 1f, 2f, 1.05f), row(Move.SPLIT, .02f, .41f, grown = true))
        rule.setContent { Paper(true) { Column(Modifier.testTag("frames").background(paint.back)) { rows.forEach { r -> Row { r.forEach { Box(Modifier.size(104.dp), contentAlignment = Alignment.Center) { Pearl(40.dp, paint.back, it) } } } } } } }
        rule.waitForIdle(); rule.onNodeWithTag("frames").captureRoboImage("build/pictures/pearl-quick.png")
    }
    @Test fun e01() = frames("pearl-large", 52.dp, 104.dp, true)
    @Test fun e02() = frames("pearl-small", 24.dp, 48.dp, true)
    @Test fun e03() = frames("pearl-small-light", 24.dp, 48.dp, false)

    // ---- the one pearl at the top, and the two voices ----
    private val sampleBig = SampleWorld.make(System.currentTimeMillis())
    private val chat by lazy {
        val now = System.currentTimeMillis(); var w = sampleBig
        fun add(m: (Int) -> Msg) { w = w.copy(nextId = w.nextId + 1, chat = w.chat + m(w.nextId)) }
        add { Msg(it, true, "just watched a squirrel steal an entire bagel", now) }
        add { Msg(it, false, "That squirrel has a better breakfast plan than I do.", now, light = true, took = "11.8 seconds: 6.9 getting the model ready, 2.6 writing, 2.1 checking. First word after 7.4. A wrote it, B checked it.") }
        add { Msg(it, true, "Did Samsung announce the next Fold yet?", now) }
        add { Msg(it, false, "Not yet, as far as the news I found says. The last one came out in July.", now, searched = "Samsung next Fold announcement", pages = listOf(WebPage("News", "https://www.example.com/fold")), took = "9.4 seconds: 3.1 writing, 2.9 checking, 3.2 searching. Written from what the pages say.") }
        w
    }
    private fun moving(m: Move, t: Float) = PearlState().apply { quick = m; quickAt = t }
    private val pairs = Meter(2_310_000_000, 640_000_000, 11_600_000_000, 1)
    @Test fun p01() = shoot("cover-60-one-pearl", cover, chat)
    @Test fun p02() = shoot("cover-61-one-pearl-leap", cover, chat, pearl = moving(Move.LEAP, .45f)) { it.director.say("How is it going?") }
    @Test fun p03() = shoot("cover-62-one-pearl-split", cover, chat, pearl = moving(Move.SPLIT, .6f))
    @Test fun p04() = shoot("cover-63-one-pearl-work", cover, chat, pearl = thinking(1.2f))
    @Test fun p05() = shoot("cover-64-one-pearl-light", cover, chat.copy(settings = chat.settings.copy(theme = Shade.LIGHT)))
    @Test fun p06() = shoot("cover-65-one-pearl-big-text", cover, chat, font = 1.5f)
    @Test fun p07() = shoot("open-60-one-pearl", open, chat)
    @Test fun p08() = shoot("tall-60-one-pearl", tall, chat, pearl = moving(Move.LEAP, .45f))
    private fun settings(name: String, voice: Voice) = shoot(name, "w416dp-h2600dp-port-xhdpi", here = at(Place.Inbox, Place.Options), voice = voice)
    @Test fun p10() = settings("settings-60-b-alone", StillVoice(ModelState.Ready, meter = pairs))
    @Test fun p11() = settings("settings-61-a-missing", StillVoice(ModelState.Ready, two = true, meter = pairs))
    @Test fun p12() = settings("settings-62-turns", StillVoice(ModelState.Ready, two = true, writer = ModelState.Ready, meter = pairs))
}
