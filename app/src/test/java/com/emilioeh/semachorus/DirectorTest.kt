package com.emilioeh.semachorus

import com.emilioeh.semachorus.ai.SampleBrain
import com.emilioeh.semachorus.ai.SampleWorld
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DirectorTest {
    private val start = 1_800_000_000_000L
    private fun play(world: World = SampleWorld.make(start), test: suspend TestScope.(Director) -> Unit) = runTest {
        val d = Director(backgroundScope, SampleBrain(), world, { start + testScheduler.currentTime })
        runCurrent()
        test(d)
    }
    private val Director.w get() = world.value
    private fun Director.last(project: String? = null) = w.chat.last { !it.mine && (project == null || it.projectId == project) }
    private fun Director.newest(kind: Kind) = w.items.last { it.kind == kind && it.open }

    @Test fun `a request goes all the way to a build you keep`() = play { d ->
        d.say("Can you add a weekly summary to the habit app?")
        advanceTimeBy(5_000)
        assertEquals("habit", d.w.chat.last { it.mine }.projectId)
        val job = d.w.jobs.last()
        assertEquals("Add a weekly summary", job.title)
        assertEquals("Can you add a weekly summary to the habit app?", job.ask)
        d.say("Cover screen", "habit", replyTo = d.last().id)
        advanceTimeBy(10_000)
        val plan = d.newest(Kind.PLAN)
        assertEquals(job.id, plan.jobId)
        assertTrue(d.w.job(job.id)!!.steps.none { it.state == StepState.WORKING })
        d.approve(plan.id)
        advanceTimeBy(20_000)
        val question = d.w.items.last { it.jobId == job.id && it.kind == Kind.QUESTION }
        assertEquals("1 question for you".length > 0, question.open)
        d.decide(question.id, "Settings")
        advanceTimeBy(40_000)
        val build = d.newest(Kind.BUILD)
        assertEquals(Signal.PROBLEM, build.signal)
        assertEquals(5, build.build)
        d.tried(build.id)
        d.fix(build.id, build.fix!!)
        advanceTimeBy(40_000)
        val second = d.newest(Kind.BUILD)
        assertEquals(6, second.build)
        assertEquals(Signal.READY, second.signal)
        d.keep(second.id)
        assertEquals(Phase.DONE, d.w.job(job.id)!!.phase)
        assertTrue(d.w.waitingItems().none { it.jobId == job.id })
    }

    @Test fun `asks where work belongs when the words don't say`() = play { d ->
        d.say("Add a share button")
        advanceTimeBy(3_000)
        assertEquals(Await.WHERE, d.last().await)
        d.say("Recipe Box", replyTo = d.last().id)
        advanceTimeBy(4_000)
        assertEquals("recipe", d.w.jobs.last().projectId)
        assertEquals("Add a share button", d.w.jobs.last().ask)
        assertTrue(d.w.chat.filter { it.text == "Add a share button" }.all { it.projectId == "recipe" })
    }

    @Test fun `a new project starts from an idea, also when the idea says progress`() = play(World(welcomed = true)) { d ->
        val id = d.newProject("", "Track progress on my running plan")
        advanceTimeBy(3_000)
        assertEquals(id, d.w.jobs.single().projectId)
        assertEquals(Await.CLARIFY, d.last(id).await)
    }

    @Test fun `an empty app makes a project from the first request`() = play(World(welcomed = true)) { d ->
        d.say("Build me a pantry tracker that warns me before food goes bad")
        advanceTimeBy(4_000)
        assertEquals("Pantry tracker", d.w.projects.single().name)
        assertEquals(1, d.w.jobs.size)
    }

    @Test fun `a message waits for the step, and the reply comes before the next step`() = play { d ->
        d.approve(d.newest(Kind.PLAN).id)
        advanceTimeBy(1_600)
        assertEquals(Busy.WORKING, d.busy.value)
        d.say("How is it going?", "chorus")
        advanceTimeBy(1_500)
        assertTrue("still working, so no answer", d.w.chat.last().waiting)
        advanceTimeBy(5_000)
        assertFalse(d.w.chat.any { it.waiting })
        assertTrue(d.last("chorus").text, d.last("chorus").text.startsWith("First test app: 2 of 6 steps are done."))
    }

    @Test fun `answer now stops the step and starts it over`() = play { d ->
        d.approve(d.newest(Kind.PLAN).id)
        advanceTimeBy(1_600)
        d.say("How is it going?", "chorus")
        d.answerNow()
        advanceTimeBy(1_200)
        assertFalse(d.w.chat.any { it.waiting })
        advanceTimeBy(100)
        assertEquals(StepState.WORKING, d.w.job(13)!!.steps[1].state)
        advanceTimeBy(6_000)
        assertEquals(StepState.DONE, d.w.job(13)!!.steps[1].state)
    }

    @Test fun `a team works side by side, one agent never does`() = play { d ->
        d.approve(d.newest(Kind.PLAN).id)
        advanceTimeBy(7_000)
        assertEquals(2, d.w.job(13)!!.steps.count { it.state == StepState.WORKING })
        d.decide(21, "Merge into one")
        var most = 0
        repeat(200) { advanceTimeBy(500); most = maxOf(most, d.w.jobs.filter { !it.team }.sumOf { j -> j.steps.count { it.state == StepState.WORKING } }); assertTrue(d.w.jobs.count { j -> j.steps.any { it.state == StepState.WORKING } } <= 1) }
        assertEquals(1, most)
    }

    @Test fun `saying stop stops right away`() = play { d ->
        d.approve(d.newest(Kind.PLAN).id)
        advanceTimeBy(1_600)
        d.say("Stop", "chorus")
        advanceTimeBy(1_200)
        assertTrue(d.w.job(13)!!.paused)
        advanceTimeBy(30_000)
        assertEquals(1, d.w.job(13)!!.steps.count { it.state == StepState.DONE })
        d.say("Continue", "chorus")
        advanceTimeBy(10_000)
        assertTrue(d.w.job(13)!!.steps.count { it.state == StepState.DONE } >= 2)
    }

    @Test fun `heat stops everything and it starts again by itself`() = play { d ->
        d.approve(d.newest(Kind.PLAN).id)
        advanceTimeBy(1_600)
        d.trouble { copy(hot = true) }
        d.say("Hello", "chorus")
        advanceTimeBy(60_000)
        assertEquals(Busy.NOTHING, d.busy.value)
        assertTrue(d.w.chat.last().waiting)
        assertTrue(d.w.jobs.none { j -> j.steps.any { it.state == StepState.WORKING } })
        d.trouble { copy(hot = false) }
        advanceTimeBy(9_000)
        assertFalse(d.w.chat.any { it.waiting })
        assertTrue(d.w.job(13)!!.steps.count { it.state == StepState.DONE } >= 2)
    }

    @Test fun `stuck asks for help and both ways out work`() = play { d ->
        d.trouble { copy(stickNext = true) }
        d.decide(21, "Keep 3 tabs")
        advanceTimeBy(4_000)
        val stuck = d.newest(Kind.STUCK)
        assertEquals(Signal.PROBLEM, stuck.signal)
        assertEquals(stuck, d.w.waitingItems().first { it.kind == Kind.STUCK })
        d.decide(stuck.id, "Leave this step out")
        advanceTimeBy(9_000)
        assertEquals(11, d.newest(Kind.BUILD).jobId)
    }

    @Test fun `asking for brighter bars leads to a fixed build`() = play { d ->
        d.say("Can you make those bars brighter?", "habit", aboutItem = 20)
        advanceTimeBy(1_500)
        assertEquals(listOf("Outdoors", "Dark room", "Both"), d.last("habit").chips)
        d.say("Both", "habit", aboutItem = 20, replyTo = d.last("habit").id)
        advanceTimeBy(20_000)
        val b = d.w.items.last { it.jobId == 10 }
        assertEquals(5, b.build); assertTrue(b.findings.none { it.problem })
    }

    @Test fun `a taken back decision leaves things as they were`() = play { d ->
        val before = d.w
        d.keep(20)
        assertTrue(d.canReopen(20))
        d.replace(before)
        advanceTimeBy(1_000)
        assertEquals(before, d.w)
        d.keep(20); d.reopen(20)
        assertTrue(d.w.item(20)!!.open)
        assertEquals(Phase.REVIEW, d.w.job(10)!!.phase)
    }

    @Test fun `a saved world picks up where it was cut off`() = play { d ->
        d.approve(d.newest(Kind.PLAN).id)
        advanceTimeBy(1_600)
        val saved = d.w
        val again = Director(backgroundScope, SampleBrain(), saved, { start })
        advanceTimeBy(6_500)
        assertEquals(StepState.DONE, again.w.job(13)!!.steps[1].state)
    }

    @Test fun `closing the app before the first question still gets you the question`() = play { d ->
        d.say("Add a weekly summary to the habit app")
        while (d.w.jobs.none { it.phase == Phase.ASKING }) advanceTimeBy(10)
        val saved = d.w
        assertTrue(saved.chat.none { it.waiting })
        val again = Director(backgroundScope, SampleBrain(), saved, { start })
        advanceTimeBy(5_000)
        assertEquals(1, again.w.chat.count { it.await == Await.CLARIFY })
        assertEquals(again.w.jobs.last().id, again.last().awaitJob)
    }

    @Test fun `an answer in your own words is taken as the answer`() = play { d ->
        d.say("Merge them but keep dark mode on top", "habit", aboutItem = 21)
        advanceTimeBy(2_000)
        assertEquals("You chose: Merge them but keep dark mode on top", d.w.item(21)!!.outcome)
    }
}
