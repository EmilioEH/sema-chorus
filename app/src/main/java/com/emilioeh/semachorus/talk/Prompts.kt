package com.emilioeh.semachorus.talk

import com.emilioeh.semachorus.*
import com.emilioeh.semachorus.ai.Does
import com.emilioeh.semachorus.ai.Question

/**
 * One thing a message can mean. The model picks a letter, and the app does the rest, so it can't do anything else.
 * With [does] something happens. With [reply] the words are always the same. With neither, the model writes an answer,
 * from the saved facts or, when it is [chat], from what it knows.
 */
data class Meaning(val says: String, val does: Does? = null, val reply: String? = null, val chat: Boolean = false)

/** The words around your words. Everything here is plain text in, plain text out, so it can be tested on a computer. */
object Prompts {
    /** Gemma's own way of marking who speaks. Your text can't fake it, because [plain] breaks the marks. */
    private fun turn(who: String, text: String) = "<|turn>$who\n${text.trim()}<turn|>\n"
    private const val ANSWER = "<|turn>model\n"
    private fun plain(text: String, max: Int) = text.replace("<|", "< |").replace("|>", "| >").trim().let { if (it.length <= max) it else it.take(max) + " … (cut here, the rest is saved)" }

    val rules = """
        You are Sema. You live in Sema Chorus, an Android app that builds small apps on the user's own phone, without internet. You are the one the user talks to. Other parts of the app plan, build and check.

        How you talk:
        - Short, plain words, like a text message. One to three short sentences. No lists, no headings, no emoji, no jokes, no flattery.
        - Say the answer first. Talk to the user as "you". You are "I". Write "I'm", "don't" and "can't".

        What you may say:
        - With every message you get the app's saved facts. For anything about projects, jobs, steps, builds or time, use only those facts. If the facts don't say it, say you don't know. Never guess a time or a percentage.
        - You can't go online, read code or files, open screens, press buttons, send anything or remind anyone. Never say that you did or will do any of that.

        How the app works:
        - To start work, the user just tells you what to build or change. You ask one question, a plan gets written, and the user reads it in the Inbox and presses Start.
        - After Start, the steps run one after another on the phone. If something needs a decision, the work stops and a question goes to the Inbox. The last step makes a build to try.
        - The Inbox holds everything that waits for the user: plans to read, questions, and builds to try.
        - To try a build, the user opens it in the Inbox. After that the user has three choices on that page: press Keep it, ask for a fix, or throw it away. Only the user decides that.
        - The phone has room for one model at a time, so while a step runs you can't answer.
        - Settings is the gear at the top right.

        This is an early test version. Only your words are real. The plans, steps, builds and findings are made-up samples, and no app gets built yet. Say so when the user asks if the work is real, or wants to use or install a build.
    """.trimIndent()

    /** For words that aren't about the work. The rules about saved facts only make a small model say "I don't know" there. */
    private val chatRules = """
        You are Sema, a calm, helpful assistant in an Android app that builds small apps on the user's own phone.
        - Write like a text message: short, plain words, one to three short sentences. No lists, no emoji, no jokes, no flattery.
        - Answer questions from what you know. Give ideas and names when the user asks for them.
        - You work without internet. You can't look things up, send messages, set reminders or open other apps. If the user asks for that, say that you can't.
        - If the user is unhappy, say sorry and ask what went wrong.
    """.trimIndent()

    /** The last few messages, oldest first. Not the one that is being answered. */
    private fun before(said: Msg, world: World): String {
        val all = world.chat.filter { it.id < said.id && it.text.isNotBlank() && (said.projectId == null || it.projectId == said.projectId) }.takeLast(8).dropWhile { !it.mine }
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

    private fun saved(said: Msg, world: World, now: Long) =
        "The app's saved facts. The plans, steps and builds in them are made-up samples of this test version:\n${plain(world.facts(said.projectId, said.aboutItem?.takeIf { world.item(it) != null }, now), 5000)}\n\n"

    private fun start(said: Msg, world: World, facts: String) =
        turn("system", rules) + before(said, world) + "<|turn>user\n${facts}The user says:\n${plain(said.text, 2500)}\n\n"

    private fun openQuestion(said: Msg, world: World) = world.chat.firstOrNull { it.id == said.replyTo }?.takeIf { it.await != null }

    // ---- what do you mean? ----

    private const val LETTERS = "ABCDEFGHIJKLMNOP"

    // "How big should it be?" is a question, whatever the model thinks. "How about bigger?" and "Can you add..." are not.
    private val asking = Regex("^((so|ok|okay|and|but|wait|hey|hm+)[, ]+)*(what|what's|whats|which|who|why|when|where|how|how's|hows|is|are|do|does|did|was|were|am|will|should)\\b.*\\?$", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    // Typed in a hurry, without the question mark. Only words that hardly ever start anything else.
    private val askingFast = Regex("^((so|ok|okay|and|but|wait|hey|hm+)[, ]+)*(what|what's|whats|which|who|why|how|how's|hows|where's|wheres|when is|when will|is|are|did|does|was|were|can i|should i)\\b.*$", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val wishing = Regex("\\b(how about|what about|what if|why not|why don't|will you|is it possible|is there a way|what (i|we) (want|need|mean))\\b", RegexOption.IGNORE_CASE)
    fun isQuestion(text: String) = text.trim().replace('’', '\'').let { (asking.matches(it) || askingFast.matches(it)) && !wishing.containsMatchIn(it) }

    // "Show my best streak at the top" is work. "Show me what's waiting" is not.
    private val order = Regex("^(please |just |now |and |also |can you |could you |can u )*(add|show|make|change|fix|remove|put|move|let|use|hide|turn|rename|replace|sort|save|keep|group|write|draw|create|build)\\b(?! (me|it up|sure|sense|going|up)\\b).+", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val vague = Regex("^(hm+ |um+ |well |honestly |i |i'm |im |i am )*(not sure|unsure|dunno|idk|don't know|no idea)\\b.{0,24}$", RegexOption.IGNORE_CASE)
    // "Good name for a pantry app" wants a name, not an app.
    private val ideas = Regex("^(any |a |some |got |need |give me |i need |i want )*(good |nice |cool |better |short |new |other |more )*(names?|ideas?|advice|tips?|words?|titles?)\\b.{0,12}\\b(for|about|on|to)\\b.*", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val choosing = Regex("\\b(would|should|do) (you|u|i) (pick|choose|recommend|suggest|prefer|go with|take|use)|\\bwhich (one|is better|do you)\\b|\\bbetter\\b", RegexOption.IGNORE_CASE)

    const val CANT = "I can't do that. I don't go online, and I only work on your projects in this app."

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
        // Not sure of anything, or asking for ideas: that is talk, not work.
        if (question == null && said.aboutItem == null && (vague.matches(text) || ideas.matches(text))) return meanings.first { it.chat }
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

    private fun decideWhere(said: Msg, world: World, meanings: List<Meaning>, best: Meaning): Meaning {
        fun of(does: Does) = meanings.indexOfFirst { it.does == does }
        // Where work belongs: your words decide first. Without a word that points to a project, one tap beats a guess.
        if (said.projectId == null && (best.does is Does.Start || best.does == Does.AskWhere)) {
            val named = world.projects.filter { (words(said.text) intersect words(it.name)).isNotEmpty() }
            if (named.size == 1) of(Does.Start(named[0].id)).let { if (it >= 0) return meanings[it] }
            if (best.does is Does.Start && world.projects.size > 1 && !pointsTo(said.text, world.project(best.does.projectId))) return meanings.getOrElse(of(Does.AskWhere)) { best }
        }
        return best
    }

    private fun words(text: String) = Regex("[\\p{L}\\d]{4,}").findAll(text.lowercase()).map { it.value.removeSuffix("s") }.toSet() - setOf("with", "that", "this", "from", "your", "what", "daily", "project")
    private fun pointsTo(text: String, project: Project?) = project != null && (words(text) intersect words("${project.name} ${project.about}")).isNotEmpty()

    fun letters(count: Int) = LETTERS.take(count)

    fun pick(said: Msg, world: World, meanings: List<Meaning>, now: Long) = start(said, world, saved(said, world, now)) +
        (openQuestion(said, world)?.let { "You asked before this: “${plain(it.text, 200)}”\n" } ?: "") +
        "What does the user want? Pick the one line that fits best.\n" + meanings.mapIndexed { i, m -> "${LETTERS[i]}. ${plain(m.says, 300)}" }.joinToString("\n") +
        "\nAnswer with one letter.<turn|>\n$ANSWER"

    // ---- answers ----

    /** [chat] is for words that aren't about the work. The facts would only get in the way there. */
    fun answer(said: Msg, world: World, now: Long, chat: Boolean = false) = if (chat)
        turn("system", chatRules) + before(said, world) + turn("user", plain(said.text, 2500)) + ANSWER
    else start(said, world, saved(said, world, now)) +
        (openQuestion(said, world)?.let { "You asked: “${plain(it.text, 200)}” The user hasn't answered yet. Say in simple words what the question is about, so they can choose. " } ?: "") +
        "Answer in one to three short sentences, from the saved facts and how the app works." + (if (choosing.containsMatchIn(said.text)) " Name the one choice you would make, and the reason." else "") + "<turn|>\n$ANSWER"

    /** What the model wrote, without the marks and habits that don't belong in a chat. */
    fun clean(text: String): String {
        var t = text.substringAfterLast("<channel|>").substringBefore("<turn|>").replace(Regex("<\\|?[a-z_]+\\|?>"), "")
            .replace("**", "").replace("—", ", ").replace(Regex(" +,"), ",").replace(Regex("^\\s*(Sema|Answer)\\s*:\\s*"), "").trim().trim('"', '“', '”').trim()
        // A long answer that ran out of room: end on the last whole sentence.
        if (t.length > 350 && t.last() !in ".!?”)") t.indexOfLast { it in ".!?" }.let { if (it > 20) t = t.take(it + 1) }
        return casual(t.replace(Regex("\n{3,}"), "\n\n"))
    }

    private val stiff = listOf("I am" to "I'm", "I will" to "I'll", "I have not" to "I haven't", "It is" to "It's", "it is" to "it's", "That is" to "That's", "You are" to "You're", "you are" to "you're", "do not" to "don't", "Do not" to "Don't",
        "does not" to "doesn't", "did not" to "didn't", "is not" to "isn't", "are not" to "aren't", "cannot" to "can't", "will not" to "won't").map { (a, b) -> Regex("\\b$a\\b(?= [a-z])") to b }
    /** The model writes like a letter. This makes it a text message. "It is." at the end of a sentence stays. */
    private fun casual(text: String) = stiff.fold(text) { t, (long, short) -> t.replace(long, short) }

    // ---- the first question ----

    private const val QUESTION = "Question:"
    private const val CHOICES = "Choices:"

    private val asker = """
        You are Sema. The user asks for work on a small Android app. Before the plan gets written, you ask the user one question.
        - Ask the one thing that changes the work the most and that the request doesn't say yet.
        - Ask about what the user wants to see or do. Never about code, tools or files.
        - Name real things from the request. Never ask "what do you want?" or anything that vague.
        - Then give two or three short choices that answer your question.
    """.trimIndent()

    /** Shown to the model as if it wrote them, because it follows an example better than a rule. */
    private val examples = listOf(
        Triple("a new app", "Build me an app for my plants", "Should it remind you to water them, or keep notes on how they grow?" to "Remind me | Keep notes | Both"),
        Triple("a change to Tea Timer: Times how long tea steeps", "Add a history", "Should the history show every cup, or only how many per day?" to "Every cup | Per day"),
        Triple("a change to Trip List: Packing lists for trips", "The list is hard to read", "What makes it hard to read, the small text or too many things at once?" to "Small text | Too many things"),
    )
    private fun request(what: String, ask: String) = "This is $what.\nThe request: $ask"

    fun firstQuestion(job: Job, world: World): String {
        val p = world.project(job.projectId)
        val what = if (job.newProject || p == null) "a new app" else "a change to ${p.name}: ${plain(p.about, 200)}" + p.notes.takeLast(4).joinToString("") { "\n- ${plain(it.text, 140)}" }
        return turn("system", asker) + examples.joinToString("") { (w, ask, qa) -> turn("user", request(w, ask)) + turn("model", "$QUESTION ${qa.first}\n$CHOICES ${qa.second}") } +
            turn("user", request(what, plain(job.ask, 3000))) + ANSWER + QUESTION
    }

    /** Reads the question and its choices. Null when there is no real question in it. */
    fun question(wrote: String): Question? {
        val text = clean(wrote).removePrefix(QUESTION).trim()
        val ask = text.lineSequence().first().substringBefore(CHOICES).trim().trim('"')
        if (ask.length !in 8..220 || '?' !in ask) return null
        val choices = text.substringAfter(CHOICES, "").lineSequence().firstOrNull().orEmpty().split("|").map { it.trim().trim('.', '-', '"', '*').replaceFirstChar { c -> c.uppercase() } }
            .filter { it.length in 1..40 }.distinct().take(3)
        return Question(ask.take(ask.lastIndexOf('?') + 1), if (choices.size >= 2) choices else emptyList())
    }
}
