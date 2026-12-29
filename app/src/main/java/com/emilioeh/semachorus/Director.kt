package com.emilioeh.semachorus

import com.emilioeh.semachorus.ai.Brain
import com.emilioeh.semachorus.ai.Does
import com.emilioeh.semachorus.ai.Work
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job as Running
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

enum class Busy { NOTHING, TALKING, WORKING }

/**
 * Runs the work. It holds the rules that are not up to an AI: what comes next, when to stop, what waits for you.
 *
 * The Fold has room for one model at a time, so there is one line: answer you first, then do the next step. While a
 * step runs, nothing can answer. That wait is real, and the chat shows it.
 */
class Director(
    private val scope: CoroutineScope,
    private val brain: Brain,
    start: World,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val state = MutableStateFlow(settle(start))
    val world: StateFlow<World> = state
    private val busyNow = MutableStateFlow(Busy.NOTHING)
    val busy: StateFlow<Busy> = busyNow

    private val wake = Channel<Unit>(Channel.CONFLATED)
    private var running: Running? = null

    init {
        scope.launch { while (true) if (!turn()) wake.receive() }
    }

    private val w get() = state.value
    private fun set(change: World.() -> World) { state.value = state.value.change() }
    private fun go() { wake.trySend(Unit) }

    /** Starts from a saved world: a step that was cut off starts over. */
    private fun settle(world: World) = world.copy(jobs = world.jobs.map { it.requeue() })
    private fun Job.requeue() = copy(steps = steps.map { if (it.state == StepState.WORKING) it.copy(state = StepState.QUEUED, log = emptyList()) else it })

    // ---- one thing at a time ----

    private suspend fun turn(): Boolean {
        if (w.trouble.stops) return false
        val said = w.chat.firstOrNull { it.waiting }
        val job = w.jobs.filter { it.working && !it.paused }.sortedBy { if (it.phase == Phase.PLANNING) 0 else 1 }.firstOrNull { it.phase == Phase.PLANNING || nextSteps(it).isNotEmpty() || allDone(it) }
        // The app was closed before Sema could ask its first question about a job.
        val unasked = w.jobs.firstOrNull { j -> j.phase == Phase.ASKING && w.chat.none { it.awaitJob == j.id && it.await != null } }
        busyNow.value = when { said != null || unasked != null -> Busy.TALKING; job != null -> Busy.WORKING; else -> Busy.NOTHING }
        val unit = when {
            said != null -> scope.launch { answer(said) }
            unasked != null -> scope.launch { ask(unasked) }
            job != null && job.phase == Phase.PLANNING -> scope.launch { plan(job) }
            job != null -> scope.launch { doSteps(job, nextSteps(job)) }
            else -> return false
        }
        running = unit
        unit.join()
        if (unit.isCancelled) set { copy(jobs = jobs.map { it.requeue() }) }
        running = null
        busyNow.value = Busy.NOTHING
        return true
    }

    private fun nextSteps(job: Job): List<Step> {
        val group = job.steps.filter { it.state == StepState.QUEUED }.minOfOrNull { it.group } ?: return emptyList()
        return job.steps.filter { it.group == group && it.state == StepState.QUEUED }
    }
    private fun allDone(job: Job) = job.steps.isNotEmpty() && job.steps.all { it.state == StepState.DONE || it.state == StepState.SKIPPED }

    /** Stops the step that is running. It starts over later. */
    private fun interrupt(onlyWork: Boolean = true) {
        if (!onlyWork || busyNow.value == Busy.WORKING) running?.cancel()
        go()
    }

    // ---- talking ----

    fun say(text: String, projectId: String? = null, aboutItem: Int? = null, replyTo: Int? = null) {
        if (text.isBlank()) return
        // Typed words answer a question only if it is the last thing Sema said here.
        val open = w.chat.lastOrNull { !it.mine && (projectId == null || it.projectId == projectId) }?.takeIf { it.await != null }
        val answers = replyTo ?: open?.id
        val msg = Msg(w.nextId, true, text.trim(), now(), w.chat.firstOrNull { it.id == answers }?.projectId ?: projectId, waiting = true, aboutItem = aboutItem, replyTo = answers)
        set { copy(nextId = nextId + 1, chat = chat.map { if (it.id == answers && replyTo != null) it.copy(chips = emptyList()) else it } + msg) }
        // "Stop" can't wait for the step it is about.
        if (Regex("^(please )?(stop|pause|hold on)\\b", RegexOption.IGNORE_CASE).containsMatchIn(msg.text)) interrupt() else go()
    }

    /** Lets Sema answer now. The running step stops and starts over after the answer. */
    fun answerNow() = interrupt()

    private suspend fun answer(said: Msg) {
        val reply = brain.reply(said, w)
        if (w.chat.none { it.id == said.id }) return
        set { copy(chat = chat.map { if (it.id == said.id) it.copy(waiting = false) else it }) }
        val question = w.chat.firstOrNull { it.id == said.replyTo }
        when (val does = reply.does) {
            // Words that don't answer the open question leave it open, right under what Sema says back.
            Does.Nothing -> if (question?.await == null) sema(reply.text, said.projectId, reply.chips)
                else { settled(question); sema(reply.text, question.projectId, question.chips.ifEmpty { chipsOf(question) }, question.await, question.awaitJob, question.awaitItem, question.said, question.replyTo) }
            Does.AskWhere -> sema(reply.text, null, reply.chips, Await.WHERE, said = said.text, replyTo = said.id)
            is Does.Start -> begin(does.projectId, said.text, listOf(said.id))
            Does.StartNewProject -> begin(makeProject(null, said.text), said.text, listOf(said.id))
            is Does.Pause -> {
                val jobs = w.jobs.filter { it.live && (said.projectId == null || it.projectId == said.projectId) && it.phase in listOf(Phase.PLANNING, Phase.WORKING) }
                if (jobs.isEmpty()) sema("Nothing is running, so there's nothing to ${if (does.on) "pause" else "continue"}.", said.projectId)
                else { jobs.forEach { j -> job(j.id) { copy(paused = does.on) } }; sema(reply.text, said.projectId) }
            }
            is Does.AskAboutLight -> sema(reply.text, w.item(does.itemId)?.projectId, reply.chips, Await.LIGHT, item = does.itemId)
            is Does.Where -> if (question?.await == Await.WHERE) startIn(does.projectId, question, said)
            is Does.Choose -> said.aboutItem?.let { decide(it, does.label) }
            Does.TakeAsAnswer -> if (question?.await != null) take(question, said) else said.aboutItem?.let { decide(it, said.text) }
        }
    }

    private fun settled(question: Msg) = set { copy(chat = chat.map { if (it.id == question.id) it.copy(await = null, chips = emptyList()) else it }) }
    private fun chipsOf(question: Msg) = if (question.await == Await.WHERE) w.projects.take(3).map { it.name } + "New project" else emptyList()

    private suspend fun startIn(projectId: String?, question: Msg, said: Msg) {
        val ask = question.said ?: said.text
        settled(question)
        begin(projectId ?: makeProject(null, ask), ask, listOfNotNull(question.replyTo, question.id, said.id))
    }

    /** What you said answers a question from the chat. */
    private suspend fun take(question: Msg, said: Msg) {
        when (question.await) {
            Await.WHERE -> {
                val ask = question.said ?: said.text
                val project = w.projects.firstOrNull { said.text.contains(it.name, ignoreCase = true) }
                when {
                    project != null -> startIn(project.id, question, said)
                    said.text.contains("new", ignoreCase = true) -> startIn(null, question, said)
                    else -> sema("I don't have a project with that name. Pick one, or start a new one.", null, w.projects.take(3).map { it.name } + "New project", Await.WHERE, said = ask, replyTo = question.replyTo)
                        .also { settled(question) }
                }
            }
            Await.CLARIFY -> {
                settled(question)
                question.awaitJob?.let { id -> job(id) { copy(answers = answers + said.text, phase = Phase.PLANNING) } }
                sema("Got it. I'll write the plan and put it in your Inbox.", question.projectId)
            }
            Await.LIGHT -> { settled(question); question.awaitItem?.let { fix(it, "Brighter bars, made for: ${said.text.lowercase()}") } }
            null -> {}
        }
    }

    private suspend fun begin(projectId: String, ask: String, messages: List<Int>) {
        val project = w.project(projectId) ?: return
        val id = w.nextId
        val team = w.settings.team
        val job = Job(id, projectId, shortTitle(ask, project.name), ask, team = team, newProject = w.jobsOf(projectId).isEmpty() && project.repo == null)
        set { copy(nextId = nextId + 1, jobs = jobs + job, chat = chat.map { if (it.id in messages) it.copy(projectId = projectId) else it }) }
        ask(job)
    }

    private suspend fun ask(job: Job) {
        val question = brain.firstQuestion(job, w)
        if (question == null) { job(job.id) { copy(phase = Phase.PLANNING) }; sema("Got it. I'll write the plan and put it in your Inbox.", job.projectId) }
        else sema(question.text, job.projectId, question.chips, Await.CLARIFY, job = job.id)
    }

    private fun sema(text: String, projectId: String?, chips: List<String> = emptyList(), await: Await? = null, job: Int? = null, item: Int? = null, said: String? = null, replyTo: Int? = null, opens: Int? = null) =
        set { copy(nextId = nextId + 1, chat = chat + Msg(nextId, false, text, now(), projectId, chips = chips, await = await, awaitJob = job, awaitItem = item, said = said, replyTo = replyTo, opens = opens)) }

    /** Marks what is on the screen as read. */
    fun seen(projectId: String?) {
        if (w.chat.any { !it.mine && !it.seen && (projectId == null || it.projectId == projectId) })
            set { copy(chat = chat.map { if (!it.mine && (projectId == null || it.projectId == projectId)) it.copy(seen = true) else it }) }
    }

    // ---- working ----

    private fun job(id: Int, change: Job.() -> Job) = set { copy(jobs = jobs.map { if (it.id == id) it.change() else it }) }
    private fun step(jobId: Int, stepId: Int, change: Step.() -> Step) = job(jobId) { copy(steps = steps.map { if (it.id == stepId) it.change() else it }) }
    private fun add(item: Item) = set { copy(nextId = nextId + 1, items = items + item.copy(id = nextId, at = now())) }

    private suspend fun plan(job: Job) {
        val plan = brain.plan(job, w)
        job(job.id) { copy(title = plan.title, steps = plan.steps, plan = plan.doc, phase = Phase.PLAN_READY) }
        add(Item(0, job.projectId, job.id, Kind.PLAN, "Plan ready: ${plan.title}", "${plan.steps.size} steps."))
        sema("The plan has ${plan.steps.size} steps. Read it, and I'll start when you say so.", job.projectId, opens = w.items.last().id)
    }

    private suspend fun doSteps(job: Job, steps: List<Step>) {
        if (steps.isEmpty()) { finish(job.id); return }
        steps.forEach { s -> step(job.id, s.id) { copy(state = StepState.WORKING, log = emptyList()) } }
        kotlinx.coroutines.coroutineScope { steps.forEach { s -> launch { one(job.id, s.id) } } }
        w.job(job.id)?.let { if (it.phase == Phase.WORKING && allDone(it)) finish(it.id) }
    }

    private suspend fun one(jobId: Int, stepId: Int) {
        val job = w.job(jobId) ?: return
        val step = job.steps.first { it.id == stepId }
        brain.work(step, job, w).collect { work ->
            fun end(state: StepState) = step(jobId, stepId) { copy(state = state) }
            when (work) {
                is Work.Line -> step(jobId, stepId) { copy(log = log + work.text) }
                Work.Done -> end(StepState.DONE)
                is Work.Asks -> {
                    end(StepState.WAITING)
                    add(Item(0, job.projectId, jobId, Kind.QUESTION, work.title, work.sub, work.body, work.options, stepId = stepId))
                    sema("I need one answer from you to go on.", job.projectId, opens = w.items.last().id)
                }
                is Work.Stuck -> {
                    end(StepState.STUCK)
                    set { copy(trouble = trouble.copy(stickNext = false)) }
                    add(Item(0, job.projectId, jobId, Kind.STUCK, work.title, "Nothing is lost.", work.body,
                        listOf(Option("Try another way", "Starts this step over."), Option("Leave this step out", "The rest of the plan goes on.")), stepId = stepId))
                    sema("I'm stuck on “${step.title}”. The rest is safe.", job.projectId, opens = w.items.last().id)
                }
                is Work.Built -> {
                    end(StepState.DONE)
                    val build = (w.project(job.projectId)?.lastBuild ?: 0) + 1
                    set { copy(projects = projects.map { if (it.id == job.projectId) it.copy(lastBuild = build) else it }) }
                    job(jobId) { copy(phase = Phase.REVIEW, fixing = false) }
                    add(Item(0, job.projectId, jobId, Kind.BUILD, "${job.title} is ready to try", work.sub, findings = work.findings, fix = work.fix, build = build, stepId = stepId))
                    sema("${job.title} is ready to try. ${work.sub}", job.projectId, opens = w.items.last().id)
                }
            }
        }
    }

    /** Every step ended without a build, because you left the build step out. */
    private fun finish(jobId: Int) {
        val job = w.job(jobId) ?: return
        job(jobId) { copy(phase = Phase.DONE) }
        sema("${job.title} is finished, without a build to try.", job.projectId)
    }

    fun pause(jobId: Int, on: Boolean) {
        val runs = w.job(jobId)?.let { j -> j.phase == Phase.PLANNING || j.steps.any { it.state == StepState.WORKING } } == true
        job(jobId) { copy(paused = on) }
        if (on && runs) interrupt() else go()
    }

    fun skip(jobId: Int, stepId: Int, on: Boolean) {
        step(jobId, stepId) { if (on && state == StepState.QUEUED) copy(state = StepState.SKIPPED) else if (!on && state == StepState.SKIPPED) copy(state = StepState.QUEUED) else this }
        go()
    }

    // ---- your decisions ----

    private fun close(id: Int, outcome: String) = set { copy(items = items.map { if (it.id == id) it.copy(outcome = outcome, at = now()) else it }) }

    fun tried(id: Int) = set { copy(items = items.map { if (it.id == id) it.copy(tried = true) else it }) }

    fun approve(id: Int) {
        val item = w.item(id)?.takeIf { it.open } ?: return
        close(id, "You said go")
        job(item.jobId) { copy(phase = Phase.WORKING, paused = false) }
        sema("Starting now. I'll stop when I need you.", item.projectId)
        go()
    }

    /** Any answer: a button, or your own words. What it means depends on what was asked. */
    fun decide(id: Int, answer: String) {
        val item = w.item(id)?.takeIf { it.open } ?: return
        when (item.kind) {
            Kind.BUILD -> { fix(id, answer); return }
            Kind.PLAN -> {
                close(id, "You asked for a change")
                job(item.jobId) { copy(phase = Phase.PLANNING, answers = answers + answer, steps = emptyList()) }
                sema("I'll change the plan and put it back in your Inbox.", item.projectId)
            }
            Kind.STUCK -> {
                val out = answer.startsWith("Leave")
                close(id, if (out) "You left it out" else "You said: $answer")
                item.stepId?.let { step(item.jobId, it) { copy(state = if (out) StepState.SKIPPED else StepState.QUEUED, log = emptyList()) } }
                sema(if (out) "I'll leave that step out and go on." else "I'll start that step over, a different way.", item.projectId)
            }
            Kind.QUESTION, Kind.PICK -> {
                close(id, "You chose: $answer")
                job(item.jobId) { copy(answers = answers + answer) }
                val step = w.job(item.jobId)?.steps?.firstOrNull { it.id == item.stepId }
                if (step?.state == StepState.WAITING) {
                    step(item.jobId, step.id) { copy(state = StepState.QUEUED, answered = true) }
                    sema("“$answer” it is. Carrying on.", item.projectId)
                } else more(item.jobId, "Change it to “$answer”", "You changed your answer to “$answer”. I'll redo that part and make a new build.")
            }
        }
        go()
    }

    fun keep(id: Int) {
        val item = w.item(id)?.takeIf { it.open } ?: return
        close(id, "You kept it")
        job(item.jobId) { copy(phase = Phase.DONE) }
        sema("Kept. ${w.job(item.jobId)?.title} is now part of ${w.project(item.projectId)?.name}.", item.projectId)
        go()
    }

    fun fix(id: Int, words: String) {
        val item = w.item(id)?.takeIf { it.open } ?: return
        close(id, "You asked for a fix")
        job(item.jobId) { copy(answers = answers + words) }
        more(item.jobId, words, "On it. The next build will have the change.")
        go()
    }

    fun drop(id: Int) {
        val item = w.item(id)?.takeIf { it.open } ?: return
        close(id, "You threw it away")
        job(item.jobId) { copy(phase = Phase.DROPPED) }
        sema("Thrown away. ${w.project(item.projectId)?.name} stays as it was.", item.projectId)
        go()
    }

    private fun more(jobId: Int, title: String, says: String) {
        val job = w.job(jobId) ?: return
        val id = (job.steps.maxOfOrNull { it.id } ?: 0) + 1
        val group = (job.steps.maxOfOrNull { it.group } ?: 0) + 1
        // A build step that is still waiting its turn moves behind the change.
        val kept = job.steps.filterNot { it.state == StepState.QUEUED && it.short == "Build" }
        job(jobId) { copy(phase = Phase.WORKING, fixing = true, fixed = true, paused = false, steps = kept +
            Step(id, "Fix", title, Hat.BUILDER, group) + Step(id + 1, "Build", "Make a new build", Hat.BUILDER, group + 1)) }
        sema(says, job.projectId)
    }

    /** Only the newest decision of a job can be taken back, and only while nothing was built on it. */
    fun canReopen(id: Int): Boolean {
        val item = w.item(id) ?: return false
        val job = w.job(item.jobId) ?: return false
        return !item.open && item.kind != Kind.PLAN && item.kind != Kind.STUCK && job.phase in listOf(Phase.DONE, Phase.DROPPED, Phase.REVIEW) &&
            w.items.none { it.jobId == item.jobId && it.open } && (item.kind != Kind.BUILD || w.items.none { it.jobId == item.jobId && it.kind == Kind.BUILD && it.id > id })
    }

    fun reopen(id: Int) {
        if (!canReopen(id)) return
        val item = w.item(id) ?: return
        set { copy(items = items.map { if (it.id == id) it.copy(outcome = null, at = now()) else it }) }
        if (item.kind == Kind.BUILD) job(item.jobId) { copy(phase = Phase.REVIEW) }
    }

    // ---- projects, notes, settings ----

    /** Started from the form: your idea becomes the first message, and Sema answers in the chat. */
    fun newProject(name: String?, idea: String): String {
        val id = makeProject(name, idea)
        set { copy(nextId = nextId + 1, chat = chat + Msg(nextId, true, idea.trim(), now(), id, waiting = true)) }
        go()
        return id
    }

    private fun makeProject(name: String?, idea: String): String {
        val title = name?.takeIf { it.isNotBlank() } ?: projectName(idea)
        val id = "p${w.nextId}"
        set { copy(nextId = nextId + 1, projects = projects + Project(id, title.trim(), idea.trim(), listOf(Note(nextId, "You", idea.trim())))) }
        return id
    }

    fun connect(repo: String, about: String): String {
        val id = "p${w.nextId}"
        set { copy(nextId = nextId + 1, projects = projects + Project(id, repo, about, repo = repo)) }
        sema("$repo is connected. What should I work on first?", id, listOf("Add a dark mode", "Make it fit the cover screen"))
        return id
    }

    fun note(projectId: String, text: String) {
        if (text.isBlank()) return
        set { copy(nextId = nextId + 1, projects = projects.map { if (it.id == projectId) it.copy(notes = it.notes + Note(nextId, "You", text.trim())) else it }) }
    }
    fun removeNote(projectId: String, noteId: Int) = set { copy(projects = projects.map { p -> if (p.id == projectId) p.copy(notes = p.notes.filterNot { it.id == noteId }) else p }) }

    fun settings(change: Settings.() -> Settings) = set { copy(settings = settings.change()) }

    fun trouble(change: Trouble.() -> Trouble) {
        set { copy(trouble = trouble.change()) }
        if (w.trouble.stops) interrupt(onlyWork = false) else go()
    }

    /** Puts a whole world in place: the samples, an empty start, or the moment before your last tap. */
    fun replace(world: World) {
        state.value = settle(world)
        running?.cancel()
        go()
    }
}

/** "Build me a pantry tracker" becomes "Pantry tracker". */
fun projectName(idea: String): String {
    val short = shortTitle(idea, max = 200).replace(Regex("^(build|make|create|start|add) (me )?((a|an|the|my) )?(new )?", RegexOption.IGNORE_CASE), "")
    return short.substringBefore(" that ").substringBefore(" for ").substringBefore(" to ").substringBefore(",").trim().ifBlank { "New project" }.take(24).trim().replaceFirstChar { it.uppercase() }
}
