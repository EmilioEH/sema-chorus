package com.emilioeh.semachorus.talk

import com.emilioeh.semachorus.*
import com.emilioeh.semachorus.ai.Does
import com.emilioeh.semachorus.ai.Question

/** One thing a message can mean. The model picks a letter, and the app does the rest, so it can't do anything else. */
data class Meaning(val says: String, val does: Does?, val reply: String? = null)

/** The words around your words. Everything here is plain text in, plain text out, so it can be tested on a computer. */
object Prompts {
    /** Gemma's own way of marking who speaks. Your text can't fake it, because [plain] breaks the marks. */
    private fun turn(who: String, text: String) = "<|turn>$who\n${text.trim()}<turn|>\n"
    private const val ANSWER = "<|turn>model\n"
    private fun plain(text: String, max: Int) = text.replace("<|", "< |").replace("|>", "| >").trim().let { if (it.length <= max) it else it.take(max) + " … (cut here, the rest is saved)" }

    val rules = """
        You are Sema. You live in Sema Chorus, an Android app that builds small apps on the user's own phone, without internet. You are the one the user talks to. Other parts of the app plan, build and check.

        How you talk:
        - Short, plain words. One to three short sentences. No lists, no headings, no emoji, no jokes, no flattery.
        - Say the answer first. Talk to the user as "you". You are "I".

        What you may say:
        - With every message you get the app's saved facts. For anything about projects, jobs, steps, builds or time, use only those facts. If the facts don't say it, say you don't know. Never guess a time or a percentage.
        - You can't go online, read code or files, open screens or press buttons. You can't remind the user later. Never say that you did or will do any of that.
        - You can answer general questions from what you know. If you aren't sure, say so.

        How the app works:
        - To start work, the user just tells you what to build or change. You ask one question, a plan gets written, and the user reads it in the Inbox and presses Start.
        - The Inbox holds everything that waits for the user: plans to read, questions, and builds to try.
        - After trying a build, the user presses Keep it, asks for a fix, or throws it away. Only the user decides that.
        - The phone has room for one model at a time, so while a step runs you can't answer.
        - Settings is the gear at the top right.

        This is an early test version. Only your words are real. The plans, steps, builds and findings are made-up samples, and no app gets built yet. Say so when the user asks if the work is real, or wants to use or install a build.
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

    private fun start(said: Msg, world: World, now: Long) = turn("system", rules) + before(said, world) +
        "<|turn>user\nThe app's saved facts:\n${plain(world.facts(said.projectId, said.aboutItem?.takeIf { world.item(it) != null }, now), 5000)}\n\nThe user says:\n${plain(said.text, 2500)}\n\n"

    // ---- what do you mean? ----

    private const val LETTERS = "ABCDEFGHIJKLMNOP"

    /** Everything the message could mean right now. The first one is always "just talking". */
    fun meanings(said: Msg, world: World): List<Meaning> = buildList {
        val question = world.chat.firstOrNull { it.id == said.replyTo }?.takeIf { it.await != null }
        val screen = world.item(said.aboutItem)?.takeIf { it.open }
        add(Meaning("The user asks a question, wants to know something, or just talks.", null))
        if (question?.await == Await.WHERE) {
            world.projects.take(8).forEach { add(Meaning("The user picks the project ${it.name}.", Does.Where(it.id))) }
            add(Meaning("The user wants a new project for it.", Does.Where(null)))
            return@buildList
        }
        if (question != null) add(Meaning("The user answers your question “${question.text.take(200)}”", Does.TakeAsAnswer))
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
                    add(Meaning(if (screen.kind == Kind.STUCK) "The user says what else to try." else "The user answers “${screen.title}” with something else.", Does.TakeAsAnswer))
                }
            }
        }
        // In a project, work is for that project, unless you name another one.
        val here = world.projects.filter { said.projectId == null || it.id == said.projectId || said.text.contains(it.name, ignoreCase = true) }.take(6)
        here.forEach { add(Meaning("The user wants something new added, changed or fixed in ${it.name} (${it.about.take(60).trimEnd('.')}).", Does.Start(it.id))) }
        if (said.projectId == null) {
            if (world.projects.isNotEmpty()) add(Meaning("The user wants something added, changed or fixed, but doesn't say in which project.", Does.AskWhere))
            add(Meaning("The user wants a new app or a new project.", Does.StartNewProject))
        }
        val running = world.jobs.filter { (said.projectId == null || it.projectId == said.projectId) && it.phase in listOf(Phase.PLANNING, Phase.WORKING) }
        if (running.any { !it.paused }) add(Meaning("The user wants running work to stop or pause.", Does.Pause(true)))
        if (running.any { it.paused }) add(Meaning("The user wants paused work to go on.", Does.Pause(false)))
    }

    fun letters(count: Int) = LETTERS.take(count)

    fun pick(said: Msg, world: World, meanings: List<Meaning>, now: Long) = start(said, world, now) +
        "What does the user want? Pick the one line that fits best.\n" + meanings.mapIndexed { i, m -> "${LETTERS[i]}. ${plain(m.says, 300)}" }.joinToString("\n") +
        "\nAnswer with one letter.<turn|>\n$ANSWER"

    // ---- answers ----

    fun answer(said: Msg, world: World, now: Long) = start(said, world, now) +
        "Answer the user now, in one to three short sentences.<turn|>\n$ANSWER"

    /** What the model wrote, without the marks and habits that don't belong in a chat. */
    fun clean(text: String): String {
        var t = text.substringAfterLast("<channel|>").substringBefore("<turn|>").replace(Regex("<\\|?[a-z_]+\\|?>"), "")
            .replace("**", "").replace("—", ", ").replace(Regex(" +,"), ",").replace(Regex("^\\s*(Sema|Answer)\\s*:\\s*"), "").trim().trim('"', '“', '”').trim()
        // A long answer that ran out of room: end on the last whole sentence.
        if (t.length > 350 && t.last() !in ".!?”)") t.indexOfLast { it in ".!?" }.let { if (it > 20) t = t.take(it + 1) }
        return t.replace(Regex("\n{3,}"), "\n\n")
    }

    // ---- the first question ----

    private const val QUESTION = "Question:"

    fun firstQuestion(job: Job, world: World): String {
        val p = world.project(job.projectId)
        val about = if (job.newProject) "This is a new app. Nothing is built yet." else "It is a change to ${p?.name}: ${p?.about}." + p?.notes.orEmpty().takeLast(6).joinToString("") { "\n- ${it.text}" }
        return turn("system", rules) + "<|turn>user\n" + plain(about, 1500) + "\n\nThe user asked for this work:\n" + plain(job.ask, 3000) + "\n\n" + """
            Before the plan gets written, ask the user the one question whose answer changes the work the most. Ask about what the user wants to see or do, never about code or tools. Don't ask what the user already said.
            Write two lines and nothing else:
            Question: one short question
            Choices: two or three short answers, with | between them
        """.trimIndent() + "<turn|>\n" + ANSWER + QUESTION
    }

    fun question(wrote: String): Question? {
        val text = clean(wrote).removePrefix(QUESTION).trim()
        val ask = clean(text.lineSequence().first().substringBefore("Choices:")).trim()
        if (ask.length !in 8..220 || '?' !in ask) return null
        val choices = text.substringAfter("Choices:", "").lineSequence().firstOrNull().orEmpty().split("|").map { it.trim().trim('.', '-', '"', '*').replaceFirstChar { c -> c.uppercase() } }
            .filter { it.length in 1..40 }.distinct().take(3)
        return Question(ask.take(ask.lastIndexOf('?') + 1), if (choices.size >= 2) choices else emptyList())
    }
}
