package com.emilioeh.semachorus.ai

import com.emilioeh.semachorus.*
import kotlinx.coroutines.flow.Flow

/**
 * Everything the app asks of an AI, and nothing else. The screens never see this; only the Director does.
 *
 * To connect real models, write another class with these functions. The Director already treats the phone as
 * having room for one model at a time: it never calls [reply] or [plan] while [work] is running. The only things it
 * runs together are steps in the same group, which share one loaded model.
 *
 * Any of these can be cancelled halfway (you pressed Pause, or the phone got too hot). A cancelled step starts over.
 */
interface Brain {
    /** Talking: one answer to what you said. */
    suspend fun reply(said: Msg, world: World): Reply

    /** The next question before planning, following from [Job.answers]. Null when there is enough to plan. */
    suspend fun nextQuestion(job: Job, world: World): Question?

    /** What to call a new project, from what you said so far. Null when that says too little. */
    suspend fun name(job: Job, world: World): String?

    /** Your exact words in, a plan out. */
    suspend fun plan(job: Job, world: World): Plan

    /** Does one step and says how it goes. */
    fun work(step: Step, job: Job, world: World): Flow<Work>
}

data class Question(val text: String, val chips: List<String> = emptyList(), val aim: String = "")

data class Reply(val text: String, val chips: List<String> = emptyList(), val does: Does = Does.Nothing, /** Small talk or a joke. */ val light: Boolean = false, val searched: String? = null, val pages: List<WebPage> = emptyList(), /** How long it took and who did what, while two voices are being compared. */ val took: String? = null, /** What you two settled on, when your own words are only “make it”. */ val idea: String? = null, /** What Sema did to get here. */ val did: List<Did> = emptyList(), /** Where it came from, set by code. */ val from: String? = null, /** The notes it made on the way. */ val study: com.emilioeh.semachorus.talk.Study? = null)

/** What should happen besides the words. The Director does it, so the AI can't do anything that is not listed here. */
sealed interface Does {
    data object Nothing : Does
    /** Work was asked for, but not where. */
    data object AskWhere : Does
    data class Start(val projectId: String) : Does
    data object StartNewProject : Does
    /** It might be an idea for an app, or just talk. Starting something you didn't ask for is worse than one short question. */
    data object AskBuild : Does
    /** Sema has to look something up, and may do that only after you said so once. */
    data object AskOnline : Does
    /** Writes something down in your words: with the project you are in, or with what Sema knows about you. */
    data class Remember(val what: String) : Does
    /** You said which town the weather is for, so Sema only has to ask once. */
    data class KnowTown(val town: String) : Does
    /** You said yes to an idea that Sema gave. */
    data class StartIdea(val idea: String) : Does
    data class Pause(val on: Boolean) : Does
    /** What was said answers the last question in the chat, or the question on the screen. */
    data object TakeAsAnswer : Does
    /** Answers "Where should this go?". Null is a new project. */
    data class Where(val projectId: String?) : Does
    /** Picks one of the choices on the screen, by its exact name. */
    data class Choose(val label: String) : Does
    /** You had enough of the questions. The plan gets written with what there is. */
    data object JustBuild : Does
    /** Answers a question from a little further up. You had talked about something else in between. */
    data class Answers(val question: Int) : Does
    /** "Never mind." The questions end, and a project that was only a question goes away. */
    data object Drop : Does
    /** You said something that matters more than the work, so nothing under the answer pulls you back to it. */
    data object Listen : Does
    /** Sema picked a name, and you have a better one. */
    data class Rename(val projectId: String, val name: String) : Does
    data class AskAboutLight(val itemId: Int) : Does
}

/** The replies that are always the same, whoever answers. */
object Fixed {
    val paused = Reply("Paused. Say “continue” when you want me to go on.", does = Does.Pause(true))
    val goingOn = Reply("Carrying on.", does = Does.Pause(false))
    private val callIt = Regex("^(no[, ]+|actually[, ]+|ok[, ]+|please |can you |let's |lets )*(call|name|rename) (it|this|that|the app|the project)( to)?:? (?!a (day|night)\\b|quits\\b)[\"“']?(.{2,40}?)[\"”']?( instead| please)*[.! ]*$", RegexOption.IGNORE_CASE)
    /** "Call it Trip Stuff" is about the project you were just talking about. */
    fun rename(said: Msg, world: World): Reply? {
        val name = callIt.matchEntire(said.text.trim().replace('’', '\''))?.groupValues?.get(6)?.trim() ?: return null
        val id = said.projectId ?: world.chat.lastOrNull { it.id < said.id && !it.mine }?.projectId ?: return null
        return Reply("Done. It's $name now.", does = Does.Rename(id, name.replaceFirstChar { it.uppercase() }))
    }
    const val JUST_BUILD = "Just build it"
    private val enough = Regex("^(ok(ay)?[, ]+|please |no[, ]+|just |nah[, ]+)*(just )?(build it|make it|start( building)?|go( ahead)?|do it|skip( (it|this|that|the questions?))?|(no more|enough|stop with the|stop) questions?|that's (enough|it|all)|surprise me)( now| already| please| then| for me)*[.! ]*$", RegexOption.IGNORE_CASE)
    fun justBuild(text: String) = enough.matches(text.trim().replace('’', '\''))
    private val drop = Regex("^(ok(ay)?[, ]+|oh[, ]+|actually[, ]+|um+[, ]+|no[, ]+|nah[, ]+|sorry[, ]+|lol[, ]+|ugh[, ]+|just |please |let'?s |you can )*(never ?mind( (it|that|this|the app))?|nvm|nevermind|forget (it|about (it|that|this|the app)|that|this|the app)|cancel( (it|that|this|the app))?|drop (it|that|this)|scrap (it|that|this)|stop( it| that| asking( me)?( questions)?)?|i (don'?t|do not) (want|need) (it|that|this|an app|the app|one|to)( anymore| any more| right now| after all| build anything)?|i changed my mind|not (doing|building|making) (it|that|this))([, ]+(thanks|sorry|then|for now|please|sema))*[.! ]*$", RegexOption.IGNORE_CASE)
    /** Ends the questions about an app. */
    fun drops(text: String) = drop.matches(text.trim().replace('’', '\''))
    const val NOT_YET = "Not yet"
    const val BUILD_IT = "Build it"; const val JUST_TALKING = "Just talking"
    val askBuild = Reply("Want me to build that, or are we just talking?", listOf(BUILD_IT, JUST_TALKING), Does.AskBuild)
    private val yes = Regex("^(ok(ay)?|yes|yeah|yep|yup|sure|please|build (it|that)|do it|go( ahead| for it)?|let's (build|do|make) (it|that))([, ]+(please|build (it|that)|do it|go ahead))*$", RegexOption.IGNORE_CASE)
    private val no = Regex("^(no+|nah|nope|not (now|really|yet)|just (talking|chatting|kidding|thinking)|never ?mind|nvm|forget it)([, ]+(just (talking|chatting|kidding|thinking)|thanks|not now|never ?mind))*$", RegexOption.IGNORE_CASE)
    /** Yes, no, or null when you said something else. */
    fun yesOrNo(text: String) = text.trim().replace('’', '\'').trimEnd('.', '!', ' ').let { if (yes.matches(it)) true else if (no.matches(it)) false else null }
    fun askWhere(world: World) = Reply("Where should this go?", world.projects.take(3).map { it.name } + "New project", Does.AskWhere)

    /** The first words in a new project are always the idea for it. */
    fun firstWords(said: Msg, world: World) = said.projectId?.takeIf { world.jobsOf(it).isEmpty() && world.project(it)?.repo == null }?.let { Reply("", does = Does.Start(it)) }
}

data class Plan(
    val title: String,
    val steps: List<Step>,
    val doc: PlanDoc,
    val workspaceId: String? = null,
    val baseSha: String? = null,
    val branch: String? = null,
    val notes: List<Pair<String, String>> = emptyList(),
)

sealed interface Work {
    data class Line(val text: String) : Work
    data class Note(val who: String, val text: String, val problem: Boolean = false) : Work
    data class Asks(val title: String, val sub: String, val body: String, val options: List<Option>) : Work
    /** Bad news, explained: what broke, how that works underneath in everyday words, and what to try next. */
    data class Stuck(val title: String, val broke: String, val why: String, val next: String) : Work
    data class Built(
        val sub: String,
        val findings: List<Finding>,
        val fix: String?,
        val diff: String = "",
        val webPreviewPath: String? = null,
        val prUrl: String? = null,
        val realBuild: Boolean = false,
        val branch: String? = null,
        val baseSha: String? = null,
        val headSha: String? = null,
        val prNumber: Int? = null,
        val workspaceId: String? = null,
        /** Pictures of the app before and after, by their path on this phone. */
        val pictures: List<String> = emptyList(),
        /** Where the finished build can be downloaded. */
        val install: String? = null,
    ) : Work
    data object Done : Work
}
