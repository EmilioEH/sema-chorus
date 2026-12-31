package com.emilioeh.semachorus.ai

import com.emilioeh.semachorus.*
import com.emilioeh.semachorus.talk.*

/**
 * Sema's own voice: a model on the phone. It answers you, asks the questions before a plan and names new projects.
 * Planning, building and checking are [work]'s part, and so is the talking until the model is downloaded.
 *
 * The model answers first, in one conversation: see [Conversation]. The app keeps only what must always be right:
 * someone in danger, private words in a search, starting and stopping work, and what is said about the work.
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
    /** The answer so far, while it is being written. Null when there is none. */
    private val saying: (String?) -> Unit = {},
    /** What it is doing for the answer, step by step, while it does it. */
    private val doing: (List<Did>) -> Unit = {},
    /** Where the forecast comes from. Null when it can't look. */
    private val skies: Skies? = null,
    /** Fahrenheit, where people use that. */
    private val fahrenheit: Boolean = java.util.Locale.getDefault().country in setOf("US", "BS", "BZ", "KY", "PW", "LR"),
) : Brain by work {
    private var steps = Steps(show = doing)
    private var clock = Clock()
    /** Another try has to come out differently. */
    private val Msg.seed get() = id + tries * 977
    private fun a() = duo?.takeIf { it.on }?.writer

    /** B, with a stopwatch. */
    private val talker = object : Talker {
        override suspend fun choose(prompt: String, letters: String) = clock.time(voice, false) { it.choose(prompt, letters) }
        override suspend fun say(prompt: String, most: Int, heat: Float, seed: Int) = clock.time(voice, true) { it.say(prompt, most, heat, seed) }
    }

    override suspend fun reply(said: Msg, world: World): Reply {
        clock = Clock(); steps = Steps(show = doing); clock.woke = { steps.woke(it) }; saying(null)
        val r = try { answer(said, world) } catch (e: TalkFailed) { Reply(e.message!!) }
        return if (!clocks || r.text.isBlank()) r else r.copy(took = clock.says(r.from?.first()?.isDigit() == true || r.searched != null && steps.done().any { d -> d.what == What.WEATHER }).let { if (steps.done().any { d -> d.what == What.WEATHER }) it.replace("what the pages say", "the forecast") else it }, did = steps.done())
    }

    // Only when that is all you say. "Wait, what does step 2 do?" is a question.
    private val pause = Regex("^(please |ok(ay)? |you can )*(hang on,? |hold on,? |wait,? )?(pause|stop|hold on|hang on|wait|take a break)( everything| all of it)?( please| now| it| that| the work| working)*[.! ]*$", RegexOption.IGNORE_CASE)
    private val goOn = Regex("^(please |ok(ay)? |you can )*(resume|continue|go on|carry on|keep going)( please| now| the work| working)*[.! ]*$", RegexOption.IGNORE_CASE)

    private suspend fun answer(said: Msg, world: World): Reply {
        val question = Prompts.openQuestion(said, world)
        // "Should I make it?" takes a yes or a no. Anything else is simply the next thing you say.
        if (question?.await == Await.BUILD) return if (Fixed.yesOrNo(said.text) == true || Agreed.makeIt(said.text)) Reply("", does = Does.TakeAsAnswer) else answer(said.copy(replyTo = null), world)
        // "May I look that up?" is over as soon as you say anything else.
        if (question?.await == Await.LOOKUP) return if (said.text == Lookup.YES || said.text == Lookup.NO || Fixed.yesOrNo(said.text) != null || Lookup.agrees(said.text)) Reply("", does = Does.TakeAsAnswer) else answer(said.copy(replyTo = null), world)
        if (Moods.inDanger(said.text)) return Reply(Moods.HELP, does = Does.Listen)
        if (!ready()) return work.reply(said, world)
        val screen = world.item(said.aboutItem)?.takeIf { it.open }
        val fact = Lookup.isFact(said.text)
        val asks = Prompts.isQuestion(said.text) || said.text.trim().endsWith("?") || fact

        // Taps, and the few words that steer the work. They need no model, so they are right every time.
        Fixed.firstWords(said, world)?.let { return it }
        if (question?.await == Await.CLARIFY && Fixed.justBuild(said.text)) return Reply("", does = Does.JustBuild)
        if (question != null && said.text in question.chips) return Reply("", does = Does.TakeAsAnswer)
        Fixed.rename(said, world)?.let { return it }
        // Sema is asking about an app. The conversation goes on around it: only a clear answer is one, everything else is
        // simply the next thing you say, and the question waits without coming back every time.
        val waits = question?.takeIf { it.await == Await.CLARIFY } ?: if (question == null && screen == null) world.waitingQuestion(said) else null
        if (waits != null) {
            if (Fixed.drops(said.text)) return Reply("OK, I dropped it.", does = Does.Drop)
            if (question == null && Fixed.justBuild(said.text)) return Reply("", does = Does.JustBuild)
            if (waits.aim == Interview.Aim.GO.name && question != null) Fixed.yesOrNo(said.text)?.let { return if (it) Reply("", does = Does.JustBuild) else Reply("OK, it can wait. Say “${Fixed.JUST_BUILD}” when you want it.") }
            if (question != null && Interview.unsure(said.text)) return Reply("", does = Does.TakeAsAnswer)
            val other = Interview.isAside(said.text) || Interview.asksAboutIt(said.text) || Prompts.isQuestion(said.text) || said.text.trim().endsWith("?") || fact || Drafts.soundsHard(said.text) || Agreed.saysNew(said.text) || world.projects.any { it.id != waits.projectId && said.text.contains(it.name, ignoreCase = true) }
            if (!other) {
                steps.begin(What.SORT)
                val likely = talker.choose(Interview.heard(waits.asks ?: waits.text, said, world.job(waits.awaitJob)), "ABC")
                note("[answer %.2f aside %.2f asks %.2f]".format(likely[0], likely[1], likely[2]))
                if (likely[0] >= (if (question != null) Interview.ANSWERS else Interview.ANSWERS_LATER)) return Reply("", does = if (question != null) Does.TakeAsAnswer else Does.Answers(waits.id))
            }
            if (question != null) return answer(said.copy(replyTo = null, projectId = null), world.copy(chat = world.chat.map { if (it.id == waits.id) it.copy(await = null) else it }))
        }
        if (pause.matches(said.text)) return Fixed.paused
        if (goOn.matches(said.text)) return Fixed.goingOn

        // Where an answer came from and what you really wrote: the app knows that, and the model makes it up. See [Record].
        if (question == null && screen == null) {
            if (Record.asksWhy(said, world)) return Reply(Record.why(said.seed))
            if (Record.asksWhence(said.text)) Record.meant(said, world)?.let { note("[where from: ${it.text.take(60)}]"); return origin(said, world, it) }
            Record.asksWho(said, world)?.let { asks -> whoSaid(said, world, asks)?.let { return it } }
            // "What should we do?" wants somebody who goes first. With work waiting in the Inbox, that comes first.
            if ((Lead.asks(said.text) || Lead.another(said, world)) && world.waitingItems(said.projectId).isEmpty() && world.waitingQuestion(said) == null) { note("[goes first]"); return converse(said, world, Lead.told(world, said, said.seed), lead = true)?.takeIf { if (Lead.picking(said, world) != null) Lead.picks(it.text) else Lead.leads(it.text) } ?: Reply(Lead.plainly(said.seed, world)) }
        }

        // "What if we web search to learn more about android apps?", after "tiny apps? That's no fun": that is for Sema, so that it makes better ones.
        if (question == null && screen == null) (Learn.plainly(said, world)?.also { note("[whose: $it]") } ?: if (!Learn.maybe(said, world)) null else {
            steps.begin(What.SORT); val likely = talker.choose(Learn.whose(said, world), Learn.LETTERS); Learn.read(likely, said).also { note("[whose: $it ${likely.joinToString(" ") { l -> "%.2f".format(l) }}]") }
        })?.let { whose ->
            if (whose == Learn.Whose.THEIRS) return@let
            if (whose == Learn.Whose.LEARN) learn(said, world)?.let { return it }
            // Nothing in the last pages helps it to make apps. Then it reads something that does, instead of talking about it.
            if (whose == Learn.Whose.ABOUT_YOU && Learn.asksGot(said)) { world.studies.lastOrNull { it.rules.isNotEmpty() }?.let { return Reply(Learn.keeps(it, said), from = Lookup.MY_NOTES) }; learn(said, world)?.let { return it } }
            self = true; try { converse(said, world, Learn.told(said, world, whose))?.let { return it } } finally { self = false }
        }

        // A forecast comes from a weather service. A search only finds pages about the weather.
        if (question == null && screen == null) weather(said, world)?.let { return it }
        // Whoever wants something explained gets it explained. It isn't an order, and a page would say it in one line.
        val deep = Research.wants(said.text) || Research.goesOn(said, world) != null
        if (question == null && screen == null && Explain.asks(said.text) && !Lookup.wants(said.text) && !deep && (!Lookup.isFresh(said.text) || Explain.ofMaking(said.text)) && !world.names(said.text) && !Truth.asksForNews(said.text)) { explain(said, world)?.let { return it } }
        // What you want written down gets written down, in your words. Sema only says so.
        if (question == null) Recall.toKeep(said.text)?.let { return Reply(converse(said, world, Recall.told(it), asIs = true)?.text?.takeIf { t -> Recall.says(t, it) } ?: Recall.kept(it), does = Does.Remember(it)) }
        if (githubStatus != null && question == null && GitHubAsk.wants(said.text)) return checkGitHub(said, world)
        // What you told Sema before is quoted when the model gets a number in it wrong.
        val hit = if (question == null && screen == null && (Prompts.isLongAgo(said.text) || asks && Recall.aboutYou(said.text))) { steps.begin(What.NOTES); Recall.find(said, world).also { steps.end(if (it != null) "Found: “${it.text.take(160)}”" else "Nothing there about this") } } else null
        if (hit != null || question == null && screen == null && Prompts.isLongAgo(said.text))
            return converse(said, world, hit?.let { "You looked in your notes. " + Recall.answer(it) } ?: Recall.NONE)?.takeIf { hit != null && Recall.says(it.text, hit.text) }?.copy(from = Lookup.YOUR_NOTES) ?: Reply(hit?.let { Recall.answer(it) } ?: Recall.NOTHING, from = Lookup.YOUR_NOTES.takeIf { hit != null })
        // "How sure are you?" is about the last answer. It once searched for the same thing again.
        if (question == null && screen == null && world.settings.online != false && look != null) Lookup.doubted(said, world)?.let { q -> val first = world.chat.last { it.id < said.id && !it.mine }
            lookUp(said.copy(text = q.text, quotes = null), world, must = true)?.let { return Lookup.again(first, it) } }
        if (question == null && screen == null) Lookup.sureOf(said.text, world.chat.filter { it.id < said.id && !it.mine }.takeLast(3).lastOrNull { it.from != null })?.let { return it }
        if (question == null && screen == null) Lookup.stands(said.text, world.chat.filter { it.id < said.id && !it.mine }.takeLast(3).lastOrNull { it.from != null })?.let { told -> converse(said, world, told, asIs = true)?.let { return it } }
        if (question == null && screen == null) {
            if (Lookup.saysNotWhat(said.text)) return Reply(Lookup.WHAT)
            if (world.chat.lastOrNull { it.id < said.id && !it.mine }?.text == Lookup.WHAT && Gist.hasSubject(said.text) && !Agreed.saysNew(said.text) && !Moods.isHard(said.text) && Fixed.drops(said.text).not()) lookUp(said.copy(text = if (Lookup.wants(said.text) || Prompts.isQuestion(said.text)) said.text else "Look up ${said.text}"), world, must = true)?.let { return it }
            Lookup.withPlace(said, world)?.let { asked -> lookUp(said.copy(text = asked), world, must = true)?.let { return it } }
            // "I meant the bird": then the search was for the wrong thing, and talking about it doesn't help.
            if (Lookup.corrects(said, world)) { note("[the wrong thing]"); lookUp(said, world, must = true)?.let { return if (it.pages.isNotEmpty() && Lookup.wrongMeaning(said.text)) it.copy(text = Lookup.MIXED_UP + it.text) else it } }
            val must = Lookup.wants(said.text) || deep || asks && (Lookup.isFresh(said.text) || Lookup.isNow(said.text))
            if (!Explain.goesOn(said, world) && !Record.teases(said.text) && (if (fact) !world.names(said.text) && !inHere.containsMatchIn(said.text) && (Lookup.isHowTo(said.text) || !Truth.means(said, world)) else !aboutTheApp(said, world) && !Truth.asksForNews(said.text)) && (!Moods.isOpinion(said.text) && !Moods.isIdea(said.text) || fact && Lookup.asksWorth(said.text)) && (must || Lookup.narrows(said, world) || asks && world.settings.online != false && fact))
                lookUp(said, world, must)?.let { return it }
        }
        // Made-up work never looks real. The model may say it its own way, as long as it says it.
        if (question == null && Truth.asksIfReal(said.text) && world.projects.any { world.isSample(it.id) }) {
            val real = world.projects.filter { !world.isSample(it.id) }.map { it.name }
            val truth = "No, " + (if (real.isEmpty()) "these projects are samples that came with the app. Nothing in them was really built." else "not all of it. ${real.joinToString(" and ")} ${if (real.size == 1) "is" else "are"} yours. The rest are samples that came with the app.") + " The talking is real, though."
            return converse(said, world, "The truth: $truth Say that, in your own words.", asIs = true)?.takeIf { Truth.saysMadeUp(it.text) } ?: Reply(truth)
        }
        // "I want an app that tells me when my plants need water" says it all. The questions come next, one at a time.
        if (question == null && screen == null && said.projectId == null && Agreed.saysNew(said.text) && Limits.asked(said.text, null) == null) return Reply("", does = Does.StartNewProject)
        // "A timer for my tea" doesn't say whether to make it. One tap settles that, and a chat about tea doesn't.
        if (question == null && screen == null && said.projectId == null && Agreed.namesAThing(said.text, world.chat.lastOrNull { it.id < said.id && !it.mine }?.text) && Limits.asked(said.text, null) == null) return Fixed.askBuild
        if ((!asks || Prompts.asksToChange(said.text)) && (question?.await == Await.WHERE || screen != null || (Prompts.isOrder(said.text) || Prompts.isWish(said.text, world.projects.map { it.name })) && Interview.hasSubject(said.text)))
            ordered(said, world)?.let { return it }

        val r = converse(said, world, question?.let { "You asked them: “${it.asks ?: it.text}” They haven't answered that yet. Answer what they say now. The question comes back by itself." })
            ?: Gist.sum(said.text)?.let { Reply(it.substringAfter(": ").replaceFirstChar { c -> c.uppercase() }) } // the app already did the sum
            ?: Reply("Sorry, that came out as nonsense. Say it once more?")
        return r
    }

    /** Words that start, change or stop work. The model picks from a list that the app wrote, so nothing else can happen. Null when it is only talk. */
    private suspend fun ordered(said: Msg, world: World): Reply? {
        val meanings = Prompts.meanings(said, world)
        steps.begin(What.SORT)
        val means = Prompts.decide(said, world, meanings, talker.choose(Prompts.pick(said, world, meanings, now(), can().code), Prompts.letters(meanings.size)))
        note("[order: ${means.does}]")
        return when (val does = means.does) {
            null -> null
            Does.Nothing -> means.reply?.let { Reply(it) }
            Does.AskWhere -> if (Prompts.isOrder(said.text)) Fixed.askWhere(world) else null
            Does.StartNewProject -> if (Prompts.saysBuild(said.text)) Reply("", does = does) else null
            is Does.Start -> if (Prompts.isOrder(said.text) || world.names(said.text)) Reply("", does = does) else null
            is Does.Pause -> if (does.on) Fixed.paused else Fixed.goingOn
            // "Could you save it somewhere else?" is your idea for the step that is stuck, not a tap on "Try another way".
            is Does.Choose -> Reply("", does = if (world.item(said.aboutItem)?.kind == Kind.STUCK && does.label.startsWith("Try") && Prompts.ownWay(said.text)) Does.TakeAsAnswer else does)
            else -> Reply("", does = does)
        }
    }

    private fun World.with(said: Msg) = if (chat.any { it.id == said.id }) this else copy(chat = chat + said)
    private fun World.names(text: String) = (projects.map { it.name } + jobs.filter { it.live }.map { it.title }).any { text.contains(it, ignoreCase = true) }
    private val inHere = Regex("\\b(which projects?|builds?|inbox|jobs?|steps?|plans?|sema|the check|(this|the|my|our) (app|project|settings|work))\\b", RegexOption.IGNORE_CASE)
    private val own = Regex("\\bmy (stuff|things|apps?|projects?|builds?|plans?)\\b|\\b(this|that|these|it|any of (this|it)) (is |are )?(all )?(real|fake|made up|pretend)\\b", RegexOption.IGNORE_CASE)
    /** Only the app knows how your own projects are doing, so nobody else gets asked. */
    private fun aboutWork(said: Msg, world: World) = !Lookup.wants(said.text) && !Lookup.isHowTo(said.text) && (Gist.isWork(said.text) || Truth.asksForNews(said.text) || Truth.names(said, world))
    private fun aboutTheApp(said: Msg, world: World) = world.names(said.text) || !Lookup.wants(said.text) && (Truth.askedAboutPrivacy(said.text, can()) != null || own.containsMatchIn(said.text) || Truth.aboutTheWork(said.text) || Truth.names(said, world) || inHere.containsMatchIn(said.text))

    /**
     * The conversation. One call, and the words show while they are being written. Afterwards the app does what the
     * model asked for, takes out what can't stay, and checks what was said about the work. Null when nothing usable came out.
     */
    private suspend fun converse(said: Msg, world: World, extra: String? = null, asIs: Boolean = false, lead: Boolean = false): Reply? {
        val before = world.chat.lastOrNull { it.id < said.id && !it.mine }?.text
        // "What's going on with my stuff?" once got "Not much", with four things waiting in the Inbox.
        val news = !asIs && world.jobs.isNotEmpty() && Truth.asksForNews(said.text)
        val myPick = !asIs && Research.asksMyPick(said, world)
        var told = listOfNotNull(extra, if (myPick) Research.PICK else null, said.again?.takeIf { !asIs }?.let { "They asked for another try. Last time you said: “${Prompts.plain(it, 500)}” Answer the same message again, better and in other words." }, if (asIs) null else Gist.clock(said.text, now()) ?: Gist.sum(said.text) ?: Truth.askedAboutPrivacy(said.text, can()) ?: Truth.askedOfALife(said.text) ?: Truth.askedWhere(said.text, before), if (asIs) null else Lookup.stands(said.text, world.chat.filter { it.id < said.id && !it.mine }.takeLast(3).lastOrNull { it.from != null }), if (asIs) null else Limits.asked(said.text, before), if (news) "Saved about the work right now: ${world.report(said.projectId)} Tell them that, in your own words." else null,
            if (!asIs && Truth.asksWhatWasDone(said.text)) Truth.here(said, world).ifEmpty { world.jobs.filter { j -> j.live && j.steps.any { it.state == StepState.DONE } } }.ifEmpty { null }?.let(Truth::done) else null).joinToString(" ").ifEmpty { null }
        val seen = Conversation.lines + world.chat.filter { !it.mine && it.id < said.id }.takeLast(8).map { it.text } + listOfNotNull(said.again)
        val sad = Drafts.soundsHard(said.text) && !Moods.isIdea(said.text) && !Moods.isOpinion(said.text) // "I'm worried I'd swipe it by accident" is about a button
        // "Didn't get the job" isn't about a job of Sema's.
        val about = aboutTheApp(said, world) && (!sad || world.names(said.text) || own.containsMatchIn(said.text))
        val talking = !self && !lead && !about && !asIs && !sad && world.item(said.aboutItem) == null && Conversation.justTalk(said.text, before)
        if (sad && !about) told = listOfNotNull(told, KIND).joinToString(" ")
        // Words of the work that have no business in an answer to a lost job, like "recipe" and "icons".
        val work = if (!sad || about) emptySet() else (world.projects.map { it.name } + world.items.filter { it.open }.map { it.title }).flatMap { it.lowercase().split(Regex("\\W+")) }.filter { it.length > 4 && it !in said.text.lowercase() }.toSet()
        var least = 1f to ""; val asked = Prompts.isQuestion(said.text) || said.text.trim().endsWith("?")
        var looked = false // once is enough: the second search has the same words
        for (n in 0..2) {
            val raw = write(Conversation.prompt(said, world, now(), can(), told), if (about) .4f else .8f, said.seed + n * 31, talking)
            // "[change Habit App]" doesn't say what to change, so there is nothing to start.
            val heard = Conversation.hear(raw).let { h -> val a = h.act; if (a is Conversation.Act.Build && about && Prompts.isQuestion(said.text) && !Moods.isIdea(said.text) && h.text.isNotBlank()) h.copy(act = null) // "Is it finished?" asks for no new work
                else if (a is Conversation.Act.Build && world.items.any { i -> i.open && a.what.contains(i.title.trimEnd('?', '.'), ignoreCase = true) } && !Agreed.toThat(said.text, before)) h.copy(act = null) // what already waits in the Inbox
                else if (a is Conversation.Act.Build && world.projects.any { p -> a.what.trim().equals(p.name, ignoreCase = true) }) h.copy(act = null) else if (lead) h.copy(act = null) else h }; if (raw.trimStart().startsWith("(")) note(raw.substringBefore(")") + ")")
            if (heard.act == null && !asIs && n < 2 && world.chat.lastOrNull { it.id < said.id && !it.mine }.let { it != null && Agreed.toThat(said.text, it.text) }) { note("[a yes without a line: ${heard.text}]"); steps.end("I left out the part that starts the work, so I did it again", heard.text); saying(null); told = "They just said yes. Write the line in square brackets that starts it: [build: ...] or [change NAME: ...], with what you two settled on. If there is nothing to start, just answer."; continue }
            if (!asIs && n < 2 && Truth.misplaces(heard.text, said.text, before)) { note("[not in the chat: ${heard.text}]"); steps.end("Not sent: it had the wrong place for your apps", heard.text); saying(null); told = listOfNotNull(extra, Truth.WHERE).joinToString(" "); continue }
            // Weather from its own head. The real one is one question away.
            if (!asIs && Weather.madeUp(heard.text, said, world)) { note("[made up the weather: ${heard.text}]"); steps.end("Not sent: nobody had looked up that weather", heard.text); saying(null)
                if (world.item(said.aboutItem) == null) weather(said, world, "weather ${said.text}")?.let { return it }
                told = listOfNotNull(extra, "You haven't looked at the weather for this, so don't say any temperature or forecast.").joinToString(" "); if (n < 2) continue else return null }
            // It promised something that no app here can do. Better one more try than a plan that can't work.
            (if (asIs) null else Limits.offered(heard.text + " " + ((heard.act as? Conversation.Act.Build)?.what?.let { "The app: $it" } ?: ""), before))?.takeIf { n < 2 && !Limits.ordered(said.text) }?.let { cant ->
                note("[can't be done: ${heard.text} ${heard.act ?: ""}]"); steps.end("Not sent: it promised something I can't do", heard.text); saying(null); told = listOfNotNull(extra, if (Limits.isMaking(said.text) || !talking && !about && (Limits.isMaking(before.orEmpty()) || Moods.isIdea(said.text))) cant else cant.substringBefore(" Say that plainly") + " Leave that out, and only answer what they said, in a sentence or two.").joinToString(" "); return@let true }?.let { continue }
            if (!asIs) heard.act?.let { act -> note("[$act]"); if (n < 2) act(act, heard.text, said, world)?.let { return it } else null }
            if (heard.act != null && !asIs) { saying(null); told = listOfNotNull(extra, if (myPick) Research.PICK else null, "That can't be done this time. Answer with words.").joinToString(" "); continue }
            var text = Conversation.shorter(Conversation.tidy(if (talking) Conversation.withoutPitch(heard.text) else heard.text, asked = world.chat.lastOrNull { !it.mine && it.id < said.id }?.text?.trim()?.endsWith("?") == true && !sad))
            val bad = when {
                text.isBlank() -> "nothing"; Manners.broken(text) != null -> "a broken word"; Manners.sticks(text) -> "sticky"; Conversation.scolds(text) -> "tells you how to feel"; sad && !about && (Conversation.pitches(text) || text.lowercase().split(Regex("\\W+")).any { it in work || it.trimEnd('s') in work }) -> "sells something on a rough day"
                news && world.waitingItems(said.projectId).isNotEmpty() && world.projects.none { text.contains(it.name, ignoreCase = true) } && !Regex("\\b(inbox|waiting|waits?|needs? you)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text) -> "leaves out what waits"
                Truth.misplaces(text, said.text, before) -> "says that an app is in the chat"
                Claims.claimsWork(text, world) -> "says it is working on something"
                n < 2 && !asIs && can().online && Lookup.excuses(text) -> "says it can't look things up"
                n < 2 && !asIs && Conversation.runsDown(text) -> "puts itself down"
                n < 2 && lead && !(if (Lead.picking(said, world) != null) Lead.picks(text) else Lead.leads(text)) -> "gives the question back"
                n < 2 && !asIs && !lead && asked && Record.onlyAsks(text) -> "only asks back"
                n < 2 && !asIs && !lead && Record.namesNone(said.text, text) -> "names nothing"
                n < 2 && !self && Pretend.toHaveRead(text) && Research.last(said, world) == null -> "says it read something"
                Manners.copied(if (lead) text.replace(Lead.OFFER, "") else text, seen) -> "said before"; text.length > 600 -> "too long"; else -> null
            }
            if (bad != null) { note("[again, $bad: $text]"); steps.end("Not sent: ${why(bad)}", text.ifBlank { null }); saying(null); if ("rough day" in bad) told = listOfNotNull(extra, KIND).joinToString(" "); if (bad == "names nothing") told = listOfNotNull(extra, Record.NAME).joinToString(" "); if ("look things up" in bad) told = listOfNotNull(extra, Lookup.CAN_LOOK).joinToString(" "); if ("itself down" in bad) told = listOfNotNull(extra, Conversation.STAND).joinToString(" "); if ("read something" in bad) told = listOfNotNull(extra, Pretend.TOLD).joinToString(" "); if ("only asks" in bad) told = listOfNotNull(told, "They asked you something. Answer that first, plainly.").joinToString(" "); if ("question back" in bad) told = listOfNotNull(extra, "Your last try only gave the question back: “${text.take(200)}”").joinToString(" "); continue }
            // "You're totally right, I'm still learning that": nobody had said it.
            if (!asIs) Record.putsInYourMouth(text)?.let { one ->
                steps.begin(What.CHAT); val yours = Record.yours(said.id + 1, world.with(said), 8).map { it.second }; val not = if (Record.inYourWords(listOf(one), yours) != null) 0f else notThere(one, yours); note("[you never said that %.2f: $one]".format(not))
                if (not < Record.SURELY_NOT) { steps.end("You said something like that"); null } else { steps.end("Not sent like this: it had you say something you didn't", text); one }
            }?.let { one -> if (n < 2) { saying(null); told = listOfNotNull(extra, Record.dontPut(one)).joinToString(" "); true } else { Record.without(text, one).takeIf { it.length > 11 }?.let { text = it }; null } }?.let { continue }
            if ((about || !Limits.refuses(text)) && (a() == null || Claims.toCheck(text, said, world, about))) {
                steps.begin(What.CHECK)
                val wrong = talker.choose(Claims.check(said, world, now(), can(), text), "AB")[0]; note("[untrue %.2f]".format(wrong))
                steps.end(if (wrong >= Claims.WRONG) "Something in it isn't true, so I didn't send it" else "Nothing false about me or your apps in it, ${sure(1 - wrong)}", text.takeIf { wrong >= Claims.WRONG })
                if (wrong >= Claims.WRONG) {
                    note("[thrown out: $text]"); saying(null); if (wrong < least.first) least = wrong to text
                    told = listOfNotNull(extra, "You were about to say “$text” Something in that isn't true, or is a promise you can't keep. Say only what stands above.").joinToString(" ")
                    if (n == 2 && least.first < Claims.SURELY_WRONG) return Reply(least.second)
                    // The app's own report is dry, and always right.
                    if (n == 2) return Reply(if (world.jobs.isEmpty()) "I don't know that for sure, so I'd rather not say." else world.report(said.projectId))
                    continue
                }
            }
            // What it wrote down when it looked into this is right there, so that comes first.
            val study = if (about || asIs) null else Research.last(said, world); // "People are really into that right now": it can't know, whatever it thinks of itself.
            val now = !about && !lead && !sad && !asIs && Record.claimsNow(text) && (asked || Lookup.isNow(said.text)) && !Moods.isOpinion(said.text) && !Moods.isIdea(said.text) && !Lookup.isYours(said.text) && Gist.hasSubject(said.text)
            val isFact = !lead && (now || Claims.isFact(text, said)); var noted = false
            if (study != null && isFact) { steps.begin(What.COMPARE); val b = talker.choose(Research.backed(study.points.takeLast(Research.POINTS), said.text, text), "AB")[0]; noted = b >= .6f; steps.end(if (noted) "My notes say so, ${sure(b)}" else "My notes don't say that"); note("[noted %.2f]".format(b)) }
            // A fact from its own head can be wrong. Something it can read beats something it thinks it knows.
            if (n < 2 && !looked && !noted && !asIs && !myPick && !about && !Record.teases(said.text) && !self && !Explain.goesOn(said, world) && world.item(said.aboutItem) == null && (look != null && world.settings.online != false || !Moods.admits(text)) && isFact) {
                steps.begin(What.NEED)
                val look = if (now) 1f else talker.choose(Drafts.needsALook(said, world, text), "AB")[0]; steps.end(if (look >= Drafts.LOOK) "Yes. I wasn't sure enough of this" else "No need, ${sure(1 - look)}", text.takeIf { look >= Drafts.LOOK }); note("[needs a look %.2f".format(look) + ": $text]")
                if (look >= Drafts.LOOK) {
                    saying(null); looked = true; lookUp(said, world, must = false)?.let { return it }
                    told = listOfNotNull(extra, "You aren't sure of the facts for this, and you couldn't look them up. Say that you don't know them for sure, or answer without them.").joinToString(" "); continue
                }
            }
            if (!about && !sad && !asIs && !asked && said.projectId == null && world.item(said.aboutItem) == null && Interview.hasSubject(said.text) && Agreed.offersToMake(text) && !Record.teases(said.text) && !turnsDown.containsMatchIn(said.text) && Limits.asked(said.text, null) == null)
                return Reply(text, listOf(Fixed.BUILD_IT, Fixed.JUST_TALKING), Does.AskBuild)
            return Reply(text, light = !about && world.item(said.aboutItem) == null, does = if (sad) Does.Listen else Does.Nothing, from = if (noted) Lookup.MY_NOTES else if ((isFact || text.length > 140 && Lookup.asksToKnow(said.text)) && !about && !asIs && !sad && !Moods.admits(text)) Lookup.MEMORY else null)
        }
        return null
    }

    // "Nah, just curious" got the button that starts building.
    private val turnsDown = Regex("^\\W*(nah|no|nope|never ?mind)\\b|\\bjust (curious|kidding|asking|wondering|talking)\\b", RegexOption.IGNORE_CASE)
    private companion object { /** The free search says when it has had enough. A moment later it often answers again. */ const val BREATH = 4_000L
        const val KIND = "They are having a hard time. Only be there for them, in one or two short sentences. Nothing about apps, projects, the Inbox or the work." }

    private suspend fun write(prompt: String, heat: Float, seed: Int, talking: Boolean = false, most: Int = 180): String {
        steps.begin(What.READ); val mine = steps
        val hears: (String) -> Unit = { raw -> if (raw.isNotBlank() && mine === steps) { if (clock.first == 0L) clock.first = System.nanoTime() - clock.began; mine.now(What.WRITE); Conversation.soFar(raw, talking).let { if (it.isNotBlank()) saying(it) } } }
        val a = a() ?: return clock.time(voice, true) { it.tell(prompt, most, heat, seed, hears) }
        clock.byA = true
        return clock.time(a, true) { it.tell(Conversation.qwen(prompt), most, heat, seed, hears) }
    }
    private fun sure(p: Float) = "${(p * 100).toInt().coerceIn(1, 99)}% sure"
    /** Why a draft didn't go out, in words for you. */
    private fun why(bad: String) = when (bad) { "nothing" -> "nothing usable came out"; "sticky" -> "it got stuck on the same words"; "said before" -> "I had said that before"; "too long" -> "it was too long"
        "leaves out what waits" -> "it left out what waits for you"; "puts itself down" -> "it made itself smaller than it is"; "only asks back" -> "it only asked you something back"; "names nothing" -> "you wanted a name, and it gave none"; "gives the question back" -> "you wanted an idea, and it had none"; "says that an app is in the chat" -> "it had the wrong place for your apps"; "tells you how to feel" -> "it told you how to feel"; "says it can't look things up" -> "it said I can't search the web, and I can"; "says it read something" -> "it said I had read about it, and I hadn't"; "says it is working on something" -> "it said I'm working on something, and I'm not"; "sells something on a rough day" -> "not the moment to talk about apps"; else -> "it had $bad" }

    /** "You found that online?" The truth about that is saved with the answer. When nothing was behind it, it gets looked up now. */
    private suspend fun origin(said: Msg, world: World, of: Msg): Reply {
        Record.whence(of, said.text)?.let { return Reply(it, searched = of.searched, pages = of.pages, from = of.from) }
        val asked = Record.question(of, world)
        if (of.did.any { it.what == What.GITHUB }) return Reply("It's from GitHub. I checked there just before I told you.")
        if (asked != null && (aboutWork(asked, world) || aboutTheApp(asked, world))) return Reply("That's from this app's own records, so there was nothing to look up.")
        if (asked != null && Learn.plainly(asked, world) != null) return Reply("That's about me, so I know it without looking it up.")
        val none = Record.noSource(said.text)
        if (asked == null || look == null || !Record.canCheck(asked, of)) return Reply("$none ${Record.MY_TAKE}")
        if (world.settings.online == false) return Reply("$none You told me not to search, so I can't check it. You can change that in Settings.")
        val r = lookUp(said.copy(text = asked.text, quotes = null), world.copy(chat = world.chat.filter { it.id < asked.id }), must = true) ?: return Reply(none)
        return r.copy(text = if (r.pages.isNotEmpty() && r.from != null && r.from != Lookup.MEMORY) "$none ${Record.CHECKED} ${r.text}" else if (r.text == Lookup.OFFLINE) "$none I can't get online to check it right now." else "$none ${r.text}")
    }

    /** Asked both ways round, because a small model leans towards one letter. */
    private suspend fun notThere(piece: String, yours: List<String>) = (talker.choose(Record.inThere(piece, yours), "AB")[0] + talker.choose(Record.inThere(piece, yours, noFirst = false), "AB")[1]) / 2

    /** "When did I say that?" gets your own words, or a plain "you didn't". The model only points, and the app quotes. */
    private suspend fun whoSaid(said: Msg, world: World, asks: Record.Asks): Reply? {
        if (asks == Record.Asks.WHAT) return Record.lastWords(world, said)?.let { Reply(it) }
        val claim = Record.claim(said, world) ?: return null; val yours = Record.yours(claim.id, world); val piece = Record.piece(claim)
        if (asks == Record.Asks.RIGHT && !Record.didAgree(said, world)) return Reply(Record.DIDNT_AGREE)
        if (Record.admits(claim.text)) return Reply(converse(said, world, Record.again(claim), asIs = true)?.text?.takeIf(Record::admits) ?: Record.plainly(Record.Asks.NEVER))
        steps.begin(What.CHAT)
        if (yours.isNotEmpty()) {
            val sure = Record.inYourWords(listOf(piece, said.text), yours.map { it.second })
            val not = if (sure != null) 0f else notThere(piece, yours.map { it.second }); note("[not in there %.2f: $piece]".format(not))
            if (not < Record.NOT_THERE) { val at = sure ?: if (yours.size == 1) 0 else talker.choose(Record.which(piece, yours.map { it.second }), "ABCDEFGHIJKL".take(yours.size)).withIndex().maxBy { it.value }.index; val (m, words) = yours[at]; steps.end("Found: “${words.take(160)}”")
                return Reply(when (asks) { Record.Asks.RIGHT -> "About this, from you: “${Prompts.plain(words, 240)}”"; Record.Asks.NEVER -> "I went by this, from you: “${Prompts.plain(words, 240)}” If I read that wrong, tell me."; else -> Record.youDid(m, words) }) }
        }
        if (asks == Record.Asks.WHEN) Record.closest(piece, yours.map { it.second })?.let { yours[it].second }?.let { steps.end("Not word for word. The closest: “${it.take(160)}”"); return Reply(Record.near(it)) }
        steps.end("You never wrote that")
        return Reply(converse(said, world, Record.told(claim), asIs = true)?.text?.takeIf(Record::admits) ?: Record.plainly(asks))
    }

    /** The explanation itself, in a few lines. One more try when it only says how hard it is. Null when that fails too. */
    private suspend fun explain(said: Msg, world: World): Reply? {
        // "How might we climb that mountain?" is about what came before it. The model once explained how it makes small apps instead.
        val means = if (world.chat.none { it.id < said.id && it.mine }) null else { steps.begin(What.SORT); Research.read(talker.say(Research.meant(said, world), 90, .2f, said.seed))?.question?.also { steps.end("“$it”"); note("[means: $it]") } }
        var told = Explain.told(said.text, means); var spare: String? = null
        for (n in 0..1) {
            val raw = write(Conversation.prompt(said, world, now(), can(), told), .5f, said.seed + n * 31, most = Explain.MOST)
            val text = Explain.tidy(Conversation.hear(raw).text)
            val bad = when { text.isBlank() -> "nothing"; Manners.broken(text) != null -> "a broken word"; Manners.sticks(text) -> "sticky"; Claims.claimsWork(text, world) -> "says it is working on something"; Pretend.toHaveRead(text) -> "says it read something"; text.length > 1900 -> "too long"; else -> null }
            if (bad == null && !Explain.dodges(text)) return Reply(text, from = Lookup.MEMORY)
            note("[explain again${bad?.let { ", $it" } ?: ""}: $text]"); steps.end("Not sent: ${bad?.let(::why) ?: "it said how big this is, and explained nothing"}", text.ifBlank { null }); saying(null)
            if (bad == null) spare = text
            told = Explain.told(said.text, means) + (if (bad == "says it read something") " ${Pretend.TOLD}" else " Your last try explained nothing. Start with how it works.")
        }
        return spare?.let { Reply(it, from = Lookup.MEMORY) }
    }

    /** The forecast for your town. Null when this isn't about the weather. */
    /** The weather service sometimes doesn't answer the first time. */
    private suspend fun <T> twice(ask: suspend () -> T): T = try { ask() } catch (e: java.io.IOException) { note("[${e.message}, once more]"); kotlinx.coroutines.delay(700); ask() }
    private suspend fun weather(said: Msg, world: World, words: String? = null): Reply? {
        if (skies == null || Moods.isHard(said.text)) return null
        val before = world.chat.lastOrNull { it.id < said.id && !it.mine }
        // "Austin", right after Sema asked for the town.
        val answered = if (words == null && Weather.asksTown(before?.text)) Weather.answered(said.text) else null
        val last = Weather.before(said, world)
        val goesOn = answered == null && Weather.goesOn(said, world)
        if (answered == null && !goesOn && words == null && !Weather.asks(said.text)) return null
        val first = if (answered != null || goesOn) world.chat.lastOrNull { it.id < said.id && it.mine && Weather.asks(it.text) } ?: return null else null
        // "And tomorrow?" after a question about clothes is still about clothes.
        val text = when { answered != null -> first!!.text; goesOn -> said.text.trimEnd('?', ' ') + if (Weather.wantsAdvice(first!!.text)) ", what should I wear?" else "?"; words != null && !Weather.asks(said.text) -> words; else -> said.text }
        if (world.settings.online == false) return Reply(Lookup.OFF)
        if (world.settings.online == null) return Reply(Lookup.ASK, listOf(Lookup.YES, Lookup.NO), Does.AskOnline)
        val named = answered ?: (if (Weather.mayName(if (goesOn) said.text else text)) { steps.begin(What.SORT); Weather.named(Prompts.clean(talker.say(Weather.whichTown(if (goesOn) said.text else text), 14, .1f, said.seed)), if (goesOn) said.text else text).also { steps.end(it?.let { t -> "The weather in $t" } ?: "The weather where you are") } } else null)
        val town = named ?: (if (goesOn || words != null) last?.searched else null) ?: Weather.known(world) ?: return Reply(Weather.WHICH)
        looking(town); steps.begin(What.WEATHER, town); note("[weather: $town]"); val from = System.nanoTime()
        try {
            val (name, area) = Weather.split(town)
            val place = Weather.best(twice { skies.towns(name) }, area) ?: (if (area != null) Weather.best(twice { skies.towns(town) }, null) else null) ?: return Reply(Weather.unknown(town), searched = town)
            val f = twice { skies.forecast(place, fahrenheit) }
            val days = Weather.days(text, f.days.first().day) ?: return Reply(Weather.TOO_FAR)
            clock.search += System.nanoTime() - from
            steps.end(Weather.facts(f, days, text).substringAfter('\n'), pages = listOf(Weather.page)); looking(null)
            val asked = said.copy(text = text); var out: String? = null
            for (n in 0..1) {
                val t = Manners.tidy(Prompts.clean(write(Weather.answer(f, days, asked), if (n == 0) .6f else .3f, said.seed + n * 31)))
                if (t.length in 12..420 && Manners.broken(t) == null && !Manners.sticks(t) && Weather.holds(t, f, days, text)) { out = Weather.signed(t); break }
                note("[weather again: $t]"); steps.end("Not sent: it didn't match the forecast", t); saying(null)
            }
            return Reply(out ?: Weather.plainly(f, days, text), searched = place.full, pages = listOf(Weather.page), from = "the forecast", does = if (answered != null) Does.KnowTown(place.full) else Does.Nothing)
        } catch (e: java.io.IOException) { note("[${e.message}]"); steps.end("I couldn't reach it"); return Reply(if (world.trouble.offline) Lookup.OFFLINE else Weather.GONE, does = if (answered != null) Does.KnowTown(answered) else Does.Nothing) } // it said the town once, and that is enough finally { looking(null) }
    }

    /** Does what the model asked for, when you asked for it too. Null when it can't, and then Sema answers with words. */
    private suspend fun act(act: Conversation.Act, words: String, said: Msg, world: World): Reply? = when (act) {
        is Conversation.Act.LookUp -> { saying(null); if (!self && !Record.teases(said.text) && Gist.hasSubject(act.words) && !Research.asksMyPick(said, world) && !aboutWork(said, world) && !Gist.isFun(said.text) && Gist.sum(said.text) == null) lookUp(said, world, must = true, chosen = act.words) else null }
        Conversation.Act.GitHub -> if (githubStatus == null) null else { saying(null); checkGitHub(said, world) }
        is Conversation.Act.Remember -> if (!Agreed.writeDown(said.text)) null else Recall.toKeep(said.text).let { yours -> val what = yours ?: act.what; Reply(if (Regex("\\bremind\\w*\\b", RegexOption.IGNORE_CASE).containsMatchIn(said.text)) "I wrote it down: “$what”. I can't remind you, though, so that part is still yours." else Recall.kept(what), does = Does.Remember(what)) }
        is Conversation.Act.Build -> {
            val named = act.project?.let { p -> world.projects.firstOrNull { it.name.equals(p, ignoreCase = true) } ?: Prompts.near(p, world) ?: Prompts.near(act.what, world) ?: Truth.here(said, world).firstOrNull()?.takeIf { !Interview.hasSubject(said.text) }?.let { world.project(it.projectId) } } ?: world.project(said.projectId)
                ?: world.projects.firstOrNull { p -> act.what.contains(p.name, ignoreCase = true) }
            // "Make it" means what you two talked about, so the planner gets that and your words. An order that says it all goes as it is.
            val idea = act.what.takeUnless { !Interview.hasSubject(it) || Interview.hasSubject(said.text) && (Prompts.isOrder(said.text) || Prompts.saysBuild(said.text)) }
            when {
                !Agreed.toThat(said.text, world.chat.lastOrNull { it.id < said.id && !it.mine }?.text) && !Prompts.isOrder(said.text) && !Agreed.saysMake(said.text) ->
                    Reply(listOf(Conversation.tidy(words), "So: ${act.what.trimEnd('.').replaceFirstChar { it.lowercase() }}. Should I make it?").filter { it.isNotBlank() }.joinToString(" "), listOf(Fixed.BUILD_IT, Fixed.JUST_TALKING), Does.AskBuild, idea = act.what)
                named != null -> Reply("", does = Does.Start(named.id), idea = idea)
                act.project != null && world.projects.isNotEmpty() -> Fixed.askWhere(world).copy(idea = idea)
                else -> Reply("", does = Does.StartNewProject, idea = idea)
            }
        }
    }

    /**
     * Looks something up online and answers from what the pages say. Null when Sema should answer without it: there is
     * nothing to look with, or a question about your own life. [must] means that there is no good answer without a page.
     */
    private suspend fun lookUp(said: Msg, all: World, must: Boolean, chosen: String? = null): Reply? {
        val world = Lead.aside(said, all)
        if (chosen != null && Weather.asks(chosen)) weather(said, world, chosen)?.let { return it }
        if (look == null || chosen == null && (Lookup.isYours(said.text) && !Research.wants(said.text) || !Lookup.wants(said.text) && (world.names(said.text) || inHere.containsMatchIn(said.text))) || Moods.isHard(said.text)) return null
        // Nothing in the words that a page could answer. Then asking back beats searching for "the situation".
        if (chosen == null && !Research.wants(said.text) && !Gist.hasSubject(said.text) && !Gist.followsUp(said, world)) {
            val before = world.chat.lastOrNull { it.id < said.id && it.mine }
            if (!Lookup.wants(said.text) || before == null || !Gist.hasSubject(before.text)) return if (must) Reply(Gist.ASK_BACK) else null
        }
        // Sema can't see where you are. The first shop with that name is somebody else's.
        if (Lookup.needsPlace(said.text)) return Reply(Lookup.WHERE)
        if (Lookup.whichGame(said.text) && !Gist.followsUp(said, world)) return Reply(Lookup.WHICH_GAME)
        if (world.settings.online == false) return if (must) Reply(Lookup.OFF) else null
        if (Private.safe(said.text, said, world) == null && !Private.canLeaveOut(said, world)) return if (must) Reply(Lookup.PRIVATE) else null
        if (world.settings.online == null) return Reply(Lookup.ASK, listOf(Lookup.YES, Lookup.NO), Does.AskOnline)
        val known = Research.goesOn(said, world)
        // What you're after comes first, from the whole chat, and then what a good answer to that has to settle. "No not a small
        // app. A big app." says nothing by itself, and keywords alone lose what it was for.
        val deep = known != null || Research.wants(said.text)
        steps.begin(What.SPLIT)
        val raw = talker.say(Research.plan(said, world, known, if (deep) 4 else 3, Lookup.day(now())), if (deep) 260 else 210, .2f, said.seed); note("[plan: ${Research.planned(raw).replace("\n", " / ")}]")
        val talked = world.chat.any { it.id < said.id && it.mine }
        val meant = Research.read(raw, Research.theirs(said, world)) ?: Research.read(talker.say(Research.meant(said, world), 90, .2f, said.seed), Research.theirs(said, world))
        val question = meant?.question?.takeIf { talked || meant.parts.size > 1 } ?: said.text
        if (question != said.text) steps.end("“$question”")
        // More than one thing to settle: many pages at once, and a second look for what is still missing.
        if (meant != null && (meant.parts.size > 1 || deep)) wide(said, world, look, meant, known, deep)?.let { return it }
        val pick = meant?.parts?.first()?.words ?: chosen ?: Prompts.clean(talker.say(Lookup.words(said, world), 40, .2f, said.seed)).lines().first()
        val aim = Private.aim(meant?.goal, said, world, listOfNotNull(meant?.parts?.first()?.words))
        val words = Private.safe(pick, said, world) ?: chosen?.let { Private.safe(it, said, world) } ?: run { note("[kept in: $pick]"); return if (must) Reply(Lookup.PRIVATE) else null }
        // "Should I cover the grill", right after "is it gonna rain tomorrow", once got the weather in Amsterdam.
        if (Lookup.needsPlace(words)) return if (must) Reply(Lookup.WHERE) else null
        if (!Gist.hasSubject(words)) { note("[nothing to search for: $words]"); return if (must) Reply(Gist.ASK_BACK) else null }
        val asked = said.copy(text = question); val pages = mutableListOf<WebPage>(); val tried = mutableListOf<String>()
        try {
            var next: String? = words
            // Pages that miss the question once ended it. A person would just search again in other words.
            while (next != null) {
                val now = next; next = null; tried += now
                note("[looked up: $now]"); looking(now); steps.begin(What.SEARCH, now)
                val found = try { searched(look, now, aim).filter { f -> Lookup.site(f.address).isNotEmpty() && pages.none { it.address == f.address } } } catch (e: java.io.IOException) { note("[${e.message}]"); steps.end("That didn't work")
                    if (pages.isEmpty()) return if (must) Reply(if ("too many" in e.message.orEmpty()) Lookup.BUSY else Lookup.OFFLINE) else null else break }
                val fitting = Lookup.about(found, question); val read = Lookup.best(fitting, asked, now)
                val here = read.ifEmpty { found.take(3) }.map { WebPage(it.title.ifBlank { Lookup.site(it.address) }, it.address) }; pages += here
                if (fitting.size < found.size) note("[another thing with nearly the same name: ${(found - fitting.toSet()).joinToString { Lookup.site(it.address) }}]")
                steps.end(if (read.isEmpty() && found.isNotEmpty()) "These pages are about something else" else if (read.isEmpty()) "Nothing useful came back" else "Read ${if (read.size == 1) "one page" else "${read.size} pages"}", pages = here)
                beside = false; spare = null
                if (read.isNotEmpty()) (fromPages(said, asked, read, here, now) ?: if (steps.last() == What.WRITE || beside) null else fromNotes(said, asked, fitting, now))?.let { return it.copy(searched = tried.joinToString("”, “")) }
                spare?.let { return it.copy(searched = tried.joinToString("”, “")) }
                if (tried.size == 1) { steps.begin(What.WORDS); next = Private.safe(Prompts.clean(talker.say(Lookup.otherWords(question, now), 40, .5f, said.seed)).lines().first().let { w -> Lookup.names(question).firstOrNull()?.takeIf { n -> n.split(' ').none { it.lowercase() in w.lowercase() } }?.let { "$it $w" } ?: w }, said, world)?.takeIf { !it.equals(now, ignoreCase = true) && Gist.hasSubject(it) && !Lookup.needsPlace(it) } }
            }
            val all = tried.joinToString("”, “")
            return byHeart(said, world, question)?.copy(searched = all, pages = pages.takeLast(3)) ?: if (pages.isEmpty() && !must) null else Reply(Lookup.nothing(pages), searched = all, pages = pages.takeLast(3))
        } finally { looking(null) }
    }

    private var beside = false; private var spare: Reply? = null
    private suspend fun newsFits(question: String, text: String) = Lookup.isNews(question, text, Lookup.day(now()).takeLast(4).toInt()) && talker.choose(Lookup.fits(question, text, Lookup.day(now())), "AB")[0].also { note("[fits, knowing the day %.2f]".format(it)) } >= .5f
    private suspend fun useful(question: String, text: String): Float { val first = talker.choose(Lookup.helps(question, text), "AB")[0]
        return if (first >= .5f || !newsFits(question, text)) first else maxOf(first, talker.choose(Lookup.helps(question, text, Lookup.day(now())), "AB")[0]) }
    /** The answer that these pages give, or the part of it that holds. Null when they don't answer it. */
    private suspend fun fromPages(said: Msg, asked: Msg, read: List<Found>, pages: List<WebPage>, words: String): Reply? {
        repeat(2) { n ->
            steps.begin(What.WRITE)
            val text = Lookup.inPerson(Lookup.once(Manners.tidy(Prompts.clean(talker.say(Lookup.answer(asked, read, Lookup.day(now()), said.text + (said.again?.let { a -> " (They asked for another try. Last time you said: ${Prompts.plain(a, 300)})" } ?: "")), 220, .2f, said.seed + n * 31)))))
            val usable = text.isNotBlank() && Manners.broken(text) == null && text.length <= 700 && !Manners.sticks(text)
            // Nothing in them, it says. Then asking the same pages again is a waste of your time.
            if (Lookup.offPage(text)) { steps.end("These pages don't answer it", text); note("[off the page: $text]"); return null }
            val holds = when {
                !usable -> 0f
                !Lookup.numbersHold(text, asked, read) -> { note("[a number that isn't on the pages: $text]"); 0f }
                else -> { steps.begin(What.COMPARE); talker.choose(Lookup.holds(asked, read, text), "AB")[0].also { note("[holds %.2f]".format(it)) } }
            }
            // Everything in it was on the pages, and still it was about what recruiters earn, not about what to pay the nurses.
            if (holds >= Lookup.HOLDS) { val fits = talker.choose(Lookup.fits(asked.text, text), "AB")[0]; note("[fits %.2f]".format(fits))
                // Last month's best seller isn't this month's, and still it helps.
                if (fits < Lookup.FITS && talker.choose(Lookup.helps(asked.text, text), "AB")[0] < .9f && !newsFits(asked.text, text)) { steps.end("The pages say so, but it's beside your question", text); beside = true; return null } }
            if (holds >= Lookup.HOLDS) { if (steps.last() == What.COMPARE) steps.end("The pages say so, ${sure(holds)}"); return Reply(Lookup.safely(Lookup.onlyThere(asked.text, text, read)), searched = words, pages = pages, from = Lookup.from(pages.size)) }
            // One sentence that says too much once threw out the right one next to it. So each is asked about by itself, and what holds stays.
            if (usable) {
                if (steps.last() != What.COMPARE) steps.begin(What.COMPARE)
                val kept = Lookup.inPerson(Lookup.held(text) { one -> (if (!Lookup.numbersHold(one, asked, read)) 0f else talker.choose(Lookup.holds(asked, read, one), "AB")[0]).also { note("[alone %.2f".format(it) + ": $one]") } >= Lookup.HOLDS })
                if (kept.isNotEmpty() && useful(asked.text, kept) >= .5f) { steps.end("I left out what the pages don't say", text); val part = Reply(Lookup.safely(Lookup.onlyThere(asked.text, kept, read)), searched = words, pages = pages, from = Lookup.from(pages.size))
                    // "You could also look into..." was all that was left of an answer. When most of it is gone, each page gets read by itself first.
                    if (kept.length * 5 < text.length * 2) { spare = part; return null } else return part }
            }
            steps.end("Not sent: the pages don't say that", text.ifBlank { null }); note("[again: $text]")
        }
        val quotes = Lookup.quotes(asked, words, read)
        if (quotes.isNotEmpty() && !Lookup.isFresh(said.text)) { steps.begin(What.QUOTE); talker.choose(Lookup.pickQuote(asked, quotes), "ABCDEF".take(quotes.size + 1)).let { l ->
            val best = l.indices.maxBy { l[it] }; note("[quote ${"ABCDEF"[best]} %.2f]".format(l[best]))
            if (best < quotes.size && l[best] >= .8f && talker.choose(Lookup.settles(asked, quotes[best].second), "AB")[0] >= Lookup.ALONE) { steps.end("Found one that answers it"); return Reply(Lookup.quoted(quotes[best]), searched = words, pages = pages.filter { it.address == quotes[best].first.address }, from = Lookup.from(1)) }
            steps.end("None of them answers it")
        } }
        return null
    }

    /** The pages didn't settle it. What Sema knows without them is better than nothing, as long as it says so. Null when it doesn't know, or when only today's news would do. */
    private suspend fun byHeart(said: Msg, world: World, question: String): Reply? {
        if (Lookup.isFresh(question) || Lookup.isFresh(said.text) || Lookup.isPlaceOrPrice(question)) return null
        steps.begin(What.WRITE)
        val text = Manners.tidy(Prompts.clean(talker.say(Lookup.byHeart(question), 150, .2f, said.seed)))
        if (text.length !in 20..600 || Manners.broken(text) != null || Manners.sticks(text) || Moods.admits(text) || Pretend.toHaveRead(text)) { steps.end("I don't know it well enough", text.ifBlank { null }); return null }
        steps.begin(What.CHECK)
        val right = talker.choose(Lookup.right(question, text), "AB")[0]; note("[by heart %.2f".format(right) + ": $text]")
        if (right < Lookup.RIGHT) { steps.end("I wasn't sure enough of what I know", text); return null }
        steps.end("I'm fairly sure of it, but no page said so"); return Reply("${Lookup.NOT_ON_PAGES} $text", from = Lookup.MEMORY)
    }

    /** What one page says about the question, every note checked against the page. How many it wrote, and those that held and are new. */
    private suspend fun noteDown(said: Msg, f: Found, question: String, part: String, has: List<Point>, told: List<Point>? = null, anybody: Boolean = false): Noted {
        steps.begin(What.PAGE, Lookup.site(f.address))
        val wrote = Research.points(talker.say(Research.notes(f, question, part), 220, .2f, said.seed))
        val new = wrote.filter { one -> Lookup.numbersHold(one, said, listOf(f)) && talker.choose(Research.stands(f, one), "AB")[0].also { note("[note %.2f".format(it) + " ${Lookup.site(f.address)}: $one]") } >= Research.STANDS }
            .filter { one -> has.none { Research.same(it.text, one) } }
            .filter { one -> told == null || talker.choose(Research.isNew(told + has, one), "AB")[0].also { note("[new %.2f".format(it) + ": $one]") } >= .5f }
        val clear = if (!anybody) new.associateWith { 1f } else new.associateWith { one -> plainness(question, one) }
        return Noted(wrote.size, new.filter { clear.getValue(it) >= Research.ANYBODY }, new.filter { clear.getValue(it) < Research.ANYBODY }.map { it to clear.getValue(it) })
    }
    /** How sure it is that somebody who's curious gets something out of this note. Under [Research.ANYBODY] it only comes in when there's little else. */
    private suspend fun plainness(question: String, one: String): Float {
        suspend fun ask(prompt: String) = talker.choose(prompt, "AB")[0]
        val code = Research.isInside(one); val apps = Research.aboutApps(question)
        val plain = if (apps && code) .1f else ask(if (apps) Research.aboutPeople(one) else Research.forWhom(question, one)); if (plain >= Research.ANYBODY || code) return plain
        // Something they can do counts too, like "draw every screen on paper".
        val can = ask(Research.anybody(question, one)); note("[anybody %.2f, can do %.2f".format(plain, can) + ": $one]"); return if (can >= if (apps) Research.ANYBODY else Research.CAN_DO) Research.ANYBODY else plain
    }
    /** What a page gave: how many notes, those that hold and anybody gets, and those for people who do it for a living. */
    private class Noted(val wrote: Int, val held: List<String>, val hard: List<Pair<String, Float>>)

    /**
     * The answer was put together from several pages, and the check against all of them at once said no. Then each page
     * gets read by itself, as in [research], and the answer is checked against the notes. Brown tips on basil needed that.
     */
    private suspend fun fromNotes(said: Msg, asked: Msg, found: List<Found>, words: String): Reply? {
        val points = mutableListOf<Point>()
        for (f in Lookup.best(found, asked, words, Research.PER_PAGE).take(3)) {
            val page = WebPage(f.title.ifBlank { Lookup.site(f.address) }, f.address); val held = noteDown(said, f, asked.text, "", points).held
            points += held.map { Point(it, page) }; steps.end(when { held.isEmpty() -> "Nothing in it that helps"; held.size == 1 -> "Wrote down one thing"; else -> "Wrote down ${held.size} things" }, pages = listOf(page))
        }
        if (points.isEmpty()) return null
        steps.begin(What.WRITE); val sheet = points.map { Found(it.page.title, it.page.address, it.text) }
        val text = Manners.tidy(Research.lines(Prompts.clean(talker.say(Research.short(asked.text, points, Lookup.day(now()), said.text), 200, .2f, said.seed))).joinToString(" ")); steps.end(); steps.begin(What.COMPARE)
        val kept = if (Lookup.offPage(text) || Manners.broken(text) != null) "" else Lookup.held(text) { one -> (if (!Lookup.numbersHold(one, asked, sheet) || Pretend.toHaveRead(one)) 0f else talker.choose(Research.backed(points, asked.text, one), "AB")[0]).also { note("[line %.2f".format(it) + ": $one]") } >= Research.BACKED }
        if (kept.isEmpty() || useful(asked.text, kept) < .5f) { steps.end("Not sent: my notes don't answer it", text.ifBlank { null }); return null }
        steps.end(if (kept.length >= text.length - 2) "My notes say all of it" else "I left out what my notes don't say", text.takeIf { kept.length < it.length - 2 })
        val pages = points.map { it.page }.distinctBy { it.address }
        return Reply(Lookup.safely(Lookup.onlyThere(asked.text, kept, found.filter { f -> pages.any { it.address == f.address } })), searched = words, pages = pages, from = Lookup.from(pages.size), study = Study(0, asked.text, points))
    }

    /**
     * Looks at something from several sides. One search goes out with what it is for and a few different words, and the
     * answer is written from all the pages at once, line by line checked against them. Then comes the list of what a good
     * answer has to settle: what is still open gets a search of its own. The lines stay as notes, so you can open them.
     *
     * Until December 31, 2026 every page got its own notes first. That took minutes, and still everything hung on three
     * searches that were fixed before the first page was read.
     */
    private suspend fun wide(said: Msg, world: World, look: Looker, meant: Meant, known: Study?, deep: Boolean): Reply? {
        val goal = meant.goal ?: meant.question; val aim = Private.aim(goal, said, world, meant.parts.map { it.words }); val today = Lookup.day(now())
        val parts = meant.parts.take(if (deep) 4 else 3).mapNotNull { p -> Private.safe(p.words, said, world)?.takeIf { Gist.hasSubject(it) && !Lookup.needsPlace(it) }?.let { p.copy(words = it) } ?: null.also { note("[kept in: ${p.words}]") } }
        if (parts.isEmpty()) return if (meant.parts.any { Private.safe(it.words, said, world) == null }) Reply(Lookup.PRIVATE) else null
        val had = known?.points.orEmpty(); val seen = had.map { it.page.address }.toMutableSet(); val tried = mutableListOf<String>()
        fun page(f: Found) = WebPage(f.title.ifBlank { Lookup.site(f.address) }, f.address)
        /** The pages of one search that are about the thing itself and weren't read yet. */
        suspend fun get(words: String, why: String?, more: List<String>): List<Found> {
            tried += listOf(words) + more; looking(words); steps.begin(What.SEARCH, words); note("[looked up: ${(listOf(words) + more).joinToString(" + ")} | for: ${why ?: "the words alone"}]")
            val found = Lookup.order(searched(look, words, why, more)).filter { Lookup.site(it.address).isNotEmpty() && it.address !in seen }
            val named = parts.flatMap { Lookup.about(found, it.what) }.distinctBy { it.address }.let { n -> found.filter { it in n } }
            return named.filter { f -> (Research.isOn(f, "$goal $words") || false.also { note("[about something else: ${Lookup.site(f.address)}]") }) }.distinctBy { Lookup.site(it.address) }
                .also { f -> steps.end(if (f.isEmpty()) "Nothing new came back" else "Found ${f.size} to read" + (why?.let { ". Told the search what it's for: “$it”" } ?: ""), pages = f.map(::page)) }
        }
        try {
            val first = try { get(parts[0].words, aim, parts.drop(1).map { it.words }) } catch (e: java.io.IOException) { note("[${e.message}]"); steps.end("That didn't work"); return Reply(if ("too many" in e.message.orEmpty()) Lookup.BUSY else Lookup.OFFLINE) }
            val asked = said.copy(text = "$goal ${parts.joinToString(" ") { it.what }} ${said.text}"); val plainly = !Research.speaksTrade(said.text)
            /** The lines of [text] that the pages back up. A line that says too much keeps the sentences that hold. */
            suspend fun checked(text: String, sheet: String, from: List<Found>): List<String> = Research.lines(text).filter { Manners.broken(it) == null && !Research.saysNothing(it) }.mapNotNull { l ->
                if (Research.isHead(l)) return@mapNotNull null
                suspend fun holds(t: String) = (if (!Lookup.numbersHold(t, asked, from) || Pretend.toHaveRead(t)) 0f else talker.choose(Research.says(sheet, goal, t), "AB")[0]).also { note("[line %.2f".format(it) + ": $t]") }
                val mark = Regex("^(• |\\d+\\. )").find(l)?.value.orEmpty(); val rest = l.removePrefix(mark)
                if (holds(rest) >= Research.SAYS) l else Lookup.held(rest) { one -> holds(one) >= Lookup.HOLDS }.takeIf { it.length > 30 && it != rest }?.let { mark + it }
            }.filter { l -> // After all the others, because every other page has to be read anew.
                from.size < 2 || !Research.canMixUp(l) || Research.likely(l, from).any { p -> talker.choose(Research.says(Research.sheet(listOf(p)), goal, l.replace(Regex("^(• |\\d+\\. )"), "")), "AB")[0] >= Research.SAYS } || false.also { note("[on no single page: $l]") }
            }
            var lines = emptyList<String>(); val used = mutableListOf<Found>()
            if (first.isNotEmpty()) {
                val sheet = Research.sheet(first); used += first; val way = Research.isWay(goal, parts.map { it.what })
                for (n in 0..1) {
                    steps.begin(What.WRITE)
                    val wrote = Prompts.clean(talker.say(Research.wide(sheet, goal, parts.map { it.what }, today, said.text + (said.again?.let { a -> " (They asked for another try. Last time you said: ${Prompts.plain(a, 300)})" } ?: ""), way), 330, if (n == 0) .3f else .15f, said.seed + n * 31))
                    steps.end(); steps.begin(What.COMPARE); val all = Research.lines(wrote); val kept = checked(wrote, sheet, first)
                    steps.end(when { kept == all -> "The pages say all of it"; kept.isEmpty() -> "The pages don't say that, so I'm not sending it"; else -> "Left out what the pages don't say" }, all.filter { it !in kept }.joinToString("\n").ifBlank { null })
                    val easy = if (plainly) Research.everyday(kept, "$goal ${said.text}", 3) { it } else kept
                    if (easy.size > lines.size) lines = easy
                    if (lines.size >= 3 || lines.isNotEmpty() && all.size <= 2) break
                }
            }
            // What is still open? The list was made before the first page was read, so this can't be talked away.
            val open = mutableListOf<String>(); val end = lines.lastOrNull()?.takeIf { it.startsWith("I'd ") || it.startsWith("I’d ") }; if (end != null) lines = lines.dropLast(1)
            val gaps = parts.filter { p -> lines.isEmpty() || (talker.choose(Research.settles(lines.joinToString("\n"), p.what), "AB")[0].also { note("[settles %.2f".format(it) + ": ${p.what}]") } < Research.SETTLES) }
            seen += used.map { it.address }
            for (p in gaps.take(if (deep) 3 else 2)) {
                val found = try { get(p.words, Private.aim("$goal Right now: ${p.what}", said, world) ?: aim, emptyList()) } catch (e: java.io.IOException) { note("[${e.message}]"); steps.end("That didn't work"); continue }
                if (found.isEmpty()) { open += p.what; continue }
                steps.begin(What.PAGE, Lookup.site(found[0].address)); val sheet = Research.sheet(found)
                val wrote = Prompts.clean(talker.say(Research.gap(sheet, goal, p.what, today), 110, .2f, said.seed))
                val new = if (Research.saysNothing(wrote)) emptyList() else checked(wrote, sheet, found).take(1).map { if (Research.isPoint(it)) it else "• $it" }.filter { l -> lines.none { Research.same(it, l) } && (!plainly || !Research.isTrade(l, "$goal ${said.text}")) }
                steps.end(if (new.isEmpty()) "Nothing in it that helps" else "Found what was missing", thought = wrote.takeIf { new.isEmpty() }, pages = found.map(::page))
                if (new.isEmpty()) open += p.what else { lines = lines + new.map { l -> if (lines.any { it.firstOrNull()?.isDigit() == true && Research.isPoint(it) }) "9. " + l.substringAfter(' ') else l }; used += found; seen += found.map { it.address } }
            }
            if (lines.isEmpty()) return if (known != null) Reply("I searched again, and found nothing that goes further than what I told you. Want one part of it in more detail? Tell me which.", searched = tried.joinToString("”, “"), from = Lookup.from(used.size.coerceAtLeast(1)))
                else byHeart(said, world, goal)?.copy(searched = tried.joinToString("”, “")) ?: Reply(Lookup.nothing(used.take(3).map(::page)), searched = tried.joinToString("”, “"), pages = used.take(3).map(::page))
            val points = lines.map { l -> Research.source(l, used).let { f -> Point(Research.bare(l), page(f), parts.maxByOrNull { p -> Regex("[\\p{L}]{4,}").findAll(p.what.lowercase()).count { it.value in l.lowercase() } }?.what.orEmpty()) } }
            val pages = points.map { it.page }.distinctBy { it.address }
            val text = Research.put(lines + listOfNotNull(end), emptyList()) + (if (open.none { it.isNotBlank() }) "" else "\n\nWhat I couldn't find: ${open.joinToString(" ")}")
            return Reply(Lookup.safely(Lookup.onlyThere(goal, text, used)), searched = tried.joinToString("”, “"), pages = pages, from = Lookup.from(pages.size), study = Study(known?.id ?: 0, meant.question, had + points, open))
        } finally { looking(null) }
    }

    /** The answer that is being written is about Sema itself, so nothing gets looked up for it. */
    private var self = false

    /** Reads up on something for its own work, keeps what it can use, and says what that is. See [Learn]. */
    private suspend fun learn(said: Msg, world: World): Reply? {
        val look = look ?: return null
        if (world.settings.online == false) return null
        if (world.settings.online == null) return Reply(Lookup.ASK, listOf(Lookup.YES, Lookup.NO), Does.AskOnline)
        steps.begin(What.SPLIT)
        val raw = talker.say(Learn.split(said, world), 130, .2f, said.seed); note("[to learn: ${Research.planned(raw).replace("\n", " / ")}]")
        val meant = Research.read(raw) ?: return null; val question = meant.question; steps.end("“$question”")
        val parts = meant.parts.take(2).mapNotNull { p -> Private.safe(p.words, said, world)?.takeIf { Gist.hasSubject(it) }?.let { p.copy(words = it) } }.ifEmpty { return null }
        val aim = Private.aim(question, said, world); val searched = parts.joinToString("”, “") { it.words }; val kept = mutableListOf<Pair<String, Found>>(); val read = mutableListOf<Found>(); var gone: java.io.IOException? = null
        try {
            // Both sides in one search first. When that gives too little, each side by itself.
            for (now in listOf(parts) + parts.map { listOf(it) }) {
                if (kept.size >= 2) break
                val p = now[0]; looking(p.words); steps.begin(What.SEARCH, p.words); note("[looked up: ${now.joinToString(" + ") { it.words }}]")
                val found = try { searched(look, p.words, aim, now.drop(1).map { it.words }) } catch (e: java.io.IOException) { note("[${e.message}]"); steps.end("That didn't work"); gone = e; break }
                val new = Lookup.order(found).filter { f -> Lookup.site(f.address).isNotEmpty() && read.none { it.address == f.address } }.distinctBy { Lookup.site(it.address) }; read += new
                steps.end(if (new.isEmpty()) "Nothing new came back" else "Found ${new.size} to read" + (aim?.let { ". Told the search what it's for: “$it”" } ?: ""), pages = new.map { WebPage(it.title.ifBlank { Lookup.site(it.address) }, it.address) }); if (new.isEmpty()) continue
                val sheet = Research.sheet(new); steps.begin(What.WRITE)
                val lines = Learn.lines(talker.say(Learn.fromPages(sheet, question, now.map { it.what }), 150, .3f, said.seed)).filter { Manners.broken(it) == null && !Research.saysNothing(it) }
                steps.end(); steps.begin(What.COMPARE)
                val good = lines.filter { l -> Lookup.numbersHold(l, said, new) && talker.choose(Research.says(sheet, question, l), "AB")[0].also { note("[rule %.2f".format(it) + ": $l]") } >= Research.SAYS && talker.choose(Learn.canUse(l), "AB")[0].also { note("[can use %.2f".format(it) + ": $l]") } >= Learn.USE }
                kept += good.filter { l -> kept.none { Research.same(it.first, l) } }.map { it to Research.source(it, new) }
                steps.end(when { good.isEmpty() -> "Nothing in it that I can use"; good.size == lines.size -> "The pages say all of it"; else -> "I left out what the pages don't say, or what I can't use" }, lines.filter { it !in good }.joinToString("\n").ifBlank { null })
            }
        } finally { looking(null) }
        if (kept.isEmpty()) return if (gone != null && read.isEmpty()) Reply(if ("too many" in gone.message.orEmpty()) Lookup.BUSY else Lookup.OFFLINE) else Reply(Learn.EMPTY, searched = searched, from = Lookup.from(read.size.coerceAtLeast(1)))
        val rules = kept.map { it.first }.take(4); val points = kept.map { (l, f) -> Point(l, WebPage(f.title.ifBlank { Lookup.site(f.address) }, f.address)) }
        val craft = Learn.isCraft(question); val used = points.map { it.page }.distinctBy { it.address }
        return Reply(Learn.learned(rules, craft, Learn.lead(said, said.id), world.chat.takeLast(8).any { !it.mine && Learn.STILL in it.text }), searched = searched, pages = used, from = Lookup.from(used.size), study = Study(0, question, points, rules = rules, craft = craft))
    }

    private suspend fun searched(look: Looker, words: String, aim: String? = null, more: List<String> = emptyList()): List<Found> { val from = System.nanoTime(); try { return try { look.find(words, aim, more) } catch (e: java.io.IOException) { if ("too many" !in e.message.orEmpty()) throw e; kotlinx.coroutines.delay(BREATH); look.find(words, aim, more) } } finally { clock.search += System.nanoTime() - from } }

    /** Checks open pull requests and the latest GitHub check run, strictly read-only. */
    private suspend fun checkGitHub(said: Msg, world: World): Reply {
        if (!can().github) return Reply(GitHubAsk.NOT_CONNECTED)
        if (world.trouble.offline) return Reply(GitHubAsk.OFFLINE)
        val repos = GitHubAsk.connected(world).mapNotNull { it.repo }
        if (repos.isEmpty()) return Reply(GitHubAsk.NO_REPOS)
        val repo = GitHubAsk.repo(said, world) ?: return Reply(GitHubAsk.whichRepo(repos))
        looking("GitHub: $repo"); steps.begin(What.GITHUB, repo)
        return try {
            githubStatus?.check(repo)?.let { Reply(it, from = "GitHub, just now") } ?: Reply(GitHubAsk.FAILED)
        } finally {
            looking(null)
        }
    }

    override suspend fun nextQuestion(job: Job, world: World): Question? {
        if (!ready()) return work.nextQuestion(job, world)
        val aim = Interview.next(job) ?: return null
        steps = Steps(show = doing); steps.begin(What.ASK)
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
            var cant = emptyList<String>()
            for (n in 0..2) {
                val wrote = talker.say(Interview.ask(job, world, aim, cant), most = 130, heat = .3f, seed = job.id + n * 31)
                Limits.inQuestion(wrote.replace(" | ", ". ")).let { if (it.isNotEmpty()) { note("[can't be done: $wrote]"); cant = (cant + it).distinct(); null } else Interview.question(wrote, aim) }?.takeIf { Manners.broken(it.text) == null }?.let { q -> return q.copy(text = (if (aim == Interview.Aim.FIRST) Interview.warning(job)?.let { "$it " }.orEmpty() else "") + q.text, aim = aim.name) }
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
