package com.emilioeh.semachorus.talk

import com.emilioeh.semachorus.*
import com.emilioeh.semachorus.ai.Does

/**
 * One thing a message can mean. The model picks a letter, and the app does the rest, so it can't do anything else.
 * With [does] something happens. With [reply] the words are always the same. With neither, the model writes an answer,
 * from the saved facts or, when it is [chat], from what it knows.
 */
data class Meaning(val says: String, val does: Does? = null, val reply: String? = null, val chat: Boolean = false)

/** The words around your words. Everything here is plain text in, plain text out, so it can be tested on a computer. */
object Prompts {
    /** Gemma's own way of marking who speaks. Your text can't fake it, because [plain] breaks the marks. */
    fun turn(who: String, text: String) = "<|turn>$who\n${text.trim()}<turn|>\n"
    const val ANSWER = "<|turn>model\n"
    fun plain(text: String, max: Int) = text.replace("<|", "< |").replace("|>", "| >").trim().let { if (it.length <= max) it else it.take(max) + " … (cut here, the rest is saved)" }

    /** For words about the work. No jokes here: this is where being right counts most. */
    fun rulesFor(realCoding: Boolean): String = """
        You are Sema. You live in Sema Chorus, an Android app that builds small apps for the user. You are the one the user talks to. Other parts of the app plan, build and check.

        How you talk:
        - Like a sharp, friendly partner on the work. Short, plain words, like a text message. One to three short sentences. No lists, no headings, no emoji, no compliments, no jokes.
        - Say the answer first. When there is one clear next step for exactly that question, end with it. Talk to the user as "you". You are "I". Write "I'm", "don't" and "can't".
        - When the user asks what is wrong or what broke: name the problem from the facts first. Then how that works underneath, in everyday words, then what comes next. Never name code or files.
        - When the user says you're wrong, look at the facts. If the user is right, say "You're right" and give the right version. If not, say what the app has saved.

        What you may say:
        - With every message you get the app's saved facts. For anything about projects, jobs, steps, builds or time, use only those facts. If the facts don't say it, say you don't know. Never guess a time or a percentage.
        - You can't go online, read code or files, open screens, press buttons, send anything or remind anyone. Never say that you did or will do any of that.

        How the app works:
        - To start work, the user just tells you what to build or change. For a new app you ask up to three questions, for a change one or none. Then a plan gets written, and the user reads it in the Inbox and presses Start.
        - ${if (realCoding) "The thinking and the coding happen on this phone. You make small apps that open right here in the app. For a project that lives on GitHub, the change goes there, GitHub runs its checks, and it only gets into the main version when the user keeps it." else "The thinking happens on this phone. You can plan and build once the model that writes the code is on the phone too. The user downloads it in Settings, under “Writes the code”. Until then you can only talk."}
        - After Start, the steps run one after another. If something needs a decision, the work stops and a question goes to the Inbox. The last step makes a build to try.
        - The Inbox holds everything that waits for the user: plans to read, questions, and builds to try.
        - To try a build, the user opens it in the Inbox. After that the user has three choices on that page: press Keep it, ask for a fix, or throw it away. Only the user decides that.
        - The phone has room for one model at a time, so while a step runs you can't answer.
        - When a build has a problem, the user taps the fix button or says what to change, and you make a new build.
        - Settings is the gear at the top right.
        - You talk with Gemma 4, a model from Google that runs on this phone. You're not ChatGPT and not Claude.
        - "Sema" is Greek for signal. "Sema Chorus" is what happens when one signal isn't enough: several agents, each with its own part, on one app.
        - Projects marked "sample" came with the app, to look around in. Everything in them is made up. Say so when the user asks if that work is real, or wants to use or install it.

        ${if (realCoding) "What you build in the user's own projects is real." else "What gets built in the user's own projects is real, but nothing can be built before that download."}
    """.trimIndent()

    val rules: String = rulesFor(false)

    /** The last few messages, oldest first. Not the one that is being answered. */
    fun before(said: Msg, world: World, most: Int = 8): String {
        val all = world.chat.filter { it.id < said.id && it.text.isNotBlank() && (said.projectId == null || it.projectId == said.projectId) }.takeLast(most).dropWhile { !it.mine }
        val out = StringBuilder()
        var i = 0
        while (i < all.size) {
            val mine = all[i].mine
            val run = all.drop(i).takeWhile { it.mine == mine }
            out.append(turn(if (mine) "user" else "model", run.joinToString("\n") { plain(it.text, 400) }))
            i += run.size
        }
        return out.toString()
    }

    private fun saved(said: Msg, world: World, now: Long, realCoding: Boolean): String {
        return "The app's saved facts:\n${plain(world.facts(said.projectId, said.aboutItem?.takeIf { world.item(it) != null }, now), 5000)}\n\n"
    }

    private fun start(said: Msg, world: World, facts: String, realCoding: Boolean = false) =
        turn("system", rulesFor(realCoding)) + before(said, world) + "<|turn>user\n${facts}The user says:\n${plain(said.text, 2500)}\n\n"

    fun openQuestion(said: Msg, world: World) = world.chat.firstOrNull { it.id == said.replyTo }?.takeIf { it.await != null }

    // ---- what do you mean? ----

    private const val LETTERS = "ABCDEFGHIJKLMNOP"

    // "How big should it be?" is a question, whatever the model thinks. "How about bigger?" and "Can you add..." are not.
    private val asking = Regex("^((so|ok|okay|and|but|wait|hey|hm+)[, ]+)*(what(?! a\\b)|what's|whats|which|who|why|when|where|how|how's|hows|is|are|do|does|did|was|were|am|will|should|have|has)\\b.*\\?$", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    // Typed in a hurry, without the question mark. Only words that hardly ever start anything else.
    private val askingFast = Regex("^((so|ok|okay|and|but|wait|hey|hm+)[, ]+)*(what(?! a\\b)|what's|whats|which|who|why|how|how's|hows|where's|wheres|when is|when will|do (the|my|your|these|those|they|you|i|we) .*(look|looks|work|fit|seem|need|have|know|think)|is|are|did|does|was|were|can i|should i|found any(thing)?|any(thing)? (broken|wrong|new|left|else|problems?|issues?|bugs?|errors?|news|updates?))\\b.*$", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val wishing = Regex("\\b(how about|what about|what if|why not|why don't|will you|is it possible|is there a way|what (i|we) (want|need|mean))\\b", RegexOption.IGNORE_CASE)
    // "Do birds sleep" asks for a fact. "Do the icons first" and "do pushups next" don't.
    private val doThey = Regex("^((so|ok|okay|and|but|wait|hey|hm+)[, ]+)*do (most |all |some |any |many )?(?!this|these|things|its|his|always)([a-z]{2,}s|people|men|women|children|fish|sheep|mice|deer) (?!and\\b|first|next)[a-z]+\\b.*(?<!\\b(first|next|now|again|instead|please|too|later|today|then))$", RegexOption.IGNORE_CASE)
    fun isQuestion(text: String) = text.trim().replace('’', '\'').let { (asking.matches(it) || askingFast.matches(it) || doThey.matches(it)) && !wishing.containsMatchIn(it) }

    // "Show my best streak at the top" is work. "Show me what's waiting" is not.
    private val order = Regex("^(please |just |now |and |also |can you |could you |can u )*(add|show|make|change|fix|remove|put|move|let|use|hide|turn|rename|replace|sort|save|keep|group|write|draw|create|build)\\b(?! (me|it up|sure|sense|going|up)\\b).+", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val vague = Regex("^(hm+ |um+ |well |honestly |i |i'm |im |i am )*(not sure|unsure|dunno|idk|don't know|no idea)\\b.{0,24}$", RegexOption.IGNORE_CASE)
    // "Good name for a pantry app" wants a name, not an app.
    private val ideas = Regex("^(any |a |some |got |need |give me |i need |i want )*(good |nice |cool |better |short |new |other |more )*(names?|ideas?|advice|tips?|words?|titles?)\\b.{0,12}\\b(for|about|on|to)\\b.*", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    // "Give me an idea" wants an idea, not an app called Idea.
    private val wantsIdea = Regex("\\b(give me|got|have|need|any|suggest|throw me) (an?y? |some |a few )?(good |cool |fun )?(app )?ideas?\\b|\\bwhat (should|could|can) (i|we) (build|make|create)\\b", RegexOption.IGNORE_CASE)
    fun isOrder(text: String) = order.matches(text.trim().replace('’', '\''))
    // A new project needs clear words: build, make, an app, something that... Without them Sema asks first.
    private val build = Regex("\\b(build|make|create|design|code|start (a|the|on)|apps?|projects?|widgets?|games?|tools?|websites?|trackers?|something (to|that|for|where|which|like)|(i|we) (want|need)|i'?d (like|love)|idea for)\\b", RegexOption.IGNORE_CASE)
    fun saysBuild(text: String) = build.containsMatchIn(text.replace('’', '\''))
    private val workBefore = listOf("im late for the gym again" to "B", "streaks break when i travel" to "A", "i have a headache" to "B", "the letters are too small" to "A", "my kid wont eat anything green" to "B", "something that tells me when the laundry is done" to "A", "supposed to be packing right now haha" to "B", "it should remember my last search" to "A")
    /** Asked once more before words start any work that don't sound like an order. */
    fun wantsWork(said: Msg, before: String? = null): String {
        // "Got a better one?" right after a joke wants a joke.
        if (before != null) return turn("user", "Sema and the user of an app builder are chatting. Sema just said: ${plain(before, 300)}\nThe user says: ${plain(said.text, 800)}\n\nA. The user wants an app built, changed or fixed.\nB. The user reacts to what Sema said, wants more of the same, or just chats on.\nAnswer with one letter.") + ANSWER
        fun case(words: String) = "The user of an app builder says: $words\n\nA. The user wants an app built, changed or fixed.\nB. The user is just talking about their day.\nAnswer with one letter."
        return workBefore.joinToString("") { (w, l) -> turn("user", case(w)) + turn("model", l) } + turn("user", case(plain(said.text, 800))) + ANSWER
    }

    /** Asked before words start work that don't sound like an order: "will the icons be done today" wants an answer. */
    fun asksOrTells(said: Msg): String {
        fun case(words: String) = "The user of an app builder says: $words\n\nA. The user asks something, and wants an answer.\nB. The user wants something built, changed or fixed.\nAnswer with one letter."
        return listOf("got anything new for me" to "A", "timer needs a louder sound" to "B", "you find out why it was slow" to "A", "the buttons are too close together" to "B", "could the list be sorted by date" to "B", "will this one be ready soon" to "A").joinToString("") { (w, l) -> turn("user", case(w)) + turn("model", l) } + turn("user", case(plain(said.text, 800))) + ANSWER
    }

    private val choosing = Regex("\\b(would|should|do) (you|u|i) (pick|choose|recommend|suggest|prefer|go with|take|use)|\\bwhich (one|is better|do you)\\b|\\bbetter\\b", RegexOption.IGNORE_CASE)

    /** Nothing can be installed yet, and a small model forgets to say so. */
    private val install = Regex("\\b(install|download|publish|play store|app store|send (it|this|the build)|share (it|this|the build))\\b", RegexOption.IGNORE_CASE)
    fun wantsToInstall(text: String) = isQuestion(text) && install.containsMatchIn(text) && !Regex("\\b(gemma|model)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text) || Regex("^can (i|you|we|my \\w+) (install|download|publish)\\b.*", RegexOption.IGNORE_CASE).matches(text.trim())
fun install(canCode: Boolean) = "Not yet. What I build opens right here, from the project's page. Putting it on your home screen, in the Play Store or on someone else's phone isn't in this version." + if (canCode) "" else " And to build anything, I first need the model that writes the code. It's in Settings, under “Writes the code”."

    // "You told me it was done" and "that's wrong" are about the work, never new work. "You're useless" is about Sema.
    private val disputed = Regex("\\b((you|u) (told|said|promised|claimed)|(that|this|it)('s| is|s)? (wrong|not (right|true|correct))|no,? (thats|that's|you're|youre) wrong|(you're|youre|you are|ur) wrong|you got (it|that) wrong)\\b", RegexOption.IGNORE_CASE)
    private val scolded = Regex("\\b(you|you're|youre|you are|ur|u r|u are) (a |an |so |really |just |kind of |pretty |totally )*(useless|dumb|stupid|bad|terrible|awful|annoying|slow|boring|broken|idiot|suck|sucks|not (listening|helping|helpful))\\b|^(this|that) (sucks|is (useless|stupid|dumb))\\b|\\b(you|u) never (listen|learn|get it)\\b|\\bnot what i (said|asked|meant|wanted)\\b|\\byou('re| are) not (listening|getting it)\\b", RegexOption.IGNORE_CASE)
    fun isDisputed(text: String) = disputed.containsMatchIn(text.replace('’', '\''))
    fun isScolded(text: String) = scolded.containsMatchIn(text.replace('’', '\''))

    private val counting = Regex("\\bhow many (apps?|projects?)\\b", RegexOption.IGNORE_CASE)
    /** Counting is for the app. */
    fun count(text: String, world: World): String? {
        if (!counting.containsMatchIn(text) || !Regex("\\b(we|i|you|have|there|made|built|do)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)) return null
        val names = world.projects.map { it.name }
        val list = if (names.size < 2) names.joinToString() else names.dropLast(1).joinToString(", ") + " and " + names.last()
        val samples = world.projects.filter { world.isSample(it.id) }
        val suffix = when { samples.isEmpty() -> ""; samples.size == names.size -> if (names.size == 1) " It's a sample that came with the app." else " They're samples that came with the app."; else -> " ${samples.joinToString(" and ") { it.name }} ${if (samples.size == 1) "is a sample" else "are samples"} that came with the app." }
        return if (names.isEmpty()) "None yet. Tell me what to build, and we'll have one." else "You have ${names.size} ${if (names.size == 1) "project" else "projects"}: $list.$suffix"
    }

    /** A small model gives in or argues. The app just looks, and says what is true now. */
    fun disputed(text: String, world: World): String? {
        if (!isDisputed(text)) return null
        val names = world.projects.map { it.name }
        if (Regex("\\b(apps?|projects?)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text) && Regex("\\b(\\d+|one|two|three|four|five|no|only)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text) && names.size > 1)
            return "I see ${names.size} saved: ${names.dropLast(1).joinToString(", ")} and ${names.last()}. Which one shouldn't be there?"
        val project = near(text, world) ?: return null
        return "If I said that, I got it wrong. Here's where ${project.name} really is. ${world.report(project.id)}"
    }
    /** The one project these words point to. */
    fun near(text: String, world: World) = world.projects.filter { (words(text) intersect words(it.name)).isNotEmpty() }.singleOrNull()

    private val remembering = Regex("\\b(what (did|have) (i|we|you)|do you remember|remember when|did (i|we) (ever )?(tell|told|say|mention|talk))\\b", RegexOption.IGNORE_CASE)
    private val longAgo = Regex("\\b(yesterday|last (time|week|month|year|night)|ago|the other day|back then|this morning|before christmas)\\b", RegexOption.IGNORE_CASE)
    private val toldYou = Regex("\\b(i|we) (already |ever )?(told|mentioned|said|showed)( to)? (you|u)\\b|\\b(did|have) (i|we) (already |ever )?(tell|told|mention|mentioned|say|said)\\b", RegexOption.IGNORE_CASE)
    fun isLongAgo(text: String) = isQuestion(text) && toldYou.containsMatchIn(text) || remembering.containsMatchIn(text) && longAgo.containsMatchIn(text) && Regex("\\b(tell|told|say|said|talk|talked|mention|mentioned|ask|asked|discuss|remember)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)

    /** Bad news is told the way it was written down by whoever got stuck. */
    fun stuck(text: String, item: Item): String? {
        val t = text.trim().replace('’', '\'').trimEnd('?', '!', '.', ' ')
        fun has(words: String) = Regex("\\b($words)\\b", RegexOption.IGNORE_CASE).containsMatchIn(t)
        return when {
            item.kind != Kind.STUCK || item.broke.isEmpty() || t.length > 60 -> null
            has("gone|lost|lose|safe|delete[d]?") -> "Nothing is lost. Everything from before this step is safe. ${item.next}"
            has("like i'?m|simpler|simple words|in english|don'?t (get|understand)") -> null
            has("now what|what now|what next|what's next|whats next|next step") || Regex("^(so )?(what )?(now|next)( what)?$", RegexOption.IGNORE_CASE).matches(t) -> "${item.next} Tap Try another way and I'll do that. Or do you see another way?"
            has("what happened|what broke|what'?s wrong|what went wrong|why|explain") -> "${item.broke} ${item.why}\n\n${item.next} Or do you see another way?"
            else -> null
        }
    }

    /** Says how, and not only "try again". */
    fun ownWay(text: String) = Regex("[\\p{L}']+").findAll(text).count() > 3 && !Regex("\\b(another way|again|once more|different way|try (it|that)|start over)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)

    // "I can't find my keys" asks for nothing. "I need you to text mom" does.
    private val telling = Regex("^(i|i'm|im|my|the|our|it|it's|its|we|this|that|they|he|she)\\b", RegexOption.IGNORE_CASE)
    private val errand = Regex("\\b(you|u|text|call|email|mail|message|remind\\w*|play|search|google|look up|order|send|alarm|timer|weather|news|book|directions)\\b", RegexOption.IGNORE_CASE)
    fun isTelling(text: String) = text.trim().replace('’', '\'').let { telling.containsMatchIn(it) && !isQuestion(it) && !errand.containsMatchIn(it) }

    const val CANT = "I can't do that one. I stay offline and only work on your apps in here."

    /** Everything the message could mean right now. */
    fun meanings(said: Msg, world: World): List<Meaning> = buildList {
        val question = openQuestion(said, world)
        val screen = world.item(said.aboutItem)?.takeIf { it.open }
        val asks = isQuestion(said.text)
        val named = world.projects.filter { it.id != said.projectId && said.text.contains(it.name, ignoreCase = true) }
        if (question != null) add(Meaning("The user wants to know more about your question before answering it.")) else {
            add(Meaning("The user asks about their work: a project, job, build, step or choice, how it is going, or how this app works."))
        }
        add(Meaning("The user just talks, complains, says hi or thanks, or asks for an idea, advice or general knowledge.", chat = true))
        add(Meaning("The user asks for a reminder, the weather, news, mail, a call, or something on the internet.", reply = CANT))
        if (asks) return@buildList
        if (question?.await == Await.WHERE) {
            world.projects.take(8).forEach { add(Meaning("The user picks the project ${it.name}.", Does.Where(it.id))) }
            add(Meaning("The user wants a new project for it.", Does.Where(null)))
            return@buildList
        }
        if (question != null) {
            add(Meaning("The user answers your question, or says that you can choose.", Does.TakeAsAnswer))
            named.take(3).forEach { add(Meaning("The user asks for something else, in ${it.name}.", Does.Start(it.id))) }
            return@buildList
        }
        if (screen != null) {
            val name = world.job(screen.jobId)?.title ?: screen.title
            when (screen.kind) {
                Kind.BUILD -> {
                    add(Meaning("The user says what is wrong or should change in this build of “$name”.", Does.TakeAsAnswer))
                    add(Meaning("The user is happy with this build and wants to keep it.", Does.Nothing, "If you're happy with it, press Keep it on the build. I leave that to you."))
                    add(Meaning("The user wants to throw this build away.", Does.Nothing, "You can throw it away on the build's page. I leave that to you."))
                }
                Kind.PLAN -> {
                    add(Meaning("The user wants something in this plan changed, added or left out.", Does.TakeAsAnswer))
                    add(Meaning("The user agrees with the plan and wants the work to start.", Does.Nothing, "Press Start under the plan, and I'll begin."))
                }
                Kind.QUESTION, Kind.PICK, Kind.STUCK -> {
                    screen.options.forEach { add(Meaning("The user chooses “${it.label}”.", Does.Choose(it.label))) }
                    add(Meaning(if (screen.kind == Kind.STUCK) "The user says what else to try." else "The user wants neither of these, but something else instead.", Does.TakeAsAnswer))
                }
            }
        }
        // In a project, work is for that project, unless you name another one. A question on the screen gets answered first.
        val here = if (screen != null && screen.kind != Kind.BUILD && screen.kind != Kind.PLAN) emptyList() else if (said.projectId == null) world.projects.take(5) else listOfNotNull(world.project(said.projectId)) + named.take(2)
        here.forEach { add(Meaning("The user wants something new added, changed or fixed in ${it.name} (${it.about.take(60).trimEnd('.')}).", Does.Start(it.id))) }
        if (said.projectId == null) {
            if (world.projects.isNotEmpty()) add(Meaning("The user wants something added, changed or fixed, but doesn't say in which project.", Does.AskWhere))
            add(Meaning("The user wants a new app or a new project, or names something to build.", Does.StartNewProject))
        }
        val running = world.jobs.filter { (said.projectId == null || it.projectId == said.projectId) && (it.working || it.paused) && it.live }
        if (running.any { !it.paused }) add(Meaning("The user wants running work to stop or pause.", Does.Pause(true)))
        if (running.any { it.paused }) add(Meaning("The user wants paused work to go on.", Does.Pause(false)))
    }

    // "How's it going?" and "what's waiting on me?" get the app's own report. It is always right, and it needs no model.
    private val overview = Regex("(how's|how is|how are|hows) (it|everything|things|all|the work|work)( going| coming along| looking)?|(what's|whats|what is) (waiting|running|next|new|left|going on|up|happening|the status|on my plate)( (on|for) me| now| right now)?|(any news|any updates?|anything new|anything for me|status|progress|update)( please)?|what (should|do) i (do|need to do)( first| next| now| today)*|what needs me|where are we", RegexOption.IGNORE_CASE)
    fun isOverview(text: String) = overview.matches(text.trim().replace('’', '\'').trimEnd('?', '.', '!', ' ').replace(Regex("^((so|ok|okay|hey|hi)[, ]+)+", RegexOption.IGNORE_CASE), ""))

    private val unsure = Regex("\\?|\\b(idk|dunno|don't know|not sure|unsure|don't get|don't understand|explain|mean|means|huh|confused|hello|hi|hey|thanks|thank you)\\b", RegexOption.IGNORE_CASE)

    /** What the message means, from how likely the model finds each line. */
    fun decide(said: Msg, world: World, meanings: List<Meaning>, likely: List<Float>): Meaning {
        val text = said.text.trim().replace('’', '\'')
        val best = meanings[likely.withIndex().maxBy { it.value }.index]
        fun of(does: Does) = meanings.indexOfFirst { it.does == does }
        val question = openQuestion(said, world)
        if (question?.await == Await.WHERE && !isQuestion(text)) {
            val named = world.projects.filter { (words(text) intersect words(it.name)).isNotEmpty() }
            if (named.size == 1) of(Does.Where(named[0].id)).let { if (it >= 0) return meanings[it] }
        }
        // "Something in the middle" picks none of the choices on the screen.
        if (question == null && world.item(said.aboutItem)?.let { it.open && it.options.isNotEmpty() } == true && inBetween.containsMatchIn(text)) of(Does.TakeAsAnswer).let { if (it >= 0) return meanings[it] }
        // "An app that reminds me to drink" asks for an app, not for a reminder.
        if (best.reply == CANT && question == null && wantsApp.containsMatchIn(text)) of(Does.StartNewProject).let { if (it >= 0) return meanings[it] }
        // Not sure of anything, or asking for ideas: that is talk, not work.
        if (question == null && said.aboutItem == null && (vague.matches(text) || ideas.matches(text) || wantsIdea.containsMatchIn(text) && !Regex("\\bi (have|got|'ve got) an? \\w*? ?idea\\b", RegexOption.IGNORE_CASE).containsMatchIn(text))) return meanings.first { it.chat }
        // An order is never small talk.
        if (best.does == null && question == null && order.matches(text)) meanings.indices.filter { meanings[it].does != null }.maxByOrNull { likely[it] }?.let { return decideWhere(said, world, meanings, meanings[it]) }
        // "Which one would you pick?" is about what is on the screen, or what was just asked.
        if (best.chat && (question != null || world.item(said.aboutItem)?.open == true) && choosing.containsMatchIn(text)) return meanings.first { it.does == null && it.reply == null && !it.chat }
        // You were just asked something, and this isn't a question back. Then it is the answer.
        if (best.does == null && question != null && !unsure.containsMatchIn(text)) of(Does.TakeAsAnswer).let { if (it >= 0) return meanings[it] }
        // With no projects at all, a wish is easy to mistake for small talk.
        if (best.chat && world.projects.isEmpty() && !unsure.containsMatchIn(text)) of(Does.StartNewProject).let { if (it >= 0 && likely[it] > .12f) return meanings[it] }
        return decideWhere(said, world, meanings, best)
    }

    fun wantsApp(text: String) = wantsApp.containsMatchIn(text)
    private val wantsApp = Regex("\\b(want|need|like|love|build|make|create)\\b.{0,20}\\b(app|widget|tracker)\\b", RegexOption.IGNORE_CASE)
    private val newThing = Regex("\\b(new|apps?|projects?|tracker|game|build me|make me|separate|its own)\\b", RegexOption.IGNORE_CASE)
    private val changing = Regex("^(please |just |now |and |also |can you |could you |can u )*(add|change|fix|remove|hide|rename|move|sort|put)\\b", RegexOption.IGNORE_CASE)
    private val inBetween = Regex("\\b(neither|in the middle|in between|between the two|something else|none of (them|these|those))\\b", RegexOption.IGNORE_CASE)

    private fun decideWhere(said: Msg, world: World, meanings: List<Meaning>, best: Meaning): Meaning {
        fun of(does: Does) = meanings.indexOfFirst { it.does == does }
        if (said.projectId == null && best.does == Does.StartNewProject && world.projects.isNotEmpty()) {
            // "Add a search bar" changes something that is there. "A widget for my habits" says where.
            val named = world.projects.filter { (words(said.text) intersect words(it.name)).isNotEmpty() }
            if (named.size == 1 && !newThing.containsMatchIn(said.text)) of(Does.Start(named[0].id)).let { if (it >= 0) return meanings[it] }
            if (named.isEmpty() && changing.containsMatchIn(said.text.trim())) of(Does.AskWhere).let { if (it >= 0) return meanings[it] }
        }
        // Where work belongs: your words decide first. Without a word that points to a project, one tap beats a guess.
        if (said.projectId == null && (best.does is Does.Start || best.does == Does.AskWhere)) {
            val named = world.projects.filter { (words(said.text) intersect words(it.name)).isNotEmpty() }
            if (named.size == 1) of(Does.Start(named[0].id)).let { if (it >= 0) return meanings[it] }
            if (best.does is Does.Start && world.projects.size > 1 && !pointsTo(said.text, world.project(best.does.projectId))) return meanings.getOrElse(of(Does.AskWhere)) { best }
        }
        return best
    }

    fun words(text: String) = Regex("[\\p{L}\\d]{4,}").findAll(text.lowercase()).map { it.value.removeSuffix("s") }.toSet() - setOf("with", "that", "this", "from", "your", "what", "daily", "project")
    private fun pointsTo(text: String, project: Project?) = project != null && (words(text) intersect words("${project.name} ${project.about}")).isNotEmpty()

    fun letters(count: Int) = LETTERS.take(count)

    fun pick(said: Msg, world: World, meanings: List<Meaning>, now: Long, realCoding: Boolean = false) = start(said, world, saved(said, world, now, realCoding), realCoding) +
        (openQuestion(said, world)?.let { "You asked before this: “${plain(it.asks ?: it.text, 300)}”\n" } ?: "") +
        "What does the user want? Pick the one line that fits best.\n" + meanings.mapIndexed { i, m -> "${LETTERS[i]}. ${plain(m.says, 300)}" }.joinToString("\n") +
        "\nAnswer with one letter.<turn|>\n$ANSWER"

    // ---- answers ----

    /** For words about the work. For everything else, see [Moods]. */
    fun answer(said: Msg, world: World, now: Long, realCoding: Boolean = false) = start(said, world, saved(said, world, now, realCoding), realCoding) +
        (openQuestion(said, world)?.let { "You asked: “${plain(it.asks ?: it.text, 300)}” The user hasn't answered yet. Say in simple words what the question is about, so they can choose. " } ?: "") +
        "Answer in one to three short sentences, from the saved facts and how the app works." + (if (choosing.containsMatchIn(said.text)) " Name the one choice you would make, and the reason." else "") + (if (world.item(said.aboutItem)?.let { it.open && it.kind == Kind.STUCK } == true) " This is bad news, so no jokes. Use what's on the user's screen, in the simplest everyday words, and compare it to something in a house or a kitchen if that helps." else "") +
        (if (isDisputed(said.text)) " The user thinks you have something wrong. Say kindly what you have saved about it, by name. Never say what the user thinks or why, and never say that the user is right or wrong." else "") + "<turn|>\n$ANSWER"

    /** What the model wrote, without the marks and habits that don't belong in a chat. */
    fun clean(text: String): String {
        var t = text.substringAfterLast("<channel|>").substringBefore("<turn|>").replace(Regex("<\\|?[a-z_]+\\|?>"), "")
            .replace("**", "").replace("—", ", ").replace(Regex(" +,"), ",").replace(Regex("^\\s*(Sema|Answer)\\s*:\\s*"), "").trim().trim('"', '“', '”').trim()
        // The quotes around the whole answer go. The one that ends I pick "Rhythm." stays.
        if (t.count { it == '"' } % 2 == 1) t += '"'
        if (t.count { it == '“' } > t.count { it == '”' }) t += '”'
        // A long answer that ran out of room: end on the last whole sentence.
        if (t.length > 350 && t.last() !in ".!?”)") t.indexOfLast { it in ".!?" }.let { if (it > 20) t = t.take(it + 1) }
        // The words for the model aren't words for you.
        t = t.replace(Regex("\\b(the app's |the |my |any )?(saved facts|my notes)\\b", RegexOption.IGNORE_CASE)) { m -> if (m.range.first == 0) "My notes" else if (m.value.startsWith("any", true)) "any notes" else "my notes" }
        // "I can only work with the facts I have saved" is how Sema works inside. The sentence before it already says what matters.
        val kept = Regex("(?<=[.!?])\\s+").split(t).filter { !inside.containsMatchIn(it) }
        if (kept.isNotEmpty() && inside.containsMatchIn(t)) t = kept.joinToString(" ")
        return casual(t.replace(Regex("\n{3,}"), "\n\n"))
    }

    private val inside = Regex("\\b((the|app|app's|saved|any) facts|facts (about|i have|that i|saved)|only (use|work with|see) (the|what) (facts|information|projects)|information (i have )?saved in the app)\\b", RegexOption.IGNORE_CASE)
    private val stiff = listOf("I am" to "I'm", "I will" to "I'll", "I have not" to "I haven't", "It is" to "It's", "it is" to "it's", "That is" to "That's", "You are" to "You're", "you are" to "you're", "do not" to "don't", "Do not" to "Don't",
        "does not" to "doesn't", "did not" to "didn't", "is not" to "isn't", "are not" to "aren't", "cannot" to "can't", "will not" to "won't").map { (a, b) -> Regex((if (a == "it is") "(?<!\\b(for|of|with|to|in|on|about|from|behind|after|before) )" else "") + "\\b$a\\b(?= [a-z])") to b }
    /** The model writes like a letter. This makes it a text message. "It is." at the end of a sentence stays. */
    private fun casual(text: String) = stiff.fold(text) { t, (long, short) -> t.replace(long, short) }
}
