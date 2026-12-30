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

    /** On December 30, 2026, the app closed when "Just build it" was tapped. An Error isn't an Exception, and nothing caught it. */
    @Test fun `nothing that breaks inside the work closes the app`() = runTest {
        val sample = SampleBrain()
        for (what in listOf("plan", "work", "question", "reply")) {
            val brain = object : com.emilioeh.semachorus.ai.Brain by sample {
                override suspend fun plan(job: Job, world: World) = if (what == "plan") throw NoClassDefFoundError("x") else sample.plan(job, world)
                override suspend fun nextQuestion(job: Job, world: World) = if (what == "question") throw StackOverflowError() else sample.nextQuestion(job, world)
                override suspend fun reply(said: Msg, world: World) = if (what == "reply") throw LinkageError("x") else sample.reply(said, world)
                override fun work(step: Step, job: Job, world: World): kotlinx.coroutines.flow.Flow<com.emilioeh.semachorus.ai.Work> = if (what == "work") throw OutOfMemoryError("x") else sample.work(step, job, world)
            }
            val broke = mutableListOf<Throwable>()
            val d = Director(backgroundScope, brain, World(welcomed = true), { start + testScheduler.currentTime }); d.onBroken = { broke += it }
            runCurrent(); d.say("Build me a pantry tracker that warns me before food goes bad"); advanceTimeBy(5_000)
            d.w.chat.lastOrNull { it.await == Await.CLARIFY }?.let { d.say("Just build it", replyTo = it.id) }; advanceTimeBy(20_000)
            d.w.items.lastOrNull { it.kind == Kind.PLAN }?.let { d.approve(it.id) }; advanceTimeBy(20_000)
            assertTrue(what, broke.size in 1..2) // A question gets a second try.
            assertTrue(what, "Something broke" in d.last().text)
        }
    }

    /** On the phone the work starts inside the constructor, before the lines below it have run. */
    @Test fun `it can start working right away`() = runTest(UnconfinedTestDispatcher()) {
        val d = Director(backgroundScope, SampleBrain(), SampleWorld.make(start), { start }); d.phone(Trouble(lowBattery = true)); d.say("How's it going?"); advanceTimeBy(3_000)
        assertFalse(d.w.chat.last().mine)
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

    /** Builds for real, in that it says so. [missing] is what isn't there yet. */
    private class RealBrain(var missing: Missing? = null, private val sample: SampleBrain = SampleBrain()) : com.emilioeh.semachorus.ai.Brain by sample {
        override suspend fun plan(job: Job, world: World): com.emilioeh.semachorus.ai.Plan {
            missing?.let { throw com.emilioeh.semachorus.ai.CantStart(it, "Something is missing.") }
            return com.emilioeh.semachorus.ai.Plan(job.title, listOf(Step(1, "Plan", "Write the plan", group = 1, state = StepState.DONE), Step(2, "Build", "Build it", group = 2)), PlanDoc(listOf("It works"), emptyList(), ""), workspaceId = "job-${job.id}")
        }
        override fun work(step: Step, job: Job, world: World) = kotlinx.coroutines.flow.flowOf<com.emilioeh.semachorus.ai.Work>(com.emilioeh.semachorus.ai.Work.Built("", emptyList(), null, webPreviewPath = "/x", realBuild = true, workspaceId = job.workspaceId))
    }
    private fun real(brain: RealBrain, world: World = World(projects = listOf(Project("p1", "Tips", "Splits a bill")), jobs = listOf(Job(1, "p1", "Tips", "a tip app", phase = Phase.PLANNING))), test: suspend TestScope.(Director) -> Unit) = runTest {
        val d = Director(backgroundScope, brain, world, { start + testScheduler.currentTime }); runCurrent(); test(d)
    }

    @Test fun `without the coding model a job waits, says why once, and goes on by itself`() = real(RealBrain(Missing.CODER)) { d ->
        assertEquals("Something is missing.", d.last().text); assertTrue(d.w.items.isEmpty()); assertEquals(Missing.CODER, d.w.jobs[0].waitsFor)
        assertEquals("Waiting for the coding model", d.w.statusLine("p1")); assertTrue("Writes the code" in d.w.report(null)); assertFalse("I'm writing the plan" in d.w.report(null))
    }

    @Test fun `what was missing arrives`() { val brain = RealBrain(Missing.CODER); real(brain) { d ->
        d.pause(1, false); advanceTimeBy(100); assertEquals("said once", 1, d.w.chat.size)
        brain.missing = null; d.arrived(Missing.GITHUB); advanceTimeBy(100); assertTrue(d.w.items.isEmpty())
        d.arrived(Missing.CODER); advanceTimeBy(100); assertEquals(Kind.PLAN, d.w.items.single().kind)
    } }

    @Test fun `a kept app is where the next change starts, and only one change runs at a time`() = real(RealBrain()) { d ->
        d.approve(d.newest(Kind.PLAN).id); advanceTimeBy(100)
        val first = d.newest(Kind.BUILD)
        d.say("Make the buttons bigger in Tips"); advanceTimeBy(5_000); if (d.last().await == Await.CLARIFY) { d.say("Just build it", replyTo = d.last().id); advanceTimeBy(5_000) }
        val next = d.w.jobs.last(); assertEquals("p1", next.projectId)
        assertEquals("the second one waits for your decision", Phase.PLANNING, next.phase); assertTrue("your decision about “Tips”" in d.w.stopped(next)!!)
        d.keep(first.id); advanceTimeBy(100)
        assertEquals("job-1", d.w.projects[0].kept); assertEquals(first.id, d.w.keptBuild(d.w.projects[0])!!.id); assertEquals(Phase.PLAN_READY, d.w.job(next.id)!!.phase)
        d.approve(d.newest(Kind.PLAN).id); advanceTimeBy(100)
        val second = d.newest(Kind.BUILD); d.keep(second.id); assertEquals("job-${next.id}", d.w.projects[0].kept)
        // Taking the decision back also takes the app back to what it was.
        assertTrue(d.canReopen(second.id)); d.reopen(second.id); assertEquals("job-1", d.w.projects[0].kept); assertEquals(first.id, d.w.keptBuild(d.w.projects[0])!!.id)
        d.drop(second.id); assertEquals("job-1", d.w.projects[0].kept)
    }

    @Test fun `what is in the main version on GitHub can't be reopened here`() = real(RealBrain()) { d ->
        d.approve(d.newest(Kind.PLAN).id); advanceTimeBy(100)
        d.replace(d.w.copy(jobs = d.w.jobs.map { it.copy(prNumber = 7, branch = "chorus/job-1") })); val build = d.newest(Kind.BUILD); d.keep(build.id)
        assertFalse(d.canReopen(build.id)); assertNull(d.w.projects[0].kept)
    }

    @Test fun `work from before real builds gets planned again, and made-up builds keep their mark`() {
        val old = World(projects = listOf(Project("p1", "Tips", ""), Project("habit", "Habit App", "")), jobs = listOf(
            Job(1, "p1", "Half done", "x", phase = Phase.WORKING, steps = listOf(Step(1, "Build", "Build", group = 1))), Job(2, "p1", "Built", "y", phase = Phase.REVIEW, steps = listOf(Step(1, "Build", "Build", group = 1))), Job(3, "habit", "Sample", "z", phase = Phase.WORKING, steps = listOf(Step(1, "Build", "Build", group = 1)))),
            items = listOf(Item(10, "p1", 1, Kind.QUESTION, "Pick", ""), Item(11, "p1", 2, Kind.BUILD, "Built is ready", "")))
        val now = old.forReal()
        assertEquals(Phase.PLANNING, now.job(1)!!.phase); assertTrue(now.job(1)!!.steps.isEmpty()); assertFalse(now.item(10)!!.open)
        assertEquals(old.job(2), now.job(2)); assertEquals(old.job(3), now.job(3)); assertTrue(now.madeUp(now.item(11)!!)); assertTrue(now.madeUp(now.job(3)!!))
        assertEquals(now, now.forReal())
    }
}
