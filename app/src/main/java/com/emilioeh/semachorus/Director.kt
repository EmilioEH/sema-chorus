package com.emilioeh.semachorus

import com.emilioeh.semachorus.ai.Brain
import com.emilioeh.semachorus.ai.CantStart
import com.emilioeh.semachorus.ai.Does
import com.emilioeh.semachorus.ai.Fixed
import com.emilioeh.semachorus.ai.Reply
import com.emilioeh.semachorus.ai.Work
import com.emilioeh.semachorus.talk.Agreed
import com.emilioeh.semachorus.talk.Interview
import com.emilioeh.semachorus.talk.Weather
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

    // The work can start inside init, so everything it uses stands above it.
    /** What the phone itself says. Until December 30, 2026, only the screen knew, and said that work was paused while it wasn't. */
    private var phone = Trouble()
    /** Gets every error that nobody expected, so that it can be read later. */
    var onBroken: (Throwable) -> Unit = {}
    /** Whether building can start at all. If not, the reason for that comes first, and not the battery. */
    var canBuild: () -> Boolean = { true }
    private val droppedNow = kotlinx.coroutines.flow.MutableSharedFlow<World>(extraBufferCapacity = 1)
    init {
        scope.launch { while (true) if (!turn()) wake.receive() }
    }

    private val w get() = state.value
    private fun set(change: World.() -> World) { state.value = state.value.change() }
    private fun go() { wake.trySend(Unit) }

    /** Starts from a saved world: a step that was cut off starts over. */
    private fun settle(world: World) = world.withNames().let { w -> w.copy(jobs = w.jobs.map { it.requeue() }) }
    private fun Job.requeue() = copy(steps = steps.map { if (it.state == StepState.WORKING) it.copy(state = StepState.QUEUED, log = emptyList()) else it })

    // ---- one thing at a time ----

    private suspend fun turn(): Boolean {
        if (trouble.hot) return false
        val said = w.chat.firstOrNull { it.waiting }
        val job = w.jobs.filter { it.working && !it.paused && w.waitsBehind(it) == null }.sortedBy { if (it.phase == Phase.PLANNING) 0 else 1 }.firstOrNull { it.phase == Phase.PLANNING || nextSteps(it).isNotEmpty() || allDone(it) }
        // The app was closed before Sema could ask its first question about a job.
        val unasked = w.jobs.firstOrNull { j -> j.phase == Phase.ASKING && w.chat.none { it.awaitJob == j.id && it.await != null } }
        val held = said == null && unasked == null && job != null && holds(job)
        busyNow.value = when { said != null || unasked != null -> Busy.TALKING; job != null && !held -> Busy.WORKING; else -> Busy.NOTHING }
        val unit = when {
            said != null -> safely({ lost(said) }) { answer(said) }
            unasked != null -> safely({ job(unasked.id) { copy(phase = Phase.PLANNING, paused = true) }; stuck(unasked) }) { ask(unasked) }
            held -> return false
            job != null && job.phase == Phase.PLANNING -> safely({ stuck(job) }) { plan(job) }
            job != null -> safely({ stuck(job) }) { doSteps(job, nextSteps(job)) }
            else -> return false
        }
        running = unit
        unit.join()
        if (unit.isCancelled) set { copy(jobs = jobs.map { it.requeue() }) }
        running = null
        busyNow.value = Busy.NOTHING
        return true
    }

    /** Whatever goes wrong in here, the app stays open. [then] makes sure that the same thing isn't tried again right away. */
    private fun safely(then: () -> Unit, work: suspend () -> Unit) = scope.launch {
        try { work() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Throwable) { onBroken(e); then() }
    }
    private fun lost(said: Msg) {
        set { copy(chat = chat.map { if (it.id == said.id) it.copy(waiting = false) else it }) }
        if (w.chat.none { !it.mine && it.id > said.id }) sema("Something broke while I was on that. Say it once more, maybe in other words.", said.projectId)
    }
    private fun stuck(job: Job) {
        val now = w.job(job.id) ?: return
        job(job.id) { copy(paused = true) }
        sema("Something broke while I was working on “${now.title}”. Nothing you had is lost. Tap Continue and I'll try again.", now.projectId)
    }

    private val trouble get() = w.trouble.copy(hot = w.trouble.hot || phone.hot, lowBattery = w.trouble.lowBattery || phone.lowBattery)
    fun phone(now: Trouble) {
        val was = trouble; phone = now
        if (trouble.stops && trouble != was) interrupt(onlyWork = !trouble.hot) else go()
    }

    /** A low battery stops the long work. Sema says so where you asked for it, once. */
    private fun holds(job: Job): Boolean {
        if (!trouble.lowBattery || !canBuild()) { if (job.held) job(job.id) { copy(held = false) }; return false }
        if (!job.held) { job(job.id) { copy(held = true) }; sema("Your battery is under 20%, so “${job.title}” waits until you plug in. Then I go on by myself. We can keep talking.", job.projectId) }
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

    fun say(text: String, projectId: String? = null, aboutItem: Int? = null, replyTo: Int? = null, quotes: Int? = null) {
        if (text.isBlank()) return
        // Typed words answer a question only if it is the last thing Sema said here.
        val open = w.chat.lastOrNull { !it.mine && (projectId == null || it.projectId == projectId) }?.takeIf { it.await != null }
        val answers = replyTo ?: open?.id
        val msg = Msg(w.nextId, true, text.trim(), now(), w.chat.firstOrNull { it.id == answers }?.projectId ?: projectId, waiting = true, aboutItem = aboutItem, replyTo = answers, quotes = quotes)
        set { copy(nextId = nextId + 1, chat = chat.map { if (it.id == answers && replyTo != null) it.copy(chips = emptyList()) else it } + msg) }
        // "Stop" can't wait for the step it is about.
        if (Regex("^(please )?(stop|pause|hold on)\\b", RegexOption.IGNORE_CASE).containsMatchIn(msg.text)) interrupt() else go()
    }

    // ---- one answer ----

    private fun change(id: Int, how: Msg.() -> Msg) = set { copy(chat = chat.map { if (it.id == id) it.how() else it }, shelf = shelf.map { t -> if (t.chat.none { it.id == id }) t else t.copy(chat = t.chat.map { if (it.id == id) it.how() else it }) }) }
    /** Up, down, or taken back. [off] is what was wrong with it. */
    fun thumb(id: Int, good: Boolean?, off: String? = null) = change(id) { copy(good = good, off = off.takeIf { good == false }) }
    private fun askedBefore(id: Int) = w.chat.lastOrNull { it.mine && it.id < id }

    /** Another try. The last answer makes room for the new one; an older one stays, and the question is asked once more. */
    fun again(id: Int) {
        val answer = w.chat.firstOrNull { it.id == id && !it.mine } ?: return; val asked = askedBefore(id) ?: return
        if (w.chat.any { it.waiting }) return
        if (w.chat.last().id == id) set { copy(chat = chat.filter { it.id != id }.map { if (it.id == asked.id) it.copy(waiting = true, tries = it.tries + 1, again = answer.text) else it }) }
        else set { copy(nextId = nextId + 1, chat = chat + Msg(nextId, true, asked.text, now(), asked.projectId, waiting = true, aboutItem = asked.aboutItem, quotes = asked.quotes, tries = 1, again = answer.text)) }
        go()
    }

    /** Puts an answer with your notes, word for word. What was looked into is there already. */
    fun save(id: Int) {
        val answer = w.chatOf(null).firstOrNull { it.id == id } ?: w.shelf.flatMap { it.chat }.firstOrNull { it.id == id } ?: return
        if (answer.study != null || w.studies.any { it.text == answer.text }) return
        set { copy(nextId = nextId + 1, studies = studies + com.emilioeh.semachorus.talk.Study(nextId, askedBefore(id)?.text ?: "Something Sema said", answer.pages.map { com.emilioeh.semachorus.talk.Point("", it) }, at = now(), projectId = answer.projectId, text = answer.text)) }
    }
    fun forgetStudy(id: Int) = set { copy(studies = studies.filter { it.id != id }) }

    // ---- more than one conversation ----

    /** The one you are in goes on the shelf. Nothing in it waits for a tap any more; an open question about an app comes along by itself. */
    private fun World.shelved(): World = if (chat.none { it.mine }) this else copy(nextId = nextId + 1, shelf = listOf(Talk(nextId, called ?: nameOf(chat), chat.map { it.copy(await = null, chips = emptyList(), waiting = false) }, chat.last().at)) + shelf)
    private fun nameOf(chat: List<Msg>) = chat.firstOrNull { it.mine }?.text?.replace(Regex("\\s+"), " ")?.let { if (it.length <= 44) it else it.take(42).substringBeforeLast(' ') + "…" } ?: "A chat"
    private val still get() = w.chat.none { it.waiting }
    fun newChat() { if (still) set { shelved().copy(chat = emptyList(), called = null) } }
    /** A new conversation that begins with everything up to this message. */
    fun fork(id: Int) {
        val upTo = w.chat.filter { it.id <= id }.ifEmpty { return }
        if (still) set { shelved().copy(chat = upTo.map { it.copy(waiting = false) }, called = "Fork: " + (called ?: nameOf(upTo)).removePrefix("Fork: ")) }
    }
    fun openChat(id: Int) { val to = w.shelf.firstOrNull { it.id == id } ?: return; if (still) set { shelved().let { x -> x.copy(shelf = x.shelf.filter { it.id != id }, chat = to.chat, called = to.name) } } }
    fun dropChat(id: Int) = set { copy(shelf = shelf.filter { it.id != id }) }

    /** Lets Sema answer now. The running step stops and starts over after the answer. */
    fun answerNow() = interrupt()

    private suspend fun answer(said: Msg) {
        // A bug in an answer must not take the app down, and then again each time it opens.
        val reply = try { brain.reply(said, w) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Reply("Something broke while I was answering that. Say it once more, maybe in other words.") }
        if (w.chat.none { it.id == said.id }) return
        set { copy(chat = chat.map { if (it.id == said.id) it.copy(waiting = false) else it }) }
        val open = w.chat.firstOrNull { it.id == said.replyTo }
        // "Build it, or just talking?" is over as soon as you say anything.
        // A question about an app stays where it is and waits, whatever else you talk about.
        val away = open?.await == Await.CLARIFY && reply.does !in listOf(Does.TakeAsAnswer, Does.JustBuild, Does.Drop) && reply.does !is Does.Rename
        val question = if ((open?.await == Await.BUILD || open?.await == Await.LOOKUP) && reply.does != Does.TakeAsAnswer) { settled(open); null } else if (away) null else open
        if (away && Interview.asksAboutIt(said.text)) open?.awaitJob?.let { id -> job(id) { copy(ask = ask + "\n" + said.text) } }
        val asked = if (away && open?.awaitJob?.let { w.job(it) }?.let { it.newProject && w.jobsOf(it.projectId).size == 1 } == true) {
            set { copy(chat = chat.map { if (it.id == said.id) it.copy(projectId = null) else it }) }; said.copy(projectId = null)
        } else said
        act(reply, asked, question)
        // It waited long enough. A project that never was more than a question doesn't stay behind.
        w.chat.lastOrNull { it.await == Await.CLARIFY && it.aim != Interview.Aim.GO.name }?.takeIf { w.waitingQuestion() == null }?.let { dropped(it) }
    }

    private suspend fun act(reply: Reply, said: Msg, question: Msg?) {
        val wants = reply.idea?.let { (listOf(it) + (if (said.projectId == null) Agreed.yourWords(w, said.id) else emptyList()) + said.text).joinToString("\n") } ?: said.text
        when (val does = reply.does) {
            // Words that don't answer the open question leave it open, right under what Sema says back.
            Does.Nothing, Does.Listen -> if (question?.await == null) sema(reply.text, said.projectId, reply.chips, light = reply.light, searched = reply.searched, pages = reply.pages, took = reply.took, did = reply.did, from = reply.from, study = reply.study?.let { keep(it, said) }) else {
                settled(question)
                val chips = if (reply.does == Does.Listen) emptyList() else question.chips.ifEmpty { chipsOf(question) }
                sema(reply.text, question.projectId, chips, question.await, question.awaitJob, question.awaitItem, question.said, question.replyTo, asks = question.asks ?: question.text, aim = question.aim, took = reply.took, did = reply.did, from = reply.from)
            }
            is Does.Rename -> {
                set { called(does.projectId, does.name) }
                if (question?.await == null) sema(reply.text, does.projectId)
                else { settled(question); sema("${reply.text} ${question.asks ?: question.text}", question.projectId, question.chips, question.await, question.awaitJob, question.awaitItem, question.said, question.replyTo, asks = question.asks ?: question.text, aim = question.aim) }
            }
            Does.JustBuild -> (question ?: w.waitingQuestion(said))?.let { q -> settled(q); q.awaitJob?.let { w.job(it) }?.let { enough(it) } }
            is Does.Answers -> w.chat.firstOrNull { it.id == does.question && it.await != null }?.let { q -> set { copy(chat = chat.map { if (it.id == said.id) it.copy(projectId = q.projectId) else it }) }; take(q, said) }
            Does.Drop -> { val before = w; (question ?: w.waitingQuestion(said))?.let { dropped(it) }; sema(reply.text, null); droppedNow.tryEmit(before) }
            Does.AskWhere -> sema(reply.text, null, reply.chips, Await.WHERE, said = wants, replyTo = said.id)
            Does.AskBuild -> sema(reply.text, said.projectId, reply.chips, Await.BUILD, said = reply.idea ?: said.text, replyTo = said.id)
            is Does.Remember -> { val p = w.project(said.projectId); if (p != null) note(p.id, does.what) else noteAboutYou(does.what); sema(reply.text, said.projectId, light = reply.light, took = reply.took, did = reply.did, from = reply.from) }
            is Does.KnowTown -> { set { copy(nextId = nextId + 1, aboutYou = aboutYou.filterNot { Weather.isTown(it.text) } + Note(nextId, "Sema", Weather.note(does.town))) }; sema(reply.text, said.projectId, searched = reply.searched, pages = reply.pages, took = reply.took, did = reply.did, from = reply.from) }
            Does.AskOnline -> sema(reply.text, said.projectId, reply.chips, Await.LOOKUP, said = said.text, replyTo = said.id)
            is Does.Start -> begin(does.projectId, wants, listOf(said.id), agreed = reply.idea != null)
            is Does.StartIdea -> begin(makeProject(null, does.idea), "${does.idea}\n${said.text}", listOf(said.id))
            Does.StartNewProject -> { w.waitingQuestion(said)?.let { dropped(it) }; begin(makeProject(null, reply.idea ?: said.text), wants, listOf(said.id), agreed = reply.idea != null) }
            is Does.Pause -> {
                val jobs = w.jobs.filter { it.live && (said.projectId == null || it.projectId == said.projectId) && it.phase in listOf(Phase.PLANNING, Phase.WORKING) }
                if (jobs.isEmpty()) sema("Nothing is running, so there's nothing to ${if (does.on) "pause" else "continue"}.", said.projectId)
                else { jobs.forEach { j -> job(j.id) { copy(paused = does.on, waitsFor = if (does.on) waitsFor else null) } }; sema(reply.text, said.projectId) }
            }
            is Does.AskAboutLight -> sema(reply.text, w.item(does.itemId)?.projectId, reply.chips, Await.LIGHT, item = does.itemId)
            is Does.Where -> if (question?.await == Await.WHERE) startIn(does.projectId, question, said)
            is Does.Choose -> said.aboutItem?.let { decide(it, does.label) }
            Does.TakeAsAnswer -> if (question?.await != null) take(question, said) else said.aboutItem?.let { decide(it, said.text) }
        }
    }

    /** The world before you dropped an idea, so that you can have it back. */
    val drops: kotlinx.coroutines.flow.SharedFlow<World> = droppedNow

    /** Ends the questions about a job. What you said stays in the chat. */
    private fun dropped(question: Msg) {
        settled(question)
        val job = question.awaitJob?.let { w.job(it) } ?: return
        val empty = job.newProject && w.jobsOf(job.projectId).size == 1 && w.project(job.projectId)?.repo == null
        set { copy(jobs = jobs - job, chat = if (empty) chat.map { if (it.projectId == job.projectId) it.copy(projectId = null) else it } else chat, projects = if (empty) projects.filter { it.id != job.projectId } else projects) }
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
                val id = question.awaitJob ?: return
                job(id) { copy(answers = answers + said.text, asked = asked + (question.asks ?: question.text), aims = aims + (question.aim ?: Interview.Aim.CHANGE.name)) }
                w.job(id)?.let { ask(it) }
            }
            Await.LOOKUP -> {
                settled(question)
                val yes = Fixed.yesOrNo(said.text) != false && said.text != com.emilioeh.semachorus.talk.Lookup.NO
                // Then what you asked gets its answer, one way or the other.
                set { copy(settings = settings.copy(online = yes), chat = chat.map { if (it.id == question.replyTo) it.copy(waiting = true) else it }) }
            }
            Await.LIGHT -> { settled(question); question.awaitItem?.let { fix(it, "Brighter bars, made for: ${said.text.lowercase()}") } }
            Await.BUILD -> { settled(question); if (Fixed.yesOrNo(said.text) == false) { sema("Good. Talking is free.", null); return }; val ask = question.said ?: said.text
                val project = question.projectId ?: w.projects.singleOrNull { ask.contains(it.name, ignoreCase = true) }?.id ?: makeProject(null, ask)
                // After thinking along, "build it" means your idea with what Sema said about it. The planner gets both.
                val words = if (question.projectId == null) Agreed.yourWords(w, (question.replyTo ?: question.id) + 1).filter { it !in ask } else emptyList()
                begin(project, (listOf(ask) + words).joinToString("\n"), listOfNotNull(question.replyTo, question.id, said.id), about = question.text.takeIf { it != Fixed.askBuild.text }) }
            null -> {}
        }
    }

    private suspend fun begin(projectId: String, ask: String, messages: List<Int>, about: String? = null, /** You two talked it through already, and you said yes. */ agreed: Boolean = false) {
        val project = w.project(projectId) ?: return
        val id = w.nextId
        val team = w.settings.team
        val job = Job(id, projectId, shortTitle(ask, project.name), ask, team = team, newProject = w.jobsOf(projectId).isEmpty() && project.repo == null,
            asked = listOfNotNull(about), answers = listOfNotNull(about?.let { Fixed.BUILD_IT }), aims = listOfNotNull(about?.let { Interview.Aim.CHANGE.name }))
        set { copy(nextId = nextId + 1, jobs = jobs + job, chat = chat.map { if (it.id in messages) it.copy(projectId = projectId) else it }) }
        if ((agreed || about != null) && Interview.hasSubject(ask)) { call(job); enough(w.job(id) ?: job) } else ask(job)
    }

    /** The next question before the plan. Never more than three for a new app, or one for a change. */
    private suspend fun ask(job: Job) {
        call(job)
        val question = if (job.asked.size >= if (job.newProject) 3 else 1) null else brain.nextQuestion(job, w)
        // Nothing starts only because the questions ran out.
        if (question == null && job.newProject && job.answers.isNotEmpty()) sema("${if (job.aims.lastOrNull() == Interview.Aim.GO.name) "Got it, that's in." else "That's enough to go on."} Should I write the plan for ${w.project(job.projectId)?.name ?: "it"}?", job.projectId, listOf(Fixed.JUST_BUILD, Fixed.NOT_YET), Await.CLARIFY, job = job.id, aim = Interview.Aim.GO.name)
        else if (question == null) enough(job)
        else sema(question.text, job.projectId, question.chips + Fixed.JUST_BUILD, Await.CLARIFY, job = job.id, aim = question.aim)
    }

    /** Gives a new project its name, as soon as you said what it is for. */
    private suspend fun call(job: Job) {
        if (w.project(job.projectId)?.unnamed != true) return
        val name = brain.name(job, w) ?: return
        val taken = w.projects.filter { it.id != job.projectId }.map { it.name.lowercase() }
        val free = generateSequence(1) { it + 1 }.map { if (it == 1) name else "$name $it" }.first { it.lowercase() !in taken }
        set { copy(projects = projects.map { if (it.id == job.projectId) it.copy(name = free, unnamed = false) else it }) }
        job(job.id) { copy(title = free) }
    }

    private fun enough(job: Job) {
        val project = w.project(job.projectId)
        job(job.id) { copy(phase = Phase.PLANNING) }
        // After "Should I write the plan?" the same words again would sound like a machine.
        val start = if (w.chat.lastOrNull { !it.mine }?.let { it.awaitJob == job.id && it.aim == Interview.Aim.GO.name } == true) "On it." else if (job.asked.isEmpty()) "That's clear enough to start." else "That's enough to start."
        sema((if (job.newProject && project?.unnamed == false && project.name == w.job(job.id)?.title) "$start I'm calling it ${project.name}, and the plan" else "$start The plan") + " goes to your Inbox. You can change anything in it.", job.projectId)
    }

    private fun sema(text: String, projectId: String?, chips: List<String> = emptyList(), await: Await? = null, job: Int? = null, item: Int? = null, said: String? = null, replyTo: Int? = null, opens: Int? = null, asks: String? = null, aim: String? = null, light: Boolean = false, searched: String? = null, pages: List<WebPage> = emptyList(), took: String? = null, did: List<Did> = emptyList(), from: String? = null, study: Int? = null) =
        set { copy(nextId = nextId + 1, chat = chat + Msg(nextId, false, text, now(), projectId, chips = chips, await = await, awaitJob = job, awaitItem = item, said = said, replyTo = replyTo, opens = opens, asks = asks, aim = aim, light = light, searched = searched, pages = pages, took = took, did = did, from = from, study = study)).light() }
    /** The steps of old answers go, so that the file stays small. */
    private fun World.light() = if (chat.count { it.did.isNotEmpty() } <= 200) this else copy(chat = chat.dropLast(220).map { if (it.did.isEmpty()) it else it.copy(did = emptyList()) } + chat.takeLast(220))

    /** Puts what was looked into with the rest, or adds to it when it went further with the same thing. */
    private fun keep(study: com.emilioeh.semachorus.talk.Study, said: Msg): Int {
        val id = if (study.id != 0) study.id else w.nextId
        set { copy(nextId = nextId + 1, studies = (studies.filter { it.id != id } + study.copy(id = id, at = now(), projectId = said.projectId)).takeLast(80)) }
        return id
    }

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
        val plan = try {
            brain.plan(job, w)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: CantStart) {
            missing(job, e)
            return
        } catch (e: Exception) {
            job(job.id) { copy(paused = true) }
            sema("I ran into a problem while writing the plan: ${(e.message ?: "unexpected error").trimEnd('.')}. Tap Continue to try again.", job.projectId)
            return
        }
        job(job.id) {
            copy(
                title = plan.title,
                steps = plan.steps,
                plan = plan.doc,
                phase = Phase.PLAN_READY,
                workspaceId = plan.workspaceId ?: workspaceId,
                baseSha = plan.baseSha ?: baseSha,
                branch = plan.branch ?: branch,
            )
        }
        plan.notes.forEach { (who, text) ->
            set {
                copy(
                    nextId = nextId + 1,
                    projects = projects.map { p ->
                        if (p.id == job.projectId) p.copy(notes = p.notes + Note(nextId, who, text)) else p
                    },
                )
            }
        }
        add(Item(0, job.projectId, job.id, Kind.PLAN, "Plan ready: ${plan.title}", "${plan.steps.size} steps."))
        sema("The plan has ${plan.steps.size} steps and ends with a build you can try. Change anything you like, or press Start.", job.projectId, opens = w.items.last().id)
    }

    /** The job stops until what is missing is there, and Sema says what that is, once. */
    private fun missing(job: Job, what: CantStart) {
        job(job.id) { copy(paused = true, waitsFor = what.missing) }
        if (w.chat.lastOrNull { !it.mine && it.projectId == job.projectId }?.text != what.message) sema(what.message!!, job.projectId)
    }

    /** What was missing is there now. */
    fun arrived(what: Missing) {
        if (w.jobs.none { it.waitsFor == what }) return
        set { copy(jobs = jobs.map { if (it.waitsFor == what) it.copy(paused = false, waitsFor = null) else it }) }
        go()
    }

    /** The change on GitHub was brought up to date, so its files start from there now. */
    fun caughtUp(jobId: Int, base: String, head: String) = job(jobId) { copy(baseSha = base, headSha = head, treeSha = head) }

    private suspend fun doSteps(job: Job, steps: List<Step>) {
        if (steps.isEmpty()) { finish(job.id); return }
        steps.forEach { s -> step(job.id, s.id) { copy(state = StepState.WORKING, log = emptyList()) } }
        kotlinx.coroutines.coroutineScope { steps.forEach { s -> launch { one(job.id, s.id) } } }
        w.job(job.id)?.let { if (it.phase == Phase.WORKING && allDone(it)) finish(it.id) }
    }

    private suspend fun one(jobId: Int, stepId: Int) {
        val job = w.job(jobId) ?: return
        val step = job.steps.first { it.id == stepId }
        fun handle(work: Work) {
            fun end(state: StepState) = step(jobId, stepId) { copy(state = state) }
            when (work) {
                is Work.Line -> step(jobId, stepId) { copy(log = log + work.text) }
                is Work.Note -> set {
                    copy(
                        nextId = nextId + 1,
                        projects = projects.map { p ->
                            if (p.id == job.projectId) p.copy(notes = p.notes + Note(nextId, work.who, work.text, work.problem)) else p
                        },
                    )
                }
                Work.Done -> end(StepState.DONE)
                is Work.Asks -> {
                    end(StepState.WAITING)
                    add(Item(0, job.projectId, jobId, Kind.QUESTION, work.title, work.sub, work.body, work.options, stepId = stepId))
                    sema("I got to a choice that's yours. The rest waits until you pick.", job.projectId, opens = w.items.last().id)
                }
                is Work.Stuck -> {
                    end(StepState.STUCK)
                    set { copy(trouble = trouble.copy(stickNext = false)) }
                    add(Item(0, job.projectId, jobId, Kind.STUCK, work.title, "Nothing is lost.", "${work.broke} ${work.why} ${work.next}",
                        listOf(Option("Try another way", "Starts this step over."), Option("Leave this step out", "The rest of the plan goes on.")), stepId = stepId, broke = work.broke, why = work.why, next = work.next))
                    sema("I'm stuck on “${step.title}”. ${work.broke} ${work.why}\n\n${work.next} Or do you see another way?", job.projectId, opens = w.items.last().id)
                }
                is Work.Built -> {
                    end(StepState.DONE)
                    val build = (w.project(job.projectId)?.lastBuild ?: 0) + 1
                    set { copy(projects = projects.map { if (it.id == job.projectId) it.copy(lastBuild = build) else it }) }
                    job(jobId) {
                        copy(
                            phase = Phase.REVIEW,
                            fixing = false,
                            branch = work.branch ?: branch,
                            baseSha = work.baseSha ?: baseSha,
                            headSha = work.headSha ?: headSha,
                            prNumber = work.prNumber ?: prNumber,
                            prUrl = work.prUrl ?: prUrl,
                            workspaceId = work.workspaceId ?: workspaceId,
                        )
                    }
                    add(
                        Item(
                            0, job.projectId, jobId, Kind.BUILD, "${job.title} is ready${if (work.realBuild && work.webPreviewPath == null) "" else " to try"}", work.sub,
                            findings = work.findings, fix = work.fix, build = build, stepId = stepId,
                            diff = work.diff, webPreviewPath = work.webPreviewPath, prUrl = work.prUrl, realBuild = work.realBuild, pictures = work.pictures, install = work.install,
                        ),
                    )
                    sema("${job.title} is ready${if (work.realBuild && work.webPreviewPath == null) "" else " to try"}. ${found(work.findings, work.realBuild)}", job.projectId, opens = w.items.last().id)
                }
            }
        }
        try {
            brain.work(step, job, w).collect(::handle)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: CantStart) {
            step(jobId, stepId) { copy(state = StepState.QUEUED, log = emptyList()) }
            missing(job, e)
        } catch (e: Exception) {
            handle(
                Work.Stuck(
                    "Stuck on “${step.title}”",
                    e.message ?: "This step hit an unexpected error.",
                    "The step stopped before finishing, so everything from before it stayed untouched.",
                    "Try again, or tell me what to change.",
                ),
            )
        }
    }

    /** Every step ended without a build, because you left the build step out. */
    private fun finish(jobId: Int) {
        val job = w.job(jobId) ?: return
        job(jobId) { copy(phase = Phase.DONE) }
        sema("${job.title} is finished. You left the build out, so there's nothing to try yet.", job.projectId)
    }

    fun pause(jobId: Int, on: Boolean) {
        val runs = w.job(jobId)?.let { j -> j.phase == Phase.PLANNING || j.steps.any { it.state == StepState.WORKING } } == true
        job(jobId) { copy(paused = on, waitsFor = if (on) waitsFor else null) }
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
        sema(w.job(item.jobId)?.steps?.firstOrNull { it.state == StepState.QUEUED }?.let { "Starting with “${it.title}”. I'll only stop if something is yours to decide." } ?: "Starting now.", item.projectId)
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
                sema("Changing the plan now. The new one goes back to your Inbox.", item.projectId)
            }
            Kind.STUCK -> {
                val out = answer.startsWith("Leave")
                close(id, if (out) "You left it out" else "You said: $answer")
                // Your own idea goes to whoever does the step, word for word.
                val mine = item.options.none { it.label == answer }
                if (mine) job(item.jobId) { copy(answers = answers + answer) }
                item.stepId?.let { step(item.jobId, it) { copy(state = if (out) StepState.SKIPPED else StepState.QUEUED, log = emptyList()) } }
                sema(if (mine) "Good, let's try it your way. That step starts over with it." else if (out) "Leaving that step out. The rest goes on." else "Starting that step over, a different way.", item.projectId)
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
        val before = w.project(item.projectId)?.kept
        close(id, "You kept it")
        job(item.jobId) { copy(phase = Phase.DONE) }
        val files = w.job(item.jobId)?.takeIf { item.realBuild && it.prNumber == null }?.workspaceId
        if (files != null) set { copy(projects = projects.map { if (it.id == item.projectId) it.copy(kept = files) else it }, items = items.map { if (it.id == id) it.copy(keptBefore = before) else it }) }
        val title = w.job(item.jobId)?.title; val name = w.project(item.projectId)?.name
        sema((if (title == name) "Kept. $name has its first version." else "Kept. $title is part of $name now.") + " Use it for a bit, and tell me the first thing that bugs you.", item.projectId)
        go()
    }

    /** A plan that another AI wrote for one of your apps. It goes to your Inbox, and nothing starts before you press Start. */
    fun handed(plan: com.emilioeh.semachorus.work.Handed) {
        if (w.jobs.any { it.handedAs == plan.from }) return
        val name = plan.app.substringAfter('/').replaceFirstChar { it.uppercase() }
        val project = w.projects.firstOrNull { it.repo.equals(plan.app, true) } ?: Project("p${w.nextId}", name, plan.wish, repo = plan.app).also { set { copy(nextId = nextId + 1, projects = projects + it) } }
        val id = w.nextId; val title = shortTitle(plan.wish, project.name)
        val job = Job(id, project.id, title, plan.wish, phase = Phase.PLAN_READY, steps = com.emilioeh.semachorus.ai.BenchBrain.steps(project.name), workspaceId = "job-$id", handed = plan.text, handedAs = plan.from,
            plan = PlanDoc(plan.goals, listOf("Nothing goes into ${project.name} itself until you say so."), (if (plan.tests.isEmpty()) "It came without tests, so try it closely yourself. " else "It's only right when these pass: ${plan.tests.joinToString("; ") { it.trimEnd('.') }}. ") + com.emilioeh.semachorus.ai.BenchBrain.LONG))
        set { copy(nextId = nextId + 1, jobs = jobs + job) }
        add(Item(0, project.id, id, Kind.PLAN, "Plan ready: $title", "Written by another AI, for me to build."))
        sema("A plan for ${project.name} came in over GitHub: “$title”. Read it, and press Start if it's what you want.", project.id, opens = w.items.last().id)
    }

    /** The change waits on GitHub as a pull request at [link]. Your main version is untouched. */
    fun keptOnGitHub(id: Int, link: String) {
        val item = w.item(id)?.takeIf { it.open } ?: return
        close(id, "You kept it")
        set { copy(items = items.map { if (it.id == id) it.copy(prUrl = link) else it }) }
        job(item.jobId) { copy(phase = Phase.DONE, prUrl = link) }
        sema("It's on GitHub now, as a change that waits for you. ${w.project(item.projectId)?.name} itself stays as it is until you merge it there.", item.projectId)
        go()
    }

    fun fix(id: Int, words: String) {
        val item = w.item(id)?.takeIf { it.open } ?: return
        close(id, "You asked for a fix")
        job(item.jobId) { copy(answers = answers + words) }
        more(item.jobId, words, "On it. The next build has the change.")
        go()
    }

    fun drop(id: Int) {
        val item = w.item(id)?.takeIf { it.open } ?: return
        close(id, "You threw it away")
        job(item.jobId) { copy(phase = Phase.DROPPED) }
        sema("Thrown away. ${w.project(item.projectId)?.name} stays as it was. Tell me what was off about it, and I'll try another way.", item.projectId)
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
        // On GitHub it's done: the change is in the main version, or its branch is gone.
        if (item.kind == Kind.BUILD && item.realBuild && (job.prNumber != null || item.prUrl != null)) return false
        return !item.open && item.kind != Kind.PLAN && item.kind != Kind.STUCK && job.phase in listOf(Phase.DONE, Phase.DROPPED, Phase.REVIEW) &&
            w.items.none { it.jobId == item.jobId && it.open } && (item.kind != Kind.BUILD || w.items.none { it.jobId == item.jobId && it.kind == Kind.BUILD && it.id > id })
    }

    fun reopen(id: Int) {
        if (!canReopen(id)) return
        val item = w.item(id) ?: return
        set { copy(items = items.map { if (it.id == id) it.copy(outcome = null, at = now()) else it }) }
        if (item.kind == Kind.BUILD) {
            job(item.jobId) { copy(phase = Phase.REVIEW) }
            if (item.realBuild && w.project(item.projectId)?.kept == w.job(item.jobId)?.workspaceId) set { copy(projects = projects.map { if (it.id == item.projectId) it.copy(kept = item.keptBefore) else it }) }
        }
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
        val id = "p${w.nextId}"
        set { copy(nextId = nextId + 1, projects = projects + Project(id, name?.trim()?.ifEmpty { null } ?: "New app", idea.trim(), listOf(Note(nextId, "You", idea.trim())), unnamed = name.isNullOrBlank())) }
        return id
    }

    fun connect(repo: String, about: String): String {
        val id = "p${w.nextId}"
        set { copy(nextId = nextId + 1, projects = projects + Project(id, repo, about, repo = repo)) }
        sema("$repo is connected. What bugs you most about it right now?", id, listOf("Add a dark mode", "Make it fit the cover screen"))
        return id
    }

    fun noteAboutYou(text: String) { if (text.isNotBlank()) set { copy(nextId = nextId + 1, aboutYou = aboutYou + Note(nextId, "You", text.trim())) } }
    fun forgetAboutYou(noteId: Int) = set { copy(aboutYou = aboutYou.filterNot { it.id == noteId }) }
    fun note(projectId: String, text: String) {
        if (text.isBlank()) return
        set { copy(nextId = nextId + 1, projects = projects.map { if (it.id == projectId) it.copy(notes = it.notes + Note(nextId, "You", text.trim())) else it }) }
    }
    fun removeNote(projectId: String, noteId: Int) = set { copy(projects = projects.map { p -> if (p.id == projectId) p.copy(notes = p.notes.filterNot { it.id == noteId }) else p }) }

    fun settings(change: Settings.() -> Settings) = set { copy(settings = settings.change()) }

    fun trouble(change: Trouble.() -> Trouble) {
        set { copy(trouble = trouble.change()) }
        if (trouble.stops) interrupt(onlyWork = !trouble.hot) else go()
    }

    /** Puts a whole world in place: the samples, an empty start, or the moment before your last tap. */
    fun replace(world: World) {
        state.value = settle(world)
        running?.cancel()
        go()
    }
}

/**
 * Work from a version of this app that couldn't build yet. Plans that weren't finished get written again, this time for
 * real. A made-up build stays where it is, marked as a sample, so nothing you decided goes missing.
 */
fun World.forReal(): World {
    val redo = jobs.filter { !isSample(it.projectId) && it.workspaceId == null && it.phase in listOf(Phase.PLAN_READY, Phase.WORKING) && items.none { i -> i.jobId == it.id && i.kind == Kind.BUILD } }.map { it.id }.toSet()
    if (redo.isEmpty()) return this
    return copy(
        jobs = jobs.map { if (it.id in redo) it.copy(phase = Phase.PLANNING, steps = emptyList(), plan = null, paused = false) else it },
        items = items.map { if (it.jobId in redo && it.open) it.copy(outcome = "Planned again, for real this time") else it },
    )
}

/** What the build check found, in one line. */
private fun found(all: List<Finding>, real: Boolean): String {
    val bad = all.filter { it.problem }
    return when (bad.size) {
        // "No problems" is only true when something was really looked at.
        0 -> if (real && all.none { it.good }) "${all.firstOrNull()?.text ?: "Nothing is checked yet"}. So look at it closely before you decide." else if (real) all.filter { it.good }.joinToString(". ") { it.text } + ". Whether it does what you meant is yours to say." else "I found no problems. Try it anyway, you'll see things I can't."
        1 -> "One problem: ${bad[0].text.replaceFirstChar { it.lowercase() }}. Try it first, then decide."
        else -> "${bad.size} problems, and the first is that ${bad[0].text.replaceFirstChar { it.lowercase() }}. Try it first, then decide."
    }
}

/**
 * Older builds named a project after your first words, also when those said nothing, like "Ok help me build an app".
 * Those get a name from your answers, everywhere the old one stands.
 */
fun World.withNames(): World = projects.fold(this) { w, p ->
    val job = w.jobs.firstOrNull { it.projectId == p.id && it.newProject }
    if (p.unnamed || p.repo != null || job == null || Interview.hasSubject(p.name) || !p.about.contains(p.name, ignoreCase = true)) return@fold w
    Interview.plainName(job)?.let { w.called(p.id, it) } ?: w
}

/** Gives a project another name, also where its first version carries it. */
fun World.called(projectId: String, name: String): World {
    val job = jobs.firstOrNull { it.projectId == projectId && it.newProject }
    return copy(projects = projects.map { if (it.id == projectId) it.copy(name = name, unnamed = false) else it }, jobs = jobs.map { if (it.id == job?.id) it.copy(title = name) else it },
        items = items.map { if (job != null && it.jobId == job.id) it.copy(title = it.title.replace(job.title, name)) else it })
}

/** "Build me a pantry tracker" becomes "Pantry tracker". */
fun projectName(idea: String): String {
    val short = shortTitle(idea, max = 200).replace(Regex("^(help me |i need |i want |i'd like |maybe |something (to|for|that) )+", RegexOption.IGNORE_CASE), "")
        .replace(Regex("^(build|building|make|making|create|creating|start|add) (me )?((a|an|the|my|some) )?(new )?", RegexOption.IGNORE_CASE), "").replace(Regex("^((a|an|the|my) )?(small |simple |little |new )*(app|project)( (for|to|that|about) )", RegexOption.IGNORE_CASE), "")
    val core = short.lineSequence().first().substringBefore(" that ").substringBefore(" which ").substringBefore(" for ").substringBefore(" to ").substringBefore(" with ").substringBefore(",").trim().ifBlank { "New project" }
    return (if (core.length <= 24) core else core.take(25).substringBeforeLast(' ')).trim().replace(Regex("( (on|in|of|my|the|a|an|and|or))+$", RegexOption.IGNORE_CASE), "").replaceFirstChar { it.uppercase() }
}
