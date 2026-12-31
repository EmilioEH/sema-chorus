package com.emilioeh.semachorus

import com.emilioeh.semachorus.ai.*
import com.emilioeh.semachorus.work.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.Instant

/** A change to a real app, from the words in the chat to the build in the Inbox, with a bench that lives in memory. */
class BenchBrainTest {
    @get:Rule val tmp = TemporaryFolder()
    private val app = "emilio/drawing"

    /** The bench: every branch is a map of files, and it does its next move whenever the phone waits. */
    private inner class Benches {
        val branches = linkedMapOf<String, MutableMap<String, String>>(); val jobs = mutableListOf<BenchJob>(); var takes = setOf(app)
        var plan: List<MutableMap<String, String>.() -> Unit> = emptyList(); private val moves = mutableMapOf<String, Int>()
        fun move() { val (name, files) = branches.entries.lastOrNull() ?: return; val n = moves.merge(name, 1, Int::plus)!!; plan.getOrNull(n - 1)?.invoke(files) }
        suspend fun place(want: String, branch: String): BenchPlace? = if (want !in takes) null else object : BenchPlace {
            override val door = object : Door {
                override suspend fun version() = branches[branch]?.hashCode()?.toString()
                override suspend fun files(version: String) = branches.getValue(branch).mapValues { it.key + "@" + it.value }
                override suspend fun read(id: String) = id.substringAfter('@').toByteArray()
                override suspend fun add(path: String, text: String) = branches.getValue(branch).putIfAbsent(path, text) == null
            }
            override suspend fun open(job: BenchJob) { check(branch !in branches); jobs += job; branches[branch] = linkedMapOf("job.json" to Json.encodeToString(job)) }
        }
    }
    private val benches = Benches(); private var clock = 1_000_000_000_000L
    private var missing = listOf<String>(); private val thought = mutableListOf<String>(); private var hold: CompletableDeferred<Unit>? = null
    private fun MutableMap<String, String>.status(state: String, says: String) { this["status.json"] = Json.encodeToString(BenchStatus(state, says, Instant.ofEpochMilli(clock).toString())) }
    private fun MutableMap<String, String>.ask(n: String, model: String) { status("asking", "Trying version 1"); this["ask/$n.json"] = """{"model":"$model","body":{"messages":[{"role":"user","content":"q$n"}]}}""" }
    private fun MutableMap<String, String>.right() { this["result/before.png"] = "old"; this["result/after.png"] = "new"
        this["result/result.json"] = Json.encodeToString(BenchResult(true, listOf("The box keeps its width"), listOf("All 40 of the app's own tests pass"), listOf("Not tried with the phone folded"), listOf(NewFile("a.kt", "x")), "abc", "https://github.com/emilio/sema-bench/releases/1")) }

    private val coder = object : Brain by SampleBrain() { override suspend fun plan(job: Job, world: World) = Plan("small", listOf(Step(1, "x", "x", group = 1)), PlanDoc(emptyList(), emptyList(), "")) }
    private val news = mutableListOf<BenchNews?>()
    private val brain by lazy { BenchBrain(coder, benches::place, { missing }, listOf("Spark.gguf", "Qwen.gguf"), { _, body -> thought += body; hold?.await(); """{"choices":[]}""" }, { null }, { Trouble() }, { null }, tmp.root,
        { clock }, { clock += it; benches.move(); yield() }, { news += it }) }
    private val world = World(projects = listOf(Project("p1", "Drawing", "", repo = app)), welcomed = true)
    private val job = Job(7, "p1", "Text box width", "The text box should keep its width", listOf("When I let go", Fixed.JUST_BUILD, "Not smaller than a finger"), asked = listOf("When does it change?", "Anything else?"))

    @Test fun plansWithoutAModelAndSaysHowLong() = runBlocking {
        val plan = brain.plan(job, world); assertEquals(BenchBrain.BENCH, plan.steps.single().instructions); assertTrue("over an hour" in plan.doc.watchFor); assertTrue(benches.branches.isEmpty())
        benches.takes = emptySet(); assertEquals("another app goes the way it went before", "small", brain.plan(job, world).title); benches.takes = setOf(app)
        assertEquals("small", brain.plan(job, World(projects = listOf(Project("p1", "Tea", "")))).title)
        missing = listOf("Spark"); val e = runCatching { brain.plan(job, world) }.exceptionOrNull() as CantStart; assertTrue("Spark on your phone" in e.message!!)
    }

    private fun planned(j: Job = job) = runBlocking { val p = brain.plan(j, world); j.copy(steps = p.steps, workspaceId = p.workspaceId, phase = Phase.WORKING) }

    @Test fun bringsTheBuildWithItsPictures() = runBlocking {
        benches.plan = listOf({ status("building", "Building Drawing") }, { ask("0001", "Qwen.gguf") }, { ask("0002", "Spark.gguf") }, { right() })
        val j = planned(); val all = brain.work(j.steps[0], j, world).toList(); val built = all.last() as Work.Built
        assertEquals(listOf("Asking GitHub for a computer", "Building Drawing", "Trying version 1"), all.filterIsInstance<Work.Line>().map { it.text })
        assertEquals(listOf("before.png", "after.png"), built.pictures.map { it.substringAfterLast('/') }); assertEquals("new", java.io.File(built.pictures[1]).readText())
        assertEquals(3, built.findings.size); assertFalse(built.findings.last().good); assertTrue(built.install!!.startsWith("https://github.com/")); assertNull("nothing was written to the app", built.prNumber)
        assertEquals(listOf("When does it change? When I let go", "Not smaller than a finger"), benches.jobs.single().answers); assertEquals(job.ask, benches.jobs.single().wish)
        assertEquals("abc", BenchBrain.result(tmp.root, "job-7")!!.base); assertNull(news.last())
    }

    @Test fun aLinkToAnotherSiteIsNotShown() = runBlocking {
        benches.plan = listOf({ this["result/result.json"] = Json.encodeToString(BenchResult(true, app = "https://github.com.example.org/x")); this["result/../../evil.png"] = "x" })
        val j = planned(); val b = brain.work(j.steps[0], j, world).toList().last() as Work.Built; assertNull(b.install); assertTrue(b.pictures.isEmpty())
    }

    @Test fun cutOffItGoesOnWithTheSameJob() = runBlocking {
        benches.plan = listOf({ ask("0001", "Qwen.gguf") }, { right() }); hold = CompletableDeferred()
        val j = planned(); val first = launch(Dispatchers.Default) { brain.work(j.steps[0], j, world).collect() }; while (thought.isEmpty()) delay(5); first.cancelAndJoin(); assertNull(news.last())
        hold = null; val last = brain.work(j.steps[0], j, world).toList().last()
        assertTrue(last is Work.Built); assertEquals(1, benches.branches.size); assertEquals(2, thought.size)
    }

    @Test fun startsAgainWhenTheBenchGaveUpOnThePhone() = runBlocking {
        benches.plan = listOf({ if (benches.branches.size < 3) status("left", "The phone didn't answer") else right() }); val j = planned()
        assertTrue(brain.work(j.steps[0], j, world).toList().last() is Work.Built); assertEquals(3, benches.branches.size); assertEquals(1, benches.jobs.distinct().size)
    }

    @Test fun aWrongChangeIsNotBroughtAsABuild() = runBlocking {
        benches.plan = listOf({ this["result/result.json"] = Json.encodeToString(BenchResult(false, listOf("the box still jumps back"), open = listOf("Five versions were tried"))) }); val j = planned()
        val s = brain.work(j.steps[0], j, world).toList().last() as Work.Stuck; assertEquals("The box still jumps back.", s.broke); assertTrue("Five versions were tried." in s.why)
        // Trying again is a new job, not the old answer once more.
        brain.work(j.steps[0], j, world).toList(); assertEquals(2, benches.branches.size)
    }

    @Test fun throughTheWholeApp() = runBlocking {
        benches.plan = listOf({ status("building", "Building Drawing") }, { ask("0001", "Qwen.gguf") }, { right() })
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        val talks = object : Brain by brain { override suspend fun reply(said: Msg, world: World) = Reply("", does = Does.Start("p1")); override suspend fun nextQuestion(job: Job, world: World): Question? = null }
        val d = Director(scope, talks, world); d.say("Make the text box keep its width", "p1")
        suspend fun item(kind: Kind) = withTimeout(5_000) { d.world.map { w -> w.items.firstOrNull { it.kind == kind && it.open } }.filterNotNull().first() }
        d.approve(item(Kind.PLAN).id); val build = item(Kind.BUILD)
        assertEquals(2, build.pictures.size); assertNotNull(build.install); assertFalse(d.world.value.madeUp(build))
        // "Change something" is a new job for the bench, with your words in it.
        d.fix(build.id, "A bit wider"); withTimeout(5_000) { d.world.first { w -> w.items.count { it.kind == Kind.BUILD } == 2 } }
        assertTrue("A bit wider" in benches.jobs.last().answers.last())
        val second = item(Kind.BUILD); d.keptOnGitHub(second.id, "https://github.com/emilio/drawing/pull/9"); val w = d.world.value
        assertEquals(Phase.DONE, w.jobs.single().phase); assertFalse(d.canReopen(second.id)); assertTrue("until you merge it" in w.chat.last().text); scope.cancel()
    }

    @Test fun aPlanFromAnotherAiWaitsForYourStart() = runBlocking {
        val text = """{"wish":"The handles on a text box should make it wider","repo":"Emilio/Drawing","commit":"ac5","steps":[{"goal":"Pulling a corner changes the box only.","file":"Item.kt","lines":"4-9","change":"x"}],"tests":[{"name":"The letters stay","do":[],"then":[]}]}"""
        assertNull(Handed.read("a", "[]")); assertNull(Handed.read("a", text.replace("Emilio/Drawing", "../x"))); assertNull(Handed.read("a", text.replace("\"goal\"", "\"gaol\"")))
        benches.plan = listOf({ right() }); val scope = CoroutineScope(Dispatchers.Default + SupervisorJob()); val d = Director(scope, brain, world)
        repeat(2) { d.handed(Handed.read("plans/handles.json@b1", text)!!) }; delay(100)
        val w = d.world.value; assertEquals("once, in the project that is there", 1, w.jobs.size); assertEquals("p1", w.jobs[0].projectId); assertTrue(benches.jobs.isEmpty())
        val item = w.items.single(); assertEquals(Kind.PLAN, item.kind); assertTrue("The letters stay" in w.jobs[0].plan!!.watchFor)
        d.decide(item.id, "Keep the smallest width"); val again = withTimeout(5_000) { d.world.map { x -> x.items.firstOrNull { it.open && it.id != item.id } }.filterNotNull().first() }
        assertEquals(listOf("Pulling a corner changes the box only.", "Your change: Keep the smallest width"), d.world.value.jobs[0].plan!!.youGet)
        d.approve(again.id); withTimeout(5_000) { d.world.first { x -> x.items.any { it.kind == Kind.BUILD } } }
        assertEquals("ac5", benches.jobs.single().plan!!["commit"]!!.jsonPrimitive.content); assertEquals(listOf("Keep the smallest width"), benches.jobs.single().answers); scope.cancel()
    }
}
