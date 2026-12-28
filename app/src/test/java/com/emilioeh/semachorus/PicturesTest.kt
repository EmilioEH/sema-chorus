package com.emilioeh.semachorus

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import com.emilioeh.semachorus.ai.*
import com.emilioeh.semachorus.ui.App
import com.emilioeh.semachorus.ui.LocalMotion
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
    override suspend fun firstQuestion(job: Job, world: World): Question? = awaitCancellation()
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

    private fun shoot(name: String, size: String, world: World = SampleWorld.make(System.currentTimeMillis()), here: Here = Here(), font: Float = 1f, then: (ChorusModel) -> Unit = {}) {
        RuntimeEnvironment.setQualifiers("+$size")
        val model = ChorusModel(ApplicationProvider.getApplicationContext(), Still, world, null)
        model.here = here
        rule.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalMotion provides false, LocalDensity provides Density(d.density, font)) { App(model) }
        }
        rule.waitForIdle()
        then(model)
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("build/pictures/$name.png")
    }

    private fun at(vararg p: Place, chat: Boolean = false, tallChat: Boolean = false, panel: Boolean = false, drafts: Map<String, String> = emptyMap()) = Here(p.toList(), chat, tallChat, panel, drafts)
    private val habit = Place.InProject("habit")
    private val team = Place.InProject("chorus")

    private val talking by lazy { after { d -> d.say("Can you make those bars brighter?", "habit", 20); testScheduler.advanceTimeBy(2000) } }
    private val running by lazy { after { d -> d.approve(23); testScheduler.advanceTimeBy(7500) } }
    private val single by lazy { after { d -> d.fix(20, "Fix the bars"); testScheduler.advanceTimeBy(2000) } }
    private val stuck by lazy { after { d -> d.trouble { copy(stickNext = true) }; d.decide(21, "Merge into one"); testScheduler.advanceTimeBy(5000) } }
    private val fresh by lazy { after(World(welcomed = true)) { d -> d.newProject("Pantry", "A pantry tracker that warns me before food goes bad"); testScheduler.advanceTimeBy(3000) } }
    private val quiet by lazy { after { d -> d.world.value.waitingItems().forEach { d.replace(d.world.value.copy(items = d.world.value.items.map { it.copy(outcome = it.outcome ?: "You kept it") }, jobs = d.world.value.jobs.map { it.copy(phase = Phase.DONE) })) } } }
    private fun tried() = SampleWorld.make(System.currentTimeMillis()).let { w -> w.copy(items = w.items.map { if (it.id == 20) it.copy(tried = true) else it }) }

    @Test fun a01() = shoot("cover-01-welcome", cover, World())
    @Test fun a02() = shoot("cover-02-inbox", cover)
    @Test fun a03() = shoot("cover-03-projects", cover, here = at(Place.Inbox, panel = true))
    @Test fun a04() = shoot("cover-04-build", cover, here = at(Place.Inbox, Place.Review(20)))
    @Test fun a05() = shoot("cover-05-build-tried", cover, tried(), at(Place.Inbox, Place.Review(20)))
    @Test fun a06() = shoot("cover-06-chat-over-build", cover, talking, at(habit, Place.Review(20), chat = true))
    @Test fun a07() = shoot("cover-07-chat-tall", cover, talking, at(habit, chat = true, tallChat = true))
    @Test fun a08() = shoot("cover-08-question", cover, here = at(Place.Inbox, Place.Review(21)))
    @Test fun a09() = shoot("cover-09-pick", cover, here = at(Place.Inbox, Place.Review(22)))
    @Test fun a10() = shoot("cover-10-plan-to-read", cover, here = at(Place.Inbox, Place.Review(23)))
    @Test fun a11() = shoot("cover-11-project-one-agent", cover, single, at(habit))
    @Test fun a12() = shoot("cover-12-project-team", cover, running, at(team))
    @Test fun a13() = shoot("cover-13-project-plan", cover, running, at(team.copy(tab = Tab.PLAN)))
    @Test fun a14() = shoot("cover-14-project-notes", cover, here = at(habit.copy(tab = Tab.NOTES)))
    @Test fun a15() = shoot("cover-15-answer-waits", cover, running, at(team, chat = true)) { it.director.say("How is it going?", "chorus") }
    @Test fun a16() = shoot("cover-16-new-project", cover, here = at(Place.Inbox, Place.NewProject))
    @Test fun a17() = shoot("cover-17-github", cover, here = at(Place.Inbox, Place.NewProject, drafts = mapOf("new.from" to "github")))
    @Test fun a18() = shoot("cover-18-settings", cover, here = at(Place.Inbox, Place.Options))
    @Test fun a19() = shoot("cover-19-stuck", cover, stuck, stuck.waitingItems().first { it.kind == Kind.STUCK }.let { at(Place.Inbox, Place.Review(it.id)) })
    @Test fun a20() = shoot("cover-20-hot", cover, running.copy(trouble = Trouble(hot = true)), at(team))
    @Test fun a21() = shoot("cover-21-empty", cover, World(welcomed = true))
    @Test fun a22() = shoot("cover-22-new-project-chat", cover, fresh, at(Place.InProject(fresh.projects[0].id), chat = true))
    @Test fun a23() = shoot("cover-23-all-clear", cover, quiet)
    @Test fun a24() = shoot("cover-24-try", cover, tried(), at(Place.Inbox, Place.Review(20), Place.TryBuild(20)))
    @Test fun a25() = shoot("cover-25-done-item", cover, here = at(Place.Inbox, Place.Review(24)))
    @Test fun a26() = shoot("cover-26-light", cover, SampleWorld.make(System.currentTimeMillis()).copy(settings = Settings(Shade.LIGHT)))
    @Test fun a27() = shoot("cover-27-big-text", cover, font = 1.5f)
    @Test fun a28() = shoot("cover-28-big-text-build", cover, tried(), at(Place.Inbox, Place.Review(20)), 1.5f)

    @Test fun a29() = shoot("cover-29-typing", cover, here = at(habit, drafts = mapOf("habit" to "Add a weekly summary that shows my best day and my worst day")))
    @Test fun a30() = shoot("cover-30-kept", cover, tried(), at(Place.Inbox, Place.Review(20))) { m -> m.act("Kept") { m.director.keep(20) }; m.back() }

    @Test fun b01() = shoot("open-01-inbox", open)
    @Test fun b02() = shoot("open-02-chat-beside-build", open, talking, at(habit, Place.Review(20), chat = true))
    @Test fun b03() = shoot("open-03-project-one-agent", open, single, at(habit))
    @Test fun b04() = shoot("open-04-project-team", open, running, at(team))
    @Test fun b05() = shoot("open-05-team-chat", open, running, at(team, chat = true)) { it.director.say("How is it going?", "chorus") }
    @Test fun b06() = shoot("open-06-inbox-chat", open, talking, at(Place.Inbox, chat = true))
    @Test fun b07() = shoot("open-07-plan", open, here = at(Place.Inbox, Place.Review(23)))
    @Test fun b08() = shoot("open-08-new-project", open, here = at(Place.Inbox, Place.NewProject))
    @Test fun b09() = shoot("open-09-settings", open, here = at(Place.Inbox, Place.Options))
    @Test fun b10() = shoot("open-10-welcome", open, World())
    @Test fun b11() = shoot("open-11-light", open, talking.copy(settings = Settings(Shade.LIGHT)), at(habit, Place.Review(20), chat = true))
    @Test fun b12() = shoot("open-12-all-clear", open, quiet)
    @Test fun b13() = shoot("open-13-notes", open, here = at(habit.copy(tab = Tab.NOTES)))
    @Test fun b14() = shoot("open-14-try", open, tried(), at(Place.Inbox, Place.TryBuild(20)))
    @Test fun c01() = shoot("tall-01-inbox", tall)
    @Test fun c02() = shoot("tall-02-chat-beside-build", tall, talking, at(habit, Place.Review(20), chat = true))
    @Test fun c03() = shoot("tall-03-project-team", tall, running, at(team))
}
