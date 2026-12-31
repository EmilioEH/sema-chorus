package com.emilioeh.semachorus.ai

import com.emilioeh.semachorus.*
import com.emilioeh.semachorus.work.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.io.File

/**
 * Changes one of your real apps. The thinking is done here, by the models on this phone. A computer at GitHub, the
 * bench, builds the app, tries it out and asks. See docs/bridge.md. Everything else goes to [coder].
 */
class BenchBrain(
    private val coder: Brain,
    /** The bench for a new job of this app, or null when no bench can build it. */
    private val benchFor: suspend (app: String, branch: String) -> BenchPlace?,
    /** The models that this work needs and that aren't on the phone, by name. */
    private val missing: () -> List<String>,
    private val models: List<String>,
    private val think: suspend (model: String, body: String) -> String,
    private val holds: () -> String?,
    private val trouble: () -> Trouble,
    private val refused: (Throwable) -> String?,
    private val folder: File,
    private val now: () -> Long = System::currentTimeMillis,
    private val pause: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) },
    /** What is going on, or null when nothing is. */
    private val news: (BenchNews?) -> Unit = {},
) : Brain by coder {

    override suspend fun plan(job: Job, world: World): Plan {
        val app = appOf(job, world) ?: return coder.plan(job, world)
        // Until you kept or dropped it, a job stays with the way it started.
        if (benchFor(app, "chorus/bench-look") == null) return coder.plan(job, world)
        ready()
        val name = world.project(job.projectId)!!.name
        return Plan(
            job.title,
            steps(name),
            job.plan?.takeIf { job.handed != null }?.let { it.copy(youGet = it.youGet.filterNot { g -> g.startsWith(ALSO) } + job.answers.map { a -> "$ALSO $a" }) } ?: PlanDoc(listOf("A build of $name with your change, to install", "Pictures of before and after", "$name's own tests, run on GitHub"),
                listOf("Nothing goes into $name itself until you say so."), LONG),
            workspaceId = job.workspaceId ?: "job-${job.id}",
        )
    }

    override fun work(step: Step, job: Job, world: World): Flow<Work> {
        val app = appOf(job, world)
        if (app == null || job.steps.none { it.instructions == BENCH }) return coder.work(step, job, world)
        return channelFlow {
            // "Change something" adds a step for the words and one for the build. The words are in the job already.
            if (step.instructions != BENCH && step.short == "Fix") { send(Work.Done); return@channelFlow }
            ready()
            val home = File(folder, job.workspaceId ?: "job-${job.id}").apply { mkdirs() }
            val said = LinkedHashSet<String>()
            fun tell(n: BenchNews) {
                news(n)
                val line = n.waits?.let { "Waiting: $it" } ?: n.says.ifBlank { null }
                // The same line twice in a row says nothing new.
                if (line != null && said.lastOrNull() != line) { said.remove(line); said += line; trySendBlocking(Work.Line(line)) }
            }
            trySendBlocking(Work.Line("Asking GitHub for a computer"))
            try {
                var ending: Ending = Ending.Left; var tries = 0
                while (ending == Ending.Left && tries++ < 3) ending = once(app, job, home, ::tell)
                when (val end = ending) {
                    is Ending.Finished -> if (end.result.right) send(built(end, job, home)) else send(notRight(end.result, step))
                    is Ending.Failed -> send(Work.Stuck("Stuck on “${job.title}”", sentence(end.why), "GitHub builds the app and tries it out, and that didn't get to its end. Nothing in the app itself has changed.", "Try it again. If it stops at the same place, tell me and we'll look at another way."))
                    Ending.Left -> send(Work.Stuck("Stuck on “${job.title}”", "GitHub's computer waited too long for this phone, three times.", "It asks questions that only the models on this phone answer, so the phone has to stay awake for it.", "Plug the phone in, and try it again."))
                }
            } finally { news(null) }
        }
    }

    /** One job on the bench, from where it was. */
    private suspend fun once(app: String, job: Job, home: File, tell: (BenchNews) -> Unit): Ending {
        val at = File(home, "branch"); val answers = File(home, "answers")
        val branch = at.takeIf { it.exists() }?.readText()?.trim()?.ifEmpty { null } ?: "chorus/bench-${job.id}-${now() / 1000}".also { answers.deleteRecursively(); at.writeText(it) }
        val place = benchFor(app, branch) ?: throw IllegalStateException("I can't find the computer that builds this app any more.")
        val started = File(home, "started")
        if (!started.exists() || started.readText() != branch) { place.open(wish(app, job)); started.writeText(branch) }
        val end = Bench(place.door, answers, think, holds, trouble, now, pause, refused, tell).run()
        at.delete(); answers.deleteRecursively()
        return end
    }

    private fun wish(app: String, job: Job): BenchJob {
        val asked = job.asked.zip(job.answers).map { (q, a) -> "$q $a" } + job.answers.drop(job.asked.size)
        return BenchJob(app = app, wish = job.ask, answers = asked.filter { !it.endsWith(Fixed.JUST_BUILD) }, models = models, plan = job.handed?.let { runCatching { Json.parseToJsonElement(it) as? JsonObject }.getOrNull() })
    }

    private fun built(end: Ending.Finished, job: Job, home: File): Work.Built {
        val r = end.result
        File(home, RESULT).writeText(Json.encodeToString(r))
        val pictures = end.pictures.toSortedMap(compareBy<String>({ it.filter(Char::isDigit).toIntOrNull() ?: 0 }, { if (it.startsWith("before")) 0 else 1 }, { it }))
            .filterKeys { Regex("(before|after)(-\\d+)?\\.png").matches(it) }.map { (name, bytes) -> File(home, name).apply { writeBytes(bytes) }.absolutePath }
        val findings = r.says.map { Finding(it, good = true) } + r.checked.map { Finding(it, good = true) } + r.open.map { Finding(it) }
        return Work.Built("Built and tried on GitHub", findings, null, realBuild = true, workspaceId = job.workspaceId, pictures = pictures, install = r.app.takeIf { it.startsWith("https://github.com/") })
    }

    private fun notRight(r: BenchResult, step: Step) = Work.Stuck("I couldn't get it right", r.says.firstOrNull()?.let(::sentence) ?: "I tried several ways, and none of them did what you asked.",
        "I only bring you a change that did the right thing when it was tried. ${(r.says.drop(1) + r.open).joinToString(" ") { sentence(it) }}".trim(), "Say it in other words, or make it smaller, and I'll start over with that.")
    private fun sentence(s: String) = s.trim().replaceFirstChar { it.uppercase() }.let { if (it.lastOrNull() in listOf('.', '!', '?')) it else "$it." }

    private fun appOf(job: Job, world: World) = world.project(job.projectId)?.takeIf { !world.isSample(it.id) }?.repo
    private fun ready() { val m = missing(); if (m.isNotEmpty()) throw CantStart(Missing.CODER, "To change an app of yours, I need ${m.joinToString(" and ")} on your phone. Open Settings and tap “Writes the code” to download ${if (m.size == 1) "it" else "them"}. I'll go on by myself once ${if (m.size == 1) "it's" else "they're"} there.") }

    companion object {
        /** Marks the step that the bench does. */
        const val BENCH = "bench"
        fun steps(app: String) = listOf(Step(1, "Change", "Write the change, build $app and try it out", Hat.BUILDER, 1, instructions = BENCH))
        private const val ALSO = "Your change:"
        const val LONG = "This takes from 20 minutes to over an hour. Plug the phone in and leave Sema open in the background. We can talk while GitHub builds."
        private const val RESULT = "result.json"
        /** What the bench brought back for this job, while it waits for your decision. */
        fun result(folder: File, workspaceId: String): BenchResult? = File(File(folder, workspaceId), RESULT).takeIf { it.exists() }?.let { runCatching { Json { ignoreUnknownKeys = true }.decodeFromString<BenchResult>(it.readText()) }.getOrNull() }
    }
}

/** Where a job goes. */
interface BenchPlace { val door: Door; suspend fun open(job: BenchJob) }
