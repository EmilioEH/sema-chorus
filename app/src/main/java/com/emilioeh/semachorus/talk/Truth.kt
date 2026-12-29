package com.emilioeh.semachorus.talk

import com.emilioeh.semachorus.*

/**
 * Questions that the saved work answers completely: is it done, why does it wait, what did the check find. Gemma knew
 * the facts and still drew the wrong conclusion from them ("the bars are too dark, so it's ready to try"). So here the
 * model only says which question it is, and which job it is about. The app writes the answer.
 */
enum class Asks(val says: String) {
    DONE("Whether something is done, good to go or ready, how far it is, how it is going or what is left."),
    WAITING("Why something waits, stands still or isn't running, what is holding it up, or what Sema needs the user for."),
    FOUND("What Sema or the check found in a build, or whether something is wrong or broken in it."),
    CHANGED("What was already done or changed in a job or a build."),
    TIME("How long something takes or took, or when it will be ready."),
    KEEP("What happens when the user keeps a build, or how to keep one."),
    DROP("What happens when the user throws a build away, or how to do that."),
    START("What happens after the user presses Start."),
    APP("What this app, Sema Chorus, is or does."),
    NAME("What the name Sema or Sema Chorus means."),
    CAN("What Sema can do for the user."),
    REAL("Whether the work, the builds or the apps are real."),
    PRIVATE("Whether anyone else can see this, whether anything leaves the phone or goes online, or where the AI, the builds or the apps run."),
    PUSHED("Whether something was pushed, saved or sent to GitHub."),
    OTHER("Something else: an opinion, a comparison, a choice, how a part works, or anything that is not in this list."),
}

object Truth {
    private val order = Asks.entries
    /** The questions about one job need a clear winner. A wrong answer is worse than Gemma's own words. */
    const val SURE = .75f
    private const val SURE_ENOUGH = .6f
    fun letters() = "ABCDEFGHIJKLMNO"

    /** Which question is it? Short on purpose: no facts are needed for this, so the phone reads it fast. */
    fun pick(said: Msg, world: World) = Prompts.turn("system", "You sort questions that a user asks Sema. Sema lives in Sema Chorus, an app that plans, builds and checks small apps for the user.") +
        Prompts.turn("user", "The user's projects: ${world.projects.take(8).joinToString("; ") { p -> p.name + world.jobsOf(p.id).filter { it.live }.takeLast(3).joinToString(", ") { it.title }.let { if (it.isEmpty()) "" else " ($it)" } }.ifEmpty { "none" }}.\n" +
            before(said, world) + "The user asks: ${Prompts.plain(said.text, 600)}\n\nWhat does the user want to know?\n" + order.mapIndexed { i, a -> "${letters()[i]}. ${a.says}" }.joinToString("\n") + "\nAnswer with one letter.") + Prompts.ANSWER

    private fun before(said: Msg, world: World) = (world.item(said.aboutItem)?.let { "On the screen: ${it.title}\n" } ?: "") + (world.chat.lastOrNull { it.id < said.id && !it.mine }?.let { "Sema said before: ${Prompts.plain(it.text, 200)}\n" } ?: "")

    private val comparing = Regex("\\b(difference|different|compare|versus|vs|which (one|is|size)|better|pick|choose|prefer)\\b", RegexOption.IGNORE_CASE)
    fun decide(said: Msg, likely: List<Float>): Asks = if (comparing.containsMatchIn(said.text)) Asks.OTHER else likely.indices.maxBy { likely[it] }.let { if (likely[it] >= if (order[it] <= Asks.TIME) SURE else SURE_ENOUGH) order[it] else Asks.OTHER }

    /** Which job? Only asked when your words name none of them. The last two are "all of it" and "none of these". */
    fun pickJob(said: Msg, world: World, jobs: List<Job>) = Prompts.turn("user", before(said, world) + "The user asks: ${Prompts.plain(said.text, 600)}\n\nWhich of these is the question about?\n" +
        jobs.mapIndexed { i, j -> "${letters()[i]}. ${j.title}: ${Prompts.plain(j.ask, 120)} (${world.project(j.projectId)?.name})" }.joinToString("\n") + "\n${letters()[jobs.size]}. All the work, or what Sema is doing right now.\n${letters()[jobs.size + 1]}. Something that isn't in this list.\nAnswer with one letter.") + Prompts.ANSWER

    /** Words that ask about work without saying which. */
    private val general = setOf("check", "checked", "found", "find", "build", "built", "step", "plan", "finish", "finished", "done", "ready", "wait", "waiting", "wrong", "broken", "broke", "left", "still", "going", "coming", "along", "thing", "stuff", "work", "working", "work", "today", "going", "happen", "happened", "happening", "change", "changed", "take", "took", "long", "need", "want", "where", "when", "have", "does", "running", "nothing", "stopped", "stuck", "there", "about", "anything", "something", "everything", "already", "yet", "first", "last", "next", "more", "whats", "hows", "whys", "tell", "said", "show", "much", "many", "project", "version", "newest", "right", "really", "actually", "sema", "chorus", "should", "would", "could", "will", "been", "start", "started", "making", "make", "made", "problem", "issue", "bug", "error", "latest", "fail", "failed", "break", "crash", "crashed", "weird", "problems", "pass", "passed", "yesterday", "earlier", "other", "again", "before", "arent", "isnt", "dont", "doesnt", "didnt", "hasnt", "havent", "wasnt", "aren", "doesn", "didn", "hasn", "haven", "doing", "good", "status", "holding", "blocking", "supposed", "step", "until", "just", "whole", "please", "again", "into", "stop", "mess", "messed", "keep", "kept", "close", "open", "feel", "like", "look", "many", "this", "here", "page", "app").map { it.removeSuffix("s") }.toSet()

    /** Your words say which job they are about. */
    fun names(said: Msg, world: World) = world.item(said.aboutItem) == null && (Prompts.words(said.text) - general).isNotEmpty() && !jobs(said, world).isNullOrEmpty()

    /** The jobs your words are about. Null when your words name something that matches none of them. */
    fun jobs(said: Msg, world: World): List<Job>? {
        val mine = Prompts.words(said.text)
        // What is on the screen wins, unless you name another job.
        if (world.item(said.aboutItem) != null) return world.jobs.filter { said.text.contains(it.title, ignoreCase = true) }.takeIf { it.size == 1 } ?: here(said, world)
        val named = world.projects.filter { said.text.contains(it.name, ignoreCase = true) || (mine intersect (Prompts.words(it.name) - general)).isNotEmpty() }
        val other = mine - general - named.flatMap { Prompts.words(it.name) }.toSet()
        val scores = world.jobs.associateWith { j -> (other intersect (Prompts.words(j.title + " " + j.ask + " " + world.items.filter { it.jobId == j.id }.joinToString(" ") { i -> i.title + " " + i.findings.joinToString(" ") { it.text } }) - general)).size }
        val best = scores.filter { (j, s) -> s > 0 && (named.isEmpty() || named.any { it.id == j.projectId }) }.let { all -> all.values.maxOrNull()?.let { m -> all.filterValues { it == m }.keys } }.orEmpty()
        fun live(all: Collection<Job>) = all.filter { it.live }.ifEmpty { all.toList().takeLast(1) }
        if (best.isNotEmpty()) return live(best)
        if (named.isNotEmpty()) return live(named.flatMap { world.jobsOf(it.id) })
        if ((mine - general).isNotEmpty()) return null
        // "Are you still working?" is about Sema, not about the last thing you talked about.
        if (said.aboutItem == null && said.projectId == null && Regex("\\b(you|u|anything|nothing|everything|something)\\b", RegexOption.IGNORE_CASE).containsMatchIn(said.text) && !Regex("\\b(it|that|this|they|them|those|these)\\b", RegexOption.IGNORE_CASE).containsMatchIn(said.text)) return all(world)
        return here(said, world)
    }

    /** "My budget app", and there is none. */
    fun unknownApp(said: Msg, world: World) = Regex("\\bmy ([a-z]{4,}) (app|project)\\b", RegexOption.IGNORE_CASE).find(said.text)?.groupValues?.get(1)?.let { n -> world.projects.none { (Prompts.words(it.name + " " + it.about) intersect Prompts.words(n)).isNotEmpty() } } == true

    /** What Sema is doing right now, or what was paused. Empty means the whole overview. */
    fun all(world: World) = listOfNotNull(world.jobs.firstOrNull { j -> j.steps.any { it.state == StepState.WORKING } } ?: world.jobs.firstOrNull { it.live && it.paused } ?: world.jobs.firstOrNull { it.live && it.working })
    private val lastBuild = Regex("\\b(last|latest|newest|new) build\\b", RegexOption.IGNORE_CASE)

    /** "Which one would you pick?" about a choice on the screen. The model picks, and the reason is the one that was saved with it. */
    fun choice(said: Msg, world: World) = world.item(said.aboutItem)?.takeIf { it.open && it.options.size > 1 && (it.kind == Kind.PICK || it.kind == Kind.QUESTION) }
    private val prefers = Regex("\\b(pick|choose|recommend|prefer|like|better|best|favou?rite|go with|would you|which)\\b", RegexOption.IGNORE_CASE)
    private val compares = Regex("\\b(difference|different|compare|versus|vs|downsides?|catch|pros|cons|trade.?offs?)\\b", RegexOption.IGNORE_CASE)
    fun compares(text: String) = compares.containsMatchIn(text)
    fun prefers(text: String) = prefers.containsMatchIn(text) && !compares(text)
    fun pickOption(item: Item) = Prompts.turn("user", "${item.title}\n${item.body}\n\nWhich is best for most people?\n" + item.options.mapIndexed { i, o -> "${letters()[i]}. ${o.label}: ${o.detail}" }.joinToString("\n") + "\nAnswer with one letter.") + Prompts.ANSWER
    fun prefer(o: Option, item: Item) = "I'd go with “${o.label}”. ${item.body} It's your call, though."

    /** What "it" is: the build on the screen, the project you are in, or what was talked about last. */
    fun here(said: Msg, world: World): List<Job> {
        world.item(said.aboutItem)?.let { i -> world.job(i.jobId)?.let { return listOf(it) } }
        val last = world.chat.lastOrNull { it.id < said.id && !it.mine }
        if (said.projectId == null) world.item(last?.opens)?.let { i -> world.job(i.jobId)?.let { return listOf(it) } }
        val project = said.projectId ?: last?.projectId ?: return emptyList()
        return world.jobsOf(project).let { all -> all.filter { it.live }.ifEmpty { all.takeLast(1) } }
    }

    private fun dot(s: String) = s.trim().let { if (it.isEmpty() || it.last() in ".?!”") it else "$it." }
    private fun World.need(j: Job) = items.lastOrNull { it.jobId == j.id && it.open }
    private fun World.builds(j: Job) = items.filter { it.jobId == j.id && it.kind == Kind.BUILD }

    /** Where one job is, and what moves it on. Every sentence comes from one saved thing. */
    fun state(j: Job, w: World): String {
        val item = w.need(j)
        val done = j.steps.count { it.state == StepState.DONE }
        val far = "$done of ${j.steps.size} steps ${if (done == 1) "is" else "are"} done"
        val now = j.steps.firstOrNull { it.state == StepState.WORKING }
        val stops = when { w.trouble.hot -> "The phone is too hot, so all work is paused until it cools down. "; w.trouble.lowBattery -> "The battery is low, so all work is paused. "; else -> "" }
        return when {
            j.phase == Phase.DROPPED -> "You threw that one away."
            j.phase == Phase.DONE -> if (w.builds(j).any { !it.open }) "It's finished, and you kept the build." else "It's finished."
            j.phase == Phase.ASKING -> w.chat.lastOrNull { it.awaitJob == j.id && it.await != null }.let { q -> "It waits for your answer before I write the plan." + (q?.let { " I asked: “${(it.asks ?: it.text).trim()}”" } ?: "") }
            item?.kind == Kind.PLAN -> "Nothing is built yet. The plan is ready, with ${j.steps.size} steps. Read it in the Inbox and press Start, and I'll begin."
            item?.kind == Kind.STUCK -> "$far, and then I got stuck. " + (if (item.broke.isEmpty()) dot(item.title) else "${item.broke} ${item.next}") + " It's in the Inbox."
            item?.kind == Kind.BUILD -> "Build ${buildName(item.build)} is made, and it waits in the Inbox for you to try. " + problems(item).let { if (it.isEmpty()) "The check found no problems." else "The check found ${count(it.size)}: ${list(it)}" }
            item != null -> "It's waiting on a choice from you, in the Inbox. ${item.title.trimEnd('.', ' ')}${if (item.title.endsWith("?") || item.options.isEmpty()) "" else ":"} ${choices(item)}".trim() + " $far."
            j.phase == Phase.PLANNING -> if (j.paused) "It's paused, before the plan was written. Say “continue” and I'll go on." else "${stops}I'm writing the plan for it."
            j.paused -> "It's paused. $far. Say “continue” and I'll go on."
            now != null -> "$far, and I'm on “${now.title}”."
            stops.isNotEmpty() -> "$stops$far."
            w.othersTurn(j) -> "$far. It's next in line, because the phone does one job at a time."
            else -> "$far. Next is “${j.steps.firstOrNull { it.state == StepState.QUEUED }?.title ?: "the end"}”."
        }
    }
    private fun choices(i: Item) = i.options.joinToString(" or ") { o -> o.label + if (o.detail.isBlank()) "" else " (" + o.detail.trim().trimEnd('.').split(". ").joinToString(", ") { soft(it) } + ")" }.let { if (it.isEmpty()) "" else "$it." }
    /** "Saves 2 taps" in the middle of a sentence. "GitHub" stays as it is. */
    private fun soft(s: String) = if (s.substringBefore(' ').drop(1).any { it.isUpperCase() }) s else s.replaceFirstChar { it.lowercaseChar() }
    private fun problems(i: Item) = i.findings.filter { it.problem }.map { it.text }
    private fun count(n: Int) = if (n == 1) "1 problem" else "$n problems"
    private fun list(all: List<String>) = all.joinToString(" ") { dot(it) }

    private fun named(j: Job, w: World) = "“${j.title}” in ${w.project(j.projectId)?.name}"
    /** One job gets its state. Several get a line each, so nothing is left out. */
    private fun states(jobs: List<Job>, w: World, one: (Job) -> String) = if (jobs.size == 1) one(jobs[0]) else jobs.takeLast(3).joinToString("\n") { "“${it.title}”: ${one(it)}" }

    private fun found(j: Job, w: World): String {
        w.need(j)?.takeIf { it.kind == Kind.STUCK && it.broke.isNotEmpty() }?.let { return "${it.broke} ${it.why} ${it.next}" }
        val build = w.builds(j).lastOrNull() ?: return "Nothing was checked yet, because there's no build of ${named(j, w)} so far. ${state(j, w)}"
        val bad = problems(build); val fine = build.findings.filter { !it.problem }.map { it.text }
        return (if (bad.isEmpty()) "The check found no problems in build ${buildName(build.build)}." else "The check found ${count(bad.size)} in build ${buildName(build.build)}: ${list(bad)}") +
            (if (fine.isEmpty()) "" else " What it saw besides that: ${list(fine)}") +
            (if (!build.open) " ${dot(build.outcome!!)}" else if (bad.isNotEmpty() && build.fix != null) " Tap “${build.fix}” on the build and I'll do that first, or try it as it is." else " It's in the Inbox, ready for you to try.")
    }

    private fun changed(j: Job, w: World): String {
        val log = j.steps.filter { it.state == StepState.DONE && it.short != "Plan" }.flatMap { it.log }
        return if (log.isEmpty()) "Nothing is changed yet in ${named(j, w)}. ${state(j, w)}" else "So far in ${named(j, w)}: ${list(log.takeLast(5))}"
    }

    const val APP = "It's this app. You tell me what you want, it gets planned, built and checked, and then you try it and decide what stays. The thinking happens on your phone. Building and testing are meant to run on GitHub, but that isn't connected yet, so the builds you see now are samples."
    const val NAME = "Sema is Greek for signal. Sema Chorus is what happens when one signal isn't enough: several agents, each with its own part, on one app."
    const val REAL = "Only my side of the talking is real. The plans, steps and builds in this version are made-up samples, so there's no app to install yet."
    const val PRIVATE = "What you say stays on this phone, and my thinking happens here too. Later, building and testing apps is meant to run on GitHub, but that isn't connected yet."
    const val PUSHED = "No. GitHub isn't connected in this version, so nothing was pushed or saved there."
    const val KEEP = "Open the build in the Inbox and press Keep it. Then it's part of the project. You can reopen that choice until something new gets built on it."
    const val DROP = "The project stays as it was before that build. You throw it away on the build's page in the Inbox, and you can reopen that choice until something new gets built. If you tell me what was off, I'll try another way."
    const val START = "I do the steps one after another. If something is yours to decide, I stop and ask in the Inbox. At the end there's a build for you to try."
    const val CAN = "Tell me about an app you'd like, or what bugs you in one you have. I ask a question or two, write a plan, and change it until you're happy with it. In this version the builds after that are samples."

    /** Null when the saved work doesn't answer it, and Gemma should. */
    fun answer(asks: Asks, jobs: List<Job>?, said: Msg, w: World): String? = when (asks) {
        Asks.OTHER -> null
        Asks.APP -> APP
        Asks.NAME -> NAME
        Asks.REAL -> REAL
        Asks.PRIVATE -> PRIVATE
        Asks.PUSHED -> PUSHED
        Asks.KEEP -> KEEP
        Asks.DROP -> DROP
        Asks.START -> START
        Asks.CAN -> CAN
        else -> when {
            // "Any problems with the last build?" says which one it is.
            (jobs?.isEmpty() == true || lastBuild.containsMatchIn(said.text)) && (asks == Asks.FOUND || asks == Asks.CHANGED) && w.items.any { it.kind == Kind.BUILD } -> w.items.filter { it.kind == Kind.BUILD && (said.projectId == null || it.projectId == said.projectId) }.maxByOrNull { it.at }?.let { w.job(it.jobId) }?.let { "The last build is ${named(it, w)}. " + if (asks == Asks.FOUND) found(it, w) else changed(it, w) } ?: w.report(said.projectId)
            jobs == null -> "I don't see that in your projects. " + w.report(said.projectId)
            jobs.isEmpty() -> w.report(said.projectId)
            asks == Asks.FOUND -> states(jobs, w) { found(it, w) }
            asks == Asks.CHANGED -> states(jobs, w) { changed(it, w) }
            asks == Asks.TIME -> "I can't say how long, because I don't keep track of time yet. " + states(jobs, w) { state(it, w) }.let { if (jobs.size > 1) "\n$it" else it }
            else -> {
                val yesNo = asks == Asks.DONE && jobs.size == 1 && jobs[0].live && Regex("^(so |ok |hey |and )*(is|are|did|have|has|was|were)\\b.*\\b(done|finish(ed)?|ready|built|made|complete[d]?|good to go|over)\\b", RegexOption.IGNORE_CASE).containsMatchIn(said.text.trim())
                (if (!yesNo) "" else if (jobs[0].phase == Phase.REVIEW) "Almost. " else "Not yet. ") + states(jobs, w) { state(it, w) }
            }
        }
    }
}
