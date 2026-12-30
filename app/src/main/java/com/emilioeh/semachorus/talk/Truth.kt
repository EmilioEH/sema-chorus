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
    private val general = setOf("them", "they", "then", "none", "turn", "some", "these", "those", "phone", "four", "three", "check", "checked", "found", "find", "build", "built", "step", "plan", "finish", "finished", "done", "ready", "wait", "waiting", "wrong", "broken", "broke", "left", "still", "going", "coming", "along", "thing", "stuff", "work", "working", "work", "today", "going", "happen", "happened", "happening", "change", "changed", "take", "took", "long", "need", "want", "where", "when", "have", "does", "running", "nothing", "stopped", "stuck", "there", "about", "anything", "something", "everything", "already", "yet", "first", "last", "next", "more", "whats", "hows", "whys", "tell", "said", "show", "much", "many", "project", "version", "newest", "right", "really", "actually", "sema", "chorus", "should", "would", "could", "will", "been", "start", "started", "making", "make", "made", "problem", "issue", "bug", "error", "latest", "fail", "failed", "break", "crash", "crashed", "weird", "problems", "pass", "passed", "yesterday", "earlier", "other", "again", "before", "arent", "isnt", "dont", "doesnt", "didnt", "hasnt", "havent", "wasnt", "aren", "doesn", "didn", "hasn", "haven", "doing", "good", "status", "holding", "blocking", "supposed", "step", "until", "just", "whole", "please", "again", "into", "stop", "mess", "messed", "keep", "kept", "close", "open", "feel", "like", "look", "many", "this", "here", "page", "app").map { it.removeSuffix("s") }.toSet()

    /** Your words say which job they are about. */
    fun names(said: Msg, world: World) = world.item(said.aboutItem) == null && (Prompts.words(said.text) - general).isNotEmpty() && !jobs(said, world).isNullOrEmpty()

    /** The jobs your words are about. Null when your words name something that matches none of them. */
    fun jobs(said: Msg, world: World): List<Job>? {
        val mine = Prompts.words(said.text)
        // What is on the screen wins, unless you name another job.
        if (world.item(said.aboutItem) != null) return world.jobs.filter { said.text.contains(it.title, ignoreCase = true) }.takeIf { it.size == 1 } ?: here(said, world)
        val named = world.projects.filter { said.text.contains(it.name, ignoreCase = true) || (mine intersect (Prompts.words(it.name) - general)).isNotEmpty() }
        val other = mine - general - named.flatMap { Prompts.words(it.name) }.toSet()
        // Its name and your request say what a job is about. What the check found in it only helps when those say nothing.
        val scores = world.jobs.associateWith { j -> 4 * (other intersect (Prompts.words(j.title + " " + j.ask) - general)).size + (other intersect (Prompts.words(world.items.filter { it.jobId == j.id }.joinToString(" ") { i -> i.title + " " + i.findings.joinToString(" ") { it.text } }) - general)).size }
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
            w.stopped(j) != null -> (if (j.steps.isEmpty()) "" else "$far. ") + w.stopped(j)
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

    const val APP = "It's this app. You tell me what you want, I plan it, build it and check it, and then you try it and decide what stays. The thinking and the coding happen on your phone. If a project lives on GitHub, the change goes there, and it only gets into the main version when you keep it."
    const val NAME = "Sema is Greek for signal. Sema Chorus is what happens when one signal isn't enough: several agents, each with its own part, on one app."
    private const val NO_CODER = "I need the model that writes the code first. You can download it in Settings, under “Writes the code”."
    private fun real(jobs: List<Job>?, said: Msg, w: World, can: Able): String {
        val about = jobs.orEmpty().ifEmpty { w.jobs.filter { said.projectId == null || it.projectId == said.projectId } }
        val fake = about.filter { w.madeUp(it) }
        return when {
            about.isNotEmpty() && fake.size == about.size && about.all { w.isSample(it.projectId) } -> "No, that's a sample. The projects that came with the app are made up, so you can look around. What I build for you in a project of your own is real."
            about.isNotEmpty() && fake.size == about.size -> "No, that one is made up. It's from before I could really build. Ask me again, and I'll make it for real."
            fake.isEmpty() && w.items.any { it.realBuild } -> "Yes, it's real. I wrote the files on this phone, and you can open the app and use it."
            else -> "What I build in your own projects is real: real files, and an app you can open. Only the sample projects are made up."
        } + if (can.code) "" else " $NO_CODER"
    }
    private fun private(can: Able) = (if (can.online) "The thinking and coding happen on this phone, and your chats and projects stay here. When I look something up, only the search words leave. They go to Parallel, a search service that may keep them, or to Google for questions about Android code. You see which words they were. " else "What you say stays on this phone, and the thinking and coding happen here too. ") + if (can.github) "The one thing that leaves${if (can.online) " besides that" else ""} is for projects that live on GitHub: the changed files go there, with a short note on what changed." else "Nothing ${if (can.online) "else " else ""}leaves it unless you connect GitHub. Then the changed files of projects that live there go to GitHub, and nothing else."
    private fun pushed(jobs: List<Job>?, said: Msg, w: World): String {
        val there = (jobs.orEmpty().ifEmpty { w.jobs.filter { said.projectId == null || it.projectId == said.projectId } }).filter { it.prNumber != null }.takeLast(3)
        return if (there.isEmpty()) "No. Nothing was pushed or saved on GitHub." else there.joinToString("\n") { "“${it.title}” is on GitHub as change #${it.prNumber}. " + when (it.phase) { Phase.DONE -> "You kept it, so it's in the main version."; Phase.DROPPED -> "You threw it away, so it never got into the main version."; else -> "It isn't in the main version. That happens when you keep it." } }
    }
    private fun keep(said: Msg, w: World) = "Open the build in the Inbox and press Keep it. " + if (w.project(said.projectId)?.repo != null) "Then the change goes into the main version on GitHub." else "Then it's your app, and you open it from its project page. You can reopen that choice until something new gets built on it."
    const val DROP = "The project stays as it was before that build. You throw it away on the build's page in the Inbox. If you tell me what was off, I'll try another way."
    const val START = "I do the steps one after another. If something is yours to decide, I stop and ask in the Inbox. At the end there's a build for you to try."
    private fun can(can: Able) = "Tell me about an app you'd like, or what bugs you in one you have. I ask a question or two and write a plan. Then I build it: a small app that opens right here, or a change to a project of yours on GitHub." + if (can.code) "" else " $NO_CODER"

    private val work = Regex("\\b(builds?|plans?|steps?|inbox|keep|throw|start|github|download|model|settings|wait(ing)?|finished|done)\\b", RegexOption.IGNORE_CASE)
    /** "Should I keep it or ask for a fix?" is about the work and not about how an app should be. */
    fun aboutTheWork(text: String) = work.containsMatchIn(text)

    private val idle = Regex("\\b(nothing|anything|something)('s| is)? (building|running|happening|going on|being (built|made))\\b|\\bwhat are (you|u|we) (building|working on|making|doing)( right now| now| today| at the moment)?[ ?!.]*$|\\bwhy (did|has|is) (everything|it all|all of it) (stop(ped)?|paused|quiet)\\b", RegexOption.IGNORE_CASE)
    private val unkept = Regex("\\b(if|when) (i|we) (don't|dont|do not|never) keep\\b", RegexOption.IGNORE_CASE)
    private val stuck = Regex("\\b(stuck|on hold|holding (it )?up|not moving|stalled)\\b", RegexOption.IGNORE_CASE)
    private val looks = Regex("\\blooks? (ok|okay|good|fine|right|alright|better|bad|weird|off)\\b", RegexOption.IGNORE_CASE)
    private val mended = Regex("^((so|ok|and|hey)[, ]+)*(did|is|are|was|were|has|have) .{2,50}\\b(fixed|sorted( out)?|still (broken|bad|wrong))\\b[^.!]{0,12}$", RegexOption.IGNORE_CASE)
    /** The job with an open problem that you name. "The streak thing" is the problem with the streak bars, and not the job about streaks that went fine. */
    private fun hurt(said: Msg, w: World): List<Job>? { val mine = Prompts.words(said.text) - general
        return w.items.filter { i -> i.open && (said.projectId == null || i.projectId == said.projectId) && i.findings.any { it.problem && (mine intersect Prompts.words(it.text)).isNotEmpty() } }.mapNotNull { w.job(it.jobId) }.takeIf { it.isNotEmpty() } }
    private val findings = Regex("^((so|ok|and)[, ]+)*what did (you|the check|it) find( out)?( (there|in it))?[ ?!.]*$", RegexOption.IGNORE_CASE)
    private val builds = Regex("\\bhow many builds\\b", RegexOption.IGNORE_CASE)
    private val gets = Regex("\\bwhat (do|will|would) (i|we) (actually |really )?get\\b|\\bwhat('s| is) in (it|this|the plan)( for me)?\\b", RegexOption.IGNORE_CASE)
    private val whereMade = Regex("\\bwhere (do|does|are|is|will) (the |my |these |those |your )?(builds?|apps?|code|work|it|they)\\b.*\\b(made|built|written|run|happen)\\b", RegexOption.IGNORE_CASE)
    /** Words that can only mean one thing, so no model has to guess. */
    fun surely(said: Msg, w: World, can: Able): String? {
        val text = said.text.trim().replace('’', '\'')
        val here = here(said, w)
        val plan = w.item(said.aboutItem)?.takeIf { it.kind == Kind.PLAN }?.let { w.job(it.jobId)?.plan } ?: here.singleOrNull()?.takeIf { it.phase == Phase.PLAN_READY }?.plan
        return when {
            idle.containsMatchIn(text) && !names(said, w) -> w.report(said.projectId)
            builds.containsMatchIn(text) -> (w.projects.filter { text.contains(it.name, ignoreCase = true) }.ifEmpty { listOfNotNull(w.project(said.projectId)) }.ifEmpty { w.projects }).let { all ->
                if (all.isEmpty()) "None yet, because there's no project." else all.joinToString("\n") { p -> if (p.lastBuild == 0) "${p.name} has no build yet." else "${p.name} has had ${p.lastBuild} ${if (p.lastBuild == 1) "build" else "builds"}. The newest is ${buildName(p.lastBuild)}." } }
            unkept.containsMatchIn(text) -> DROP
            whereMade.containsMatchIn(text) -> private(can)
            gets.containsMatchIn(text) && plan != null -> "You get: " + plan.youGet.joinToString(". ") { it.trimEnd('.') } + "." + if (plan.notNow.isEmpty()) "" else " Not in this version: " + plan.notNow.joinToString(", ") { soft(it.trimEnd('.')) } + "."
            findings.matches(text) && here.isNotEmpty() -> answer(Asks.FOUND, here, said, w, can)
            looks.containsMatchIn(text) && hurt(said, w) != null -> answer(Asks.FOUND, hurt(said, w), said, w, can)
            mended.containsMatchIn(text) && names(said, w) -> (hurt(said, w) ?: jobs(said, w))?.takeIf { it.isNotEmpty() }?.let { answer(Asks.FOUND, it, said, w, can) }
            unknownApp(said, w) && Prompts.isQuestion(text) -> "I don't see that in your projects. " + w.report(said.projectId)
            stuck.containsMatchIn(text) && names(said, w) -> jobs(said, w)?.takeIf { it.isNotEmpty() }?.let { answer(Asks.WAITING, it, said, w, can) }
            else -> null
        }
    }

    /** Null when the saved work doesn't answer it, and Gemma should. */
    fun answer(asks: Asks, jobs: List<Job>?, said: Msg, w: World, can: Able = Able()): String? = when (asks) {
        Asks.OTHER -> null
        Asks.APP -> APP
        Asks.NAME -> NAME
        Asks.REAL -> real(jobs, said, w, can)
        Asks.PRIVATE -> private(can)
        Asks.PUSHED -> pushed(jobs, said, w)
        Asks.KEEP -> keep(said, w)
        Asks.DROP -> DROP
        Asks.START -> START
        Asks.CAN -> can(can)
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
