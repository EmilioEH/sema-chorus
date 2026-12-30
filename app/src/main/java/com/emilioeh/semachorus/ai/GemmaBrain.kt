package com.emilioeh.semachorus.ai

import com.emilioeh.semachorus.*
import com.emilioeh.semachorus.talk.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

/**
 * Sema's own voice: Gemma 4 on the phone. It answers you, asks the questions before a plan and names new projects.
 * Planning, building and checking are [work]'s part, and so is the talking until the model is downloaded.
 *
 * A message takes a few short turns. First the model says what the message means, by picking from a list that the app
 * wrote. Then, only if you were asking or talking, it writes the answer, with the few rules that fit that kind of talk.
 * Your request itself is never reworded: the planner gets your exact words.
 */
class GemmaBrain(
    private val voice: Talker,
    private val work: Brain,
    private val ready: () -> Boolean,
    private val now: () -> Long = System::currentTimeMillis,
    private val note: (String) -> Unit = {},
    private val can: () -> Able = { Able() },
    /** Where Sema looks things up. Null when it can't. */
    private val look: Looker? = null,
    /** The words it is looking for right now, and null when it is done. */
    private val looking: (String?) -> Unit = {},
    /** Read-only GitHub status lookup. Null when unavailable. */
    private val githubStatus: GitHubStatus? = null,
    /** A writes and B checks, when you chose that. Without it, or while a model is missing, [voice] does everything. */
    private val duo: Duo? = null,
    /** Say under each answer how long it took and who wrote it. */
    private val clocks: Boolean = false,
) : Brain by work {
    /** One message on its way to an answer. */
    private class Round(val said: Msg, val world: World, val scope: CoroutineScope, val wantsDraft: Boolean) {
        val clock = Clock(); var begun = false; var draft: Deferred<List<String>?>? = null
        var by = "The app wrote it."
    }
    private var round: Round? = null

    /** B, wherever it is loaded. Before its first word A gets to write, because on a phone with room for one, A has to be put away for B. */
    private val talker = object : Talker {
        override suspend fun choose(prompt: String, letters: String) = check(false) { it.choose(prompt, letters) }
        override suspend fun say(prompt: String, most: Int, heat: Float, seed: Int) = check(true) { it.say(prompt, most, heat, seed) }.also { round?.by = "B wrote it." }
        private suspend fun <T> check(writing: Boolean, work: suspend (Talker) -> T): T {
            val r = round; val d = duo?.takeIf { it.on }
            if (d == null) return if (r == null) work(voice) else r.clock.time(voice, writing, work)
            if (r != null) begin(r, d)
            val both = d.together()
            suspend fun go(who: Talker) = if (r == null) work(who) else r.clock.time(who, writing, work)
            r?.clock?.both = both
            return try { go(d.checker(both)) } catch (e: TalkFailed) { if (!both) throw e; note("[fell apart: ${e.message}]"); d.fellApart(e.message!!); r?.clock?.both = false; go(d.checker(false)) }
        }
    }

    /** [now] is when an answer from A is needed. Before that it only starts when the message looks like one for A. */
    private suspend fun begin(r: Round, d: Duo, now: Boolean = false) {
        if (r.begun || !now && !r.wantsDraft) return
        r.begun = true
        val both = d.together(); r.clock.both = both
        val work = !Moods.isLow(r.said.text) && (aboutTheApp(r.said, r.world) || isAboutWork(r.said, r.world) || Moods.isOpinion(r.said.text) || Moods.isIdea(r.said.text))
        val prompt = Drafts.ask(r.said, r.world, this@GemmaBrain.now(), work)
        suspend fun write(who: Talker) = r.clock.time(who, true) { a -> List(2) { n -> a.say(prompt, 130, if (work) .4f else .7f, r.said.id + n * 31) }.distinct() }
        r.draft = r.scope.async(start = if (both) CoroutineStart.DEFAULT else CoroutineStart.LAZY) {
            try { write(d.writer(both)) } catch (e: TalkFailed) {
                note("[A fell: ${e.message}]")
                if (!both) null else { d.fellApart(e.message!!); r.clock.both = false; try { write(d.writer(false)) } catch (e: TalkFailed) { null } }
            }
        }
        if (!both) r.draft!!.await()
    }

    /** What A wrote, when the app lets it through and B sees nothing in it that has to be looked up. */
    private suspend fun passed(said: Msg, world: World, mood: Mood?): String? {
        val r = round ?: return null; val d = duo?.takeIf { it.on } ?: return null
        begin(r, d, now = true)
        val raw = r.draft?.await() ?: return null
        raw.forEach { note("[A: ${it.replace("\n", " / ")}]") }
        val two = raw.map { Drafts.tidy(it, mood, said.text) }.filter { Drafts.fits(it, mood) }.distinct()
        if (two.isEmpty()) { note("[the app says no]"); return null }
        val letters = "ABC".take(two.size + 1)
        val likes = talker.choose(Drafts.pick(said, two, mood), letters); val best = likes.indices.maxBy { likes[it] }; note("[picks ${letters[best]} %.2f]".format(likes[best]))
        if (best == two.size) return null
        val text = two[best]
        if (mood == Mood.KNOW && Moods.admits(text)) return null
        val look = talker.choose(Drafts.needsALook(said, world, text), "AB")[0]; note("[needs a look %.2f]".format(look))
        if (look >= Drafts.LOOK) return null
        if (mood == Mood.KNOW) { val sure = talker.choose(Moods.sure(said, text), "AB")[0]; note("[sure %.2f]".format(sure)); if (sure < Moods.SURE) return null }
        r.by = "A wrote it, and B let it through."
        return text
    }

    /** An order starts work, a fresh question goes to the web, and how the work stands is written by the app. None of them needs words from A. */
    private fun wantsDraft(said: Msg, world: World) = duo?.on == true && !Moods.isChoice(said.text) && Prompts.openQuestion(said, world) == null && !Prompts.wantsApp(said.text) && !(Prompts.isOrder(said.text) && !Prompts.isQuestion(said.text)) &&
        (Moods.isOpinion(said.text) || Moods.isIdea(said.text) || !aboutTheApp(said, world) && !isAboutWork(said, world)) &&
        !(look != null && world.settings.online != false && !aboutTheApp(said, world) && Prompts.isQuestion(said.text) && (Lookup.wants(said.text) || Lookup.isFresh(said.text)))

    override suspend fun reply(said: Msg, world: World): Reply = coroutineScope {
        val r = Round(said, world, this, wantsDraft(said, world)); round = r
        try { answer(said, world).let { if (!clocks || it.text.isBlank()) it else it.copy(took = r.clock.says(if (it.searched != null) "B wrote it from the pages." else if (r.clock.calls == 0) "The app wrote it." else r.by)) } }
        finally { withContext(NonCancellable) { r.draft?.cancelAndJoin() }; round = null }
    }

    // Only when that is all you say. "Wait, what does step 2 do?" is a question.
    private val pause = Regex("^(please )?(pause|stop|hold on|wait)( please| now| it| that| the work| working)*[.! ]*$", RegexOption.IGNORE_CASE)
    private val goOn = Regex("^(please )?(resume|continue|go on|carry on|keep going)( please| now| the work| working)*[.! ]*$", RegexOption.IGNORE_CASE)

    private suspend fun answer(said: Msg, world: World): Reply {
        // "Build it, or just talking?" takes a yes or a no. Anything else is simply the next thing you say.
        if (Prompts.openQuestion(said, world)?.await == Await.BUILD) return when (Fixed.yesOrNo(said.text)) {
            true -> Reply("", does = Does.TakeAsAnswer); false -> Reply("Good. Talking is free.", light = true); null -> answer(said.copy(replyTo = null), world)
        }
        // "May I look that up?" is over as soon as you say anything else.
        if (Prompts.openQuestion(said, world)?.await == Await.LOOKUP) return if (said.text == Lookup.YES || said.text == Lookup.NO || Fixed.yesOrNo(said.text) != null || Lookup.agrees(said.text)) Reply("", does = Does.TakeAsAnswer) else answer(said.copy(replyTo = null), world)
        if (Moods.inDanger(said.text)) return Reply(Moods.HELP, does = Does.Listen)
        if (!ready()) return work.reply(said, world)
        val question = Prompts.openQuestion(said, world)
        // These need no AI, so they are right every time.
        Fixed.firstWords(said, world)?.let { return it }
        if (question?.await == Await.CLARIFY && Fixed.justBuild(said.text)) return Reply("", does = Does.JustBuild)
        if (question != null && said.text in question.chips) return Reply("", does = Does.TakeAsAnswer)
        Fixed.rename(said, world)?.let { return it }
        if (question?.await == Await.CLARIFY && Interview.unsure(said.text)) return Reply("", does = Does.TakeAsAnswer)
        if (pause.matches(said.text)) return Fixed.paused
        if (goOn.matches(said.text)) return Fixed.goingOn
        val free = question == null && world.item(said.aboutItem)?.open != true
        if (free && Gist.isMissed(said.text) && world.chat.any { it.id < said.id && !it.mine }) return Reply(Gist.own(said, world), light = true)
        if (free && Gist.pointsAtNothing(said, world)) return Reply(Gist.ABOUT_WHAT, light = true)
        if (free && Gist.isCatchingUp(said.text)) return Reply(Gist.catchUp(said, world), light = true)
        if (free) Lookup.withPlace(said, world)?.let { asked -> try { lookUp(said.copy(text = asked), world, must = true)?.let { return it } } catch (e: TalkFailed) { return Reply(e.message!!) } }
        if (question == null && Prompts.isOverview(said.text)) return Reply(world.report(said.projectId))
        if (question == null) Gist.clock(said.text, now())?.let { return Reply(it) }
        return try {
            if (question == null && Moods.isHard(said.text)) return talk(said, world, null)
            if (running(world) == null || question != null) SmallTalk.line(said, world)?.let { return Reply(it + ((if (question == null && !hello.matches(said.text.trim())) null else pickUp(said, world, question, Mood.PLAY))?.let { p -> "\n\n$p" } ?: ""), light = true) }
            if (question == null) Recall.toKeep(said.text)?.let { return Reply(Recall.kept(it), does = Does.Remember(it)) }
            if (question == null) SmallTalk.accepted(said, world)?.let { return Reply("", does = Does.StartIdea(it)) }
            Prompts.count(said.text, world)?.let { return Reply(it) }
            world.item(said.aboutItem)?.takeIf { it.open }?.let { Prompts.stuck(said.text, it) }?.let { return Reply(it) }
            if (question == null && Prompts.isQuestion(said.text)) Truth.choice(said, world)?.let { item ->
                if (Truth.compares(said.text) && item.body.isNotBlank()) return Reply(item.body)
                if (Truth.prefers(said.text)) return Reply(Truth.prefer(item.options[talker.choose(Truth.pickOption(item), Truth.letters().take(item.options.size)).let { l -> l.indices.maxBy { l[it] } }], item))
            }
            val calm = question == null && world.item(said.aboutItem)?.open != true
            if (question == null && Prompts.isScolded(said.text)) return Reply(if (said.id % 2 == 0) "That's on me. Tell me what you wanted, and I'll start from there." else "Fair. What did I miss? Say it your way, and I'll go from that.")
            if (Prompts.wantsToInstall(said.text)) return Reply((if (Truth.jobs(said, world).orEmpty().let { it.isNotEmpty() && it.all(world::madeUp) }) "That one is a sample, made up to look around in, so there's nothing to install. " else "") + Prompts.install(can().code))
            if (calm && Prompts.isDisputed(said.text)) return Prompts.disputed(said.text, world)?.let { Reply(it) } ?: aboutWork(said, world)
            if (githubStatus != null && question == null && GitHubAsk.wants(said.text)) return checkGitHub(said, world)
            // What you told Sema before gets looked up and quoted. A model would rather make something up.
            if (calm && (Prompts.isLongAgo(said.text) || Prompts.isQuestion(said.text) && Recall.aboutYou(said.text) && !Truth.aboutTheWork(said.text) && Recall.find(said, world) != null)) return Reply(Recall.find(said, world)?.let { Recall.answer(it) } ?: Recall.NOTHING)
            // "Look up how tall it is" and "who won last night?" need no guessing about what you mean.
            if (calm && !aboutTheApp(said, world) && (Lookup.wants(said.text) || Prompts.isQuestion(said.text) && Lookup.isFresh(said.text) && !Moods.isOpinion(said.text) && !Moods.isIdea(said.text))) lookUp(said, world, must = true)?.let { return it }
            if (question?.await == Await.CLARIFY && !Prompts.isQuestion(said.text) && world.projects.none { it.id != question.projectId && said.text.contains(it.name, ignoreCase = true) }) {
                val likely = talker.choose(Interview.heard(question.asks ?: question.text, said, world.job(question.awaitJob)), "ABC")
                note("[answer %.2f aside %.2f asks %.2f]".format(likely[0], likely[1], likely[2]))
                return when (Interview.heard(likely)) {
                    Interview.Heard.ANSWER -> Reply("", does = Does.TakeAsAnswer)
                    Interview.Heard.ASIDE -> talk(said, world, question)
                    Interview.Heard.ASKS_BACK -> aboutWork(said, world)
                }
            }
            // Words that can only mean one thing. A model could still take "why did everything stop" for small talk.
            if (question == null && (Prompts.isQuestion(said.text) || "?" in said.text) && !Moods.isOpinion(said.text) && !Moods.isIdea(said.text)) Truth.surely(said, world, can())?.let { return Reply(it) }
            // "What if it asked how I feel first?" is an idea to think along with. Starting on it unasked would be the wrong answer.
            if (calm && (Moods.isIdea(said.text) && !Truth.aboutTheWork(said.text) || Moods.wouldYou(said.text))) return talk(said, world, null).let { if (it.does == Does.Nothing && Moods.isProposal(said.text)) it.copy(chips = listOf(Fixed.BUILD_IT), does = Does.AskBuild) else it }
            val meanings = Prompts.meanings(said, world)
            val means = Prompts.decide(said, world, meanings, talker.choose(Prompts.pick(said, world, meanings, now(), can().code), Prompts.letters(meanings.size)))
            when (val does = means.does) {
                null, Does.Nothing -> when {
                    means.reply == Prompts.CANT && Prompts.isTelling(said.text) -> talk(said, world, question)
                    means.reply == Prompts.CANT -> (if (calm && !Lookup.isErrand(said.text) && Prompts.isQuestion(said.text) && !aboutTheApp(said, world)) lookUp(said, world, must = true) else null) ?: Reply(cant())
                    means.reply != null -> Reply(means.reply)
                    // "When I open the Habit App it's slow" is a complaint, and a job.
                    means.reply == null && calm && !Prompts.isQuestion(said.text) && world.projects.count { said.text.contains(it.name, ignoreCase = true) } == 1 && talker.choose(Prompts.wantsWork(said), "AB")[0] > .6f ->
                        Reply("", does = Does.Start(world.projects.first { said.text.contains(it.name, ignoreCase = true) }.id))
                    means.chat && question == null && isAboutWork(said, world) && !(calm && Moods.isOpinion(said.text)) -> aboutWork(said, world)
                    // "What's holding up the recipe icons?" can look like chat. "An easy recipe for dinner?" is.
                    means.chat && calm && !Moods.isOpinion(said.text) && (world.names(said.text) || Prompts.isQuestion(said.text) && Truth.names(said, world)) -> known(said, world, sure = false) ?: talk(said, world, null)
                    means.chat || calm && Moods.isOpinion(said.text) -> talk(said, world, question)
                    // "What's the tallest mountain?" can look like a question about the work, and then the only answer is "I don't know".
                    calm && said.projectId == null && !nearWork.containsMatchIn(said.text) && !world.names(said.text) && !Truth.names(said, world) && talker.choose(Moods.pick(said, world), Moods.letters())[Mood.KNOW.ordinal] > .6f -> talk(said, world, null)
                    else -> aboutWork(said, world)
                }
                // "I'm supposed to be cleaning the garage" is not a job for Sema.
                // Right after a joke, "got a better one?" is about the joke, however much it sounds like an order.
                Does.AskWhere, is Does.Start, Does.StartNewProject -> if (calm && !world.names(said.text) && !Prompts.wantsApp(said.text) && (!Prompts.isOrder(said.text) || moreOfIt.containsMatchIn(said.text)) && lastWasLight(said, world)?.let { talker.choose(Prompts.wantsWork(said, it), "AB").also { l -> note("[work after small talk %.2f]".format(l[0])) }[0] < .5f } == true) talk(said, world, null)
                    else if (calm && !Prompts.isOrder(said.text) && !world.names(said.text) && talker.choose(Prompts.wantsWork(said), "AB").also { note("[work %.2f]".format(it[0])) }[0] < .35f) talk(said, world, null)
                    else if (calm && !Prompts.isOrder(said.text) && !Prompts.wantsApp(said.text) && talker.choose(Prompts.asksOrTells(said), "AB").also { note("[asks %.2f]".format(it[0])) }[0] > .6f) aboutWork(said, world)
                    else if (does == Does.StartNewProject && !Prompts.saysBuild(said.text)) Fixed.askBuild
                    else if (does == Does.AskWhere) Fixed.askWhere(world) else Reply("", does = does)
                is Does.Pause -> if (does.on) Fixed.paused else Fixed.goingOn
                // "Could you save it somewhere else?" is your idea for the step that is stuck, not a tap on "Try another way".
                is Does.Choose -> Reply("", does = if (world.item(said.aboutItem)?.kind == Kind.STUCK && does.label.startsWith("Try") && Prompts.ownWay(said.text)) Does.TakeAsAnswer else does)
                else -> Reply("", does = does)
            }
        } catch (e: TalkFailed) { Reply(e.message!!) }
    }

    private fun running(world: World) = world.jobs.firstOrNull { j -> j.steps.any { it.state == StepState.WORKING } }

    // "Did you finish it?" gets the truth, never a joke.
    private val aboutDone = Regex("\\b(did|have|has|are|is|was|were) (you|u|it|we|the|my|that|this)\\b.*\\b(done|finish(ed)?|ready|built|build|made|make|fix(ed)?|start(ed)?|change[d]?|gone|safe|saved|lost|broken?|broke|push(ed)?)\\b", RegexOption.IGNORE_CASE)
    private val nearWork = Regex("\\b(it|this|that|these|they|you|your|u|we|my|our|i|me|sema|gemma|apps?|builds?|projects?|plans?|inbox|steps?|jobs?|work|phone|data|settings?|start|done|finished|waiting|running|checks?|passed)\\b", RegexOption.IGNORE_CASE)
    private val pointing = Regex("\\b(it|this|that|these|those|they|my|now|happened|broke|break|here)\\b", RegexOption.IGNORE_CASE)
    private fun isAboutWork(said: Msg, world: World): Boolean {
        val asks = Prompts.isQuestion(said.text) || Regex("^(explain|tell me (about|what|why|how))\\b", RegexOption.IGNORE_CASE).containsMatchIn(said.text.trim())
        return asks && (aboutDone.containsMatchIn(said.text) || world.item(said.aboutItem)?.open == true && pointing.containsMatchIn(said.text) || world.names(said.text))
    }
    private fun World.names(text: String) = (projects.map { it.name } + jobs.filter { it.live }.map { it.title }).any { text.contains(it, ignoreCase = true) }

    private val moreOfIt = Regex("\\b(one|ones|another|it|that|this|again|more)\\b", RegexOption.IGNORE_CASE)
    private fun lastWasLight(said: Msg, world: World) = world.chat.lastOrNull { it.id < said.id && !it.mine }?.takeIf { it.light }?.text

    // "We have four remotes and none of them work" isn't about the work, even when it sounds like a report.
    private suspend fun aboutWork(said: Msg, world: World): Reply = known(said, world) ?: if (Prompts.openQuestion(said, world) == null && world.item(said.aboutItem)?.open != true && !Prompts.isQuestion(said.text) && "?" !in said.text && !world.names(said.text) && !Truth.names(said, world) && !Prompts.isDisputed(said.text) && !aboutSema.containsMatchIn(said.text)) talk(said, world, null) else Reply(written(said, Prompts.answer(said, world, now(), can().code), null) ?: "I don't have an answer to that.")

    /** What the saved work answers completely is written by the app, so nothing gets concluded that isn't there. */
    private suspend fun known(said: Msg, world: World, sure: Boolean = true): Reply? {
        if (Prompts.openQuestion(said, world) != null) return null
        Truth.surely(said, world, can())?.let { return Reply(it) }
        val likely = talker.choose(Truth.pick(said, world), Truth.letters())
        val asks = Truth.decide(said, likely)
        note("[$asks %.2f]".format(likely.max()))
        if (asks == Asks.OTHER) return null
        var jobs = Truth.jobs(said, world)
        // "How long do I boil an egg?" is not about any job.
        if (!sure && asks <= Asks.TIME && jobs.isNullOrEmpty()) return null
        if (jobs == null && asks <= Asks.TIME && !Truth.unknownApp(said, world)) {
            val all = world.jobs.filter { it.phase != Phase.DROPPED && (said.projectId == null || it.projectId == said.projectId) }.sortedBy { it.live }.takeLast(8)
            if (all.isNotEmpty()) { val which = talker.choose(Truth.pickJob(said, world, all), Truth.letters().take(all.size + 2)); note("[which job %.2f]".format(which.max())); which.indices.maxBy { which[it] }.let { if (it < all.size && which[it] > Truth.SURE) jobs = listOf(all[it]) else if (it <= all.size && asks != Asks.TIME) jobs = Truth.all(world) } }
        }
        // "How long until my battery is dead?" names something that isn't work.
        if (asks == Asks.TIME && jobs == null && !Truth.unknownApp(said, world)) return null
        return Truth.answer(asks, jobs, said, world, can())?.let { Reply(it) }
    }

    // "Are you ChatGPT?" and "did you push it?" are about Sema and this app. The answers are in the saved facts and rules.
    private val aboutSema = Regex("\\b(you|your|yours|u|ur|sema)\\b", RegexOption.IGNORE_CASE)

    private suspend fun talk(said: Msg, world: World, question: Msg?): Reply {
        val duo = duo?.on == true
        if (!duo) Moods.yesAnd(said.text)?.let { return Reply(it) }
        // "How do I get wine out of a shirt?" can look like a wish for an idea. It wants to know something.
        val mood = Moods.decide(said, talker.choose(Moods.pick(said, world), Moods.letters())).let { if (it == Mood.IDEA && Lookup.isHowTo(said.text)) Mood.KNOW else it }
        if (mood == Mood.CANT) return Reply(cant())
        if (mood == Mood.KNOW && aboutSema.containsMatchIn(said.text)) return aboutWork(said, world)
        if (mood == Mood.KNOW && question == null && nearWork.containsMatchIn(said.text)) known(said, world, sure = false)?.let { return it }
        val own = if (duo && question == null && !Moods.isChoice(said.text)) passed(said, world, mood) else null
        // Something it can read beats something it thinks it knows.
        if (own == null && mood == Mood.KNOW && question == null && world.settings.online == true) lookUp(said, world, must = false)?.let { return it }
        val before = if (mood == Mood.PLAY) world.chat.filter { !it.mine }.takeLast(6).map { it.text } else emptyList()
        if (duo && own == null) Moods.yesAnd(said.text)?.let { return Reply(it) }
        var text = own ?: written(said, Moods.answer(said, world, mood), mood, before) ?: Moods.instead(mood)
        var sure = 1f
        if (own == null && mood == Mood.KNOW && !Moods.admits(text)) {
            sure = talker.choose(Moods.sure(said, text), "AB")[0]
            if (sure < Moods.SURE) { note("[thrown out: $text]"); text = Moods.DONT_KNOW }
        }
        // It doesn't know, and a page might. The first time, it asks whether it may look.
        if (mood == Mood.KNOW && question == null && world.settings.online == null && Moods.admits(text)) lookUp(said, world, must = false)?.let { return it }
        if (mood == Mood.KNOW && question == null && Moods.admits(text) && !Gist.hasSubject(said.text)) text = Gist.ASK_BACK
        if (mood == Mood.PLAY && Gist.aboutLast(said, world)) talker.choose(Gist.sense(said, world, text), "AB")[0].let { note("[sense %.2f]".format(it)); if (it < .5f) { note("[a riddle: $text]"); text = Gist.FAIR } }
        note("[$mood${if (sure < 1f) " %.2f".format(sure) else ""}]")
        if (mood == Mood.LOW) return Reply(text, does = Does.Listen)
        return Reply(text + (pickUp(said, world, question, mood)?.let { "\n\n$it" } ?: ""), light = mood == Mood.PLAY)
    }

    private fun cant() = if (look == null) Prompts.CANT else Lookup.CANT
    private fun aboutTheApp(said: Msg, world: World) = world.names(said.text) || !Lookup.wants(said.text) && (Truth.aboutTheWork(said.text) || Truth.names(said, world) || inHere.containsMatchIn(said.text))
    private val inHere = Regex("\\b(builds?|inbox|jobs?|steps?|plans?|sema|the check|(this|the|my|our) (app|project|settings|work))\\b", RegexOption.IGNORE_CASE)

    /**
     * Looks something up online and answers from what the pages say. Null when Sema should answer without it: there is
     * nothing to look with, or a question about your own life. [must] means that there is no good answer without a page.
     */
    private suspend fun lookUp(said: Msg, world: World, must: Boolean): Reply? {
        if (look == null || Lookup.isYours(said.text) || !Lookup.wants(said.text) && (world.names(said.text) || inHere.containsMatchIn(said.text)) || Moods.isHard(said.text)) return null
        // Nothing in the words that a page could answer. Then asking back beats searching for "the situation".
        if (!Gist.hasSubject(said.text) && !Gist.followsUp(said, world)) {
            val before = world.chat.lastOrNull { it.id < said.id && it.mine }
            if (!Lookup.wants(said.text) || before == null || !Gist.hasSubject(before.text)) return if (must) Reply(Gist.ASK_BACK) else null
        }
        // Sema can't see where you are. The first shop with that name is somebody else's.
        if (Lookup.needsPlace(said.text)) return Reply(Lookup.WHERE)
        if (Lookup.whichGame(said.text) && !Gist.followsUp(said, world)) return Reply(Lookup.WHICH_GAME)
        if (world.settings.online == false) return if (must) Reply(Lookup.OFF) else null
        if (Private.safe(said.text, said, world) == null && !Private.canLeaveOut(said, world)) return if (must) Reply(Lookup.PRIVATE) else null
        if (world.settings.online == null) return Reply(Lookup.ASK, listOf(Lookup.YES, Lookup.NO), Does.AskOnline)
        val raw = Prompts.clean(talker.say(Lookup.words(said, world), 40, .2f, said.id)).lines().first()
        val words = Private.safe(raw, said, world) ?: run { note("[kept in: $raw]"); return if (must) Reply(Lookup.PRIVATE) else null }
        if (!Gist.hasSubject(words)) { note("[nothing to search for: $words]"); return if (must) Reply(Gist.ASK_BACK) else null }
        note("[looked up: $words]")
        looking(words)
        try {
            val found = try { searched(look, words).filter { Lookup.site(it.address).isNotEmpty() } } catch (e: java.io.IOException) { note("[${e.message}]"); return if (must) Reply(if ("too many" in e.message.orEmpty()) Lookup.BUSY else Lookup.OFFLINE) else null }
            val read = Lookup.best(found, said, words)
            if (read.isEmpty()) return if (must) Reply(Lookup.NOTHING, searched = words) else null
            val pages = read.map { WebPage(it.title.ifBlank { Lookup.site(it.address) }, it.address) }
            repeat(2) { n ->
                val text = Manners.tidy(Prompts.clean(talker.say(Lookup.answer(said, read, Lookup.day(now())), 160, .2f, said.id + n * 31)), Mood.KNOW)
                val holds = when {
                    text.isBlank() || Manners.broken(text) != null || !Manners.fits(text, Mood.KNOW) -> 0f
                    Moods.admits(text) -> 1f
                    !Lookup.numbersHold(text, said, read) -> { note("[a number that isn't on the pages: $text]"); 0f }
                    else -> talker.choose(Lookup.holds(said, read, text), "AB")[0].also { note("[holds %.2f]".format(it)) }
                }
                if (holds >= Lookup.HOLDS) return Reply(text, searched = words, pages = pages)
                note("[again: $text]")
                // One sentence that says too much threw out the right one next to it, like a price with a coupon that had ended.
                if (n == 1 && holds > 0f) for (one in Lookup.alone(text)) {
                    val sure = if (!Lookup.numbersHold(one, said, read)) 0f else talker.choose(Lookup.holds(said, read, one), "AB")[0]
                    note("[alone %.2f: $one]".format(sure))
                    if (sure >= Lookup.ALONE) return Reply(one, searched = words, pages = pages)
                }
            }
            val quotes = Lookup.quotes(said, words, read)
            if (quotes.isNotEmpty()) talker.choose(Lookup.pickQuote(said, quotes), "ABCDEF".take(quotes.size + 1)).let { l ->
                val best = l.indices.maxBy { l[it] }; note("[quote ${"ABCDEF"[best]} %.2f]".format(l[best]))
                if (best < quotes.size && l[best] >= .6f) return Reply(Lookup.quoted(quotes[best]), searched = words, pages = pages.filter { it.address == quotes[best].first.address })
            }
            return Reply(Lookup.NOTHING, searched = words, pages = pages)
        } finally { looking(null) }
    }

    private suspend fun searched(look: Looker, words: String): List<Found> { val from = System.nanoTime(); try { return look.find(words) } finally { round?.clock?.let { it.search += System.nanoTime() - from } } }

    /** Checks open pull requests and the latest GitHub check run, strictly read-only. */
    private suspend fun checkGitHub(said: Msg, world: World): Reply {
        if (!can().github) return Reply(GitHubAsk.NOT_CONNECTED)
        if (world.trouble.offline) return Reply(GitHubAsk.OFFLINE)
        val repos = GitHubAsk.connected(world).mapNotNull { it.repo }
        if (repos.isEmpty()) return Reply(GitHubAsk.NO_REPOS)
        val repo = GitHubAsk.repo(said, world) ?: return Reply(GitHubAsk.whichRepo(repos))
        looking("GitHub: $repo")
        return try {
            Reply(githubStatus?.check(repo) ?: GitHubAsk.FAILED)
        } finally {
            looking(null)
        }
    }

    /** Up to three tries. [mood] is null for words about the work. */
    private suspend fun written(said: Msg, prompt: String, mood: Mood?, before: List<String> = emptyList()): String? {
        val taken = before + if (mood == Mood.PLAY || mood == Mood.IDEA || mood == Mood.LOW) Moods.lines else emptyList()
        repeat(3) { n ->
            val text = Manners.tidy(Prompts.clean(talker.say(prompt, heat = mood?.heat ?: .2f, seed = said.id + n * 31)), mood)
            if (text.isNotBlank() && Manners.broken(text) == null && Manners.fits(text, mood) && !Manners.copied(text, taken)) return text
            note("[again: $text]")
        }
        return null
    }

    private val hello = Regex("^(hi|hey|hello|yo|morning|good (morning|afternoon|evening)|sup|hiya|what's up)( there| again| sema)*[.! ]*$", RegexOption.IGNORE_CASE)

    /** You wandered off in the middle of something. Sema plays along, and the app remembers where you were. Once, not every time. */
    private fun pickUp(said: Msg, world: World, question: Msg?, mood: Mood): String? {
        if (mood == Mood.WRONG) return null
        if (question != null) {
            if (question.asks != null) return null
            val name = world.project(question.projectId)?.takeIf { !it.unnamed }?.name
            return "Back to ${name ?: "your app"}: ${Regex("(?<=[.!?])\\s+").split(question.text).last()}"
        }
        if (said.aboutItem != null || mood != Mood.PLAY) return null
        val last = world.chat.lastOrNull { it.id < said.id && !it.mine }
        val item = when {
            last?.projectId != null -> world.waitingItems(last.projectId).firstOrNull()
            hello.matches(said.text.trim().replace('’', '\'')) -> world.waitingItems(said.projectId).firstOrNull()
            else -> null
        } ?: return null
        val job = world.job(item.jobId)?.title ?: return null
        return when (item.kind) {
            Kind.BUILD -> "Also, “$job” is ready whenever you want to try it."
            Kind.PLAN -> "Also, the plan for “$job” is ready whenever you want to read it."
            Kind.QUESTION, Kind.PICK -> "Also, “$job” can go on once you pick."
            Kind.STUCK -> "Also, “$job” is still stuck, whenever you want to look at it."
        }
    }

    override suspend fun nextQuestion(job: Job, world: World): Question? {
        if (!ready()) return work.nextQuestion(job, world)
        val aim = Interview.next(job) ?: return null
        // Without a question the plan just gets written. That is better than losing the request.
        return try {
            if (aim == Interview.Aim.PURPOSE || aim == Interview.Aim.ANYTHING) return Interview.instead(aim, job)?.copy(aim = aim.name)
            if (aim == Interview.Aim.CHANGE) {
                // Pushing back starts with what you're after.
                Interview.catches(job.ask)?.let { return Question("One catch with that: $it. What are you hoping it does for you?", aim = aim.name) }
                val clear = talker.choose(Interview.clear(job, world), "AB")[0]
                note("[clear %.2f]".format(clear))
                if (clear > Interview.CLEAR) return null
            }
            val prompt = Interview.ask(job, world, aim)
            for (n in 0..2) {
                val wrote = talker.say(prompt, most = 130, heat = .3f, seed = job.id + n * 31)
                Interview.question(wrote, aim)?.takeIf { Manners.broken(it.text) == null }?.let { q -> return q.copy(text = (if (aim == Interview.Aim.FIRST) Interview.warning(job)?.let { "$it " }.orEmpty() else "") + q.text, aim = aim.name) }
                note("[again: $wrote]")
            }
            Interview.instead(aim)?.copy(aim = aim.name)
        } catch (e: TalkFailed) { null }
    }

    override suspend fun name(job: Job, world: World): String? {
        if (!ready()) return work.name(job, world)
        if (!Interview.subject(job)) return null
        return try {
            for (n in 0..1) { val wrote = talker.say(Interview.name(job), most = 12, heat = .2f, seed = job.id + n * 31); Interview.readName(wrote, job)?.let { return it }; note("[name again: $wrote]") }
            Interview.plainName(job)
        } catch (e: TalkFailed) { Interview.plainName(job) }
    }
}
