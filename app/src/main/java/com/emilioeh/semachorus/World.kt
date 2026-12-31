package com.emilioeh.semachorus

import kotlinx.serialization.Serializable

/** Everything the app knows. It is one plain value, so it can be saved, restored and tested whole. */
@Serializable
data class World(
    val projects: List<Project> = emptyList(),
    val jobs: List<Job> = emptyList(),
    val items: List<Item> = emptyList(),
    val chat: List<Msg> = emptyList(),
    val settings: Settings = Settings(),
    val trouble: Trouble = Trouble(),
    val nextId: Int = 100,
    val welcomed: Boolean = false,
    /** What you asked Sema to remember about you. You can read and remove every line in Settings. */
    val aboutYou: List<Note> = emptyList(),
    /** What Sema looked into for you, with its notes. */
    val studies: List<com.emilioeh.semachorus.talk.Study> = emptyList(),
    /** Other conversations. The one you are in is always [chat]. */
    val shelf: List<Talk> = emptyList(),
    /** What the conversation you are in is called, once there is more than one. */
    val called: String? = null,
)

/** A conversation that you aren't in right now. */
@Serializable
data class Talk(val id: Int, val name: String, val chat: List<Msg>, val at: Long = 0)

@Serializable
data class Project(
    val id: String,
    val name: String,
    val about: String,
    val notes: List<Note> = emptyList(),
    val repo: String? = null,
    /** The last build that was made: 4 means 0.4. */
    val lastBuild: Int = 0,
    /** Sema hasn't found a name yet, so [name] is only a stand-in. */
    val unnamed: Boolean = false,
    /** The folder with the version you kept last. The next job starts from those files. Only for apps that live on this phone. */
    val kept: String? = null,
)

@Serializable
data class Note(val id: Int, val who: String, val text: String, val problem: Boolean = false)

@Serializable
enum class Phase { ASKING, PLANNING, PLAN_READY, WORKING, REVIEW, DONE, DROPPED }

@Serializable
enum class Hat(val label: String) { PLANNER("Planner"), BUILDER("Builder"), CHECKER("Checker") }

@Serializable
enum class StepState { QUEUED, WORKING, WAITING, STUCK, DONE, SKIPPED }

/** Steps with the same [group] run side by side. With one agent, every step has its own group. */
@Serializable
data class Step(
    val id: Int,
    val short: String,
    val title: String,
    val who: Hat = Hat.BUILDER,
    val group: Int,
    val state: StepState = StepState.QUEUED,
    val log: List<String> = emptyList(),
    /** You answered the question this step stopped for. */
    val answered: Boolean = false,
    val ownedPaths: List<String> = emptyList(),
    val instructions: String = "",
    val doneWhen: List<String> = emptyList(),
)

/** What the made-up build looks like when you try it. */
@Serializable
enum class Look { HABIT_CHART, HABIT_SETTINGS, RECIPE_ICONS, LIST }

@Serializable
data class PlanDoc(val youGet: List<String>, val notNow: List<String>, val watchFor: String)

@Serializable
data class Job(
    val id: Int,
    val projectId: String,
    val title: String,
    /** Your exact words. The planner gets these, not a summary. */
    val ask: String,
    val answers: List<String> = emptyList(),
    val phase: Phase = Phase.ASKING,
    val steps: List<Step> = emptyList(),
    val plan: PlanDoc? = null,
    val team: Boolean = false,
    val paused: Boolean = false,
    /** Sema told you that this one waits for the phone, so it isn't said again. */
    val held: Boolean = false,
    val look: Look = Look.LIST,
    /** Set once you asked for a fix. The next build has it. */
    val fixing: Boolean = false,
    val fixed: Boolean = false,
    val newProject: Boolean = false,
    /** What Sema asked before the plan, word for word. The first answers belong to these, in the same order. */
    val asked: List<String> = emptyList(),
    /** What each of those questions was after. */
    val aims: List<String> = emptyList(),
    val branch: String? = null,
    val baseSha: String? = null,
    val headSha: String? = null,
    val prNumber: Int? = null,
    val prUrl: String? = null,
    val workspaceId: String? = null,
    /** A plan that another AI wrote for this, as it came: docs/bridge.md. Sema builds it and doesn't plan again. */
    val handed: String? = null,
    /** Which file on GitHub that was, and which version of it. */
    val handedAs: String? = null,
    /** On GitHub: the version these files started from, when that isn't [baseSha] any more. */
    val treeSha: String? = null,
    /** Something that is missing before this can go on. It goes on by itself once it's there. */
    val waitsFor: Missing? = null,
)

/** What Sema can do right now: write code (the coding model is on the phone), and reach GitHub. */
data class Able(val code: Boolean = false, val github: Boolean = false, val online: Boolean = false)

@Serializable
enum class Missing { CODER, GITHUB }

@Serializable
enum class Kind { BUILD, QUESTION, PICK, PLAN, STUCK }

@Serializable
data class Option(val label: String, val detail: String)

@Serializable
data class Finding(val text: String, val problem: Boolean = false, val good: Boolean = false)

/** Something in the Inbox. */
@Serializable
data class Item(
    val id: Int,
    val projectId: String,
    val jobId: Int,
    val kind: Kind,
    val title: String,
    val sub: String,
    val body: String = "",
    val options: List<Option> = emptyList(),
    val findings: List<Finding> = emptyList(),
    /** What the fix button says, when Sema found a problem. */
    val fix: String? = null,
    val build: Int = 0,
    val tried: Boolean = false,
    val stepId: Int? = null,
    val outcome: String? = null,
    val at: Long = 0,
    /** Bad news in three parts: what broke, how that works underneath, what to try next. */
    val broke: String = "",
    val why: String = "",
    val next: String = "",
    val diff: String = "",
    val webPreviewPath: String? = null,
    val prUrl: String? = null,
    val realBuild: Boolean = false,
    /** Pictures of the app before and after the change, by their path on this phone. */
    val pictures: List<String> = emptyList(),
    /** Where this build can be downloaded, to install it. */
    val install: String? = null,
    /** What [Project.kept] was before you kept this one, for when you reopen it. */
    val keptBefore: String? = null,
) {
    val open get() = outcome == null
}

@Serializable
enum class Await { WHERE, CLARIFY, LIGHT, BUILD, LOOKUP }

/** One line of the conversation. There is one conversation; a project shows its own part of it. */
@Serializable
data class Msg(
    val id: Int,
    val mine: Boolean,
    val text: String,
    val at: Long,
    val projectId: String? = null,
    /** Mine, and not answered yet. */
    val waiting: Boolean = false,
    /** The screen this was said on, or the question it answers. */
    val aboutItem: Int? = null,
    val replyTo: Int? = null,
    val chips: List<String> = emptyList(),
    val await: Await? = null,
    val awaitJob: Int? = null,
    val awaitItem: Int? = null,
    val said: String? = null,
    /** The open question, when this message says something else first. */
    val asks: String? = null,
    /** What the question is after, see Interview.Aim. */
    val aim: String? = null,
    val opens: Int? = null,
    /** Small talk or a joke, so what comes next is probably more of that. */
    val light: Boolean = false,
    /** The words that left the phone for this answer, and the pages it came from. */
    val searched: String? = null,
    val pages: List<WebPage> = emptyList(),
    /** How long this answer took, and who wrote and checked it. */
    val took: String? = null,
    /** What Sema did for this answer, in the order it happened. Only what really happened, see talk/Steps.kt. */
    val did: List<Did> = emptyList(),
    val seen: Boolean = false,
    /** Where the answer came from. Code sets it from what really happened, never the model. */
    val from: String? = null,
    /** The notes behind this answer, see [World.studies]. */
    val study: Int? = null,
    /** Your thumb: up, down, or none. It stays on this phone. */
    val good: Boolean? = null,
    /** What was off, when your thumb was down. */
    val off: String? = null,
    /** Mine, and an answer to this one message of Sema's, which I picked. */
    val quotes: Int? = null,
    /** Mine: how often you asked for another try, and what Sema had said the last time. */
    val tries: Int = 0,
    val again: String? = null,
)

/** The kinds of things Sema does for an answer. */
@Serializable
enum class What { WAKE, READ, SORT, NOTES, WORDS, SPLIT, SEARCH, PAGE, GITHUB, WEATHER, WRITE, CHECK, NEED, COMPARE, QUOTE, ASK }

/** One of them. */
@Serializable
data class Did(
    val what: What,
    /** What it was about: the words it searched for, the town, the repo. */
    val about: String? = null,
    /** How it went. */
    val end: String? = null,
    /** What the model wrote and Sema didn't say. The model's own words, never the app's. */
    val thought: String? = null,
    val pages: List<WebPage> = emptyList(),
    val ms: Long = 0,
)

/** What a project shows of the talking: its part of this conversation, and of the ones you left. */
fun World.chatOf(projectId: String?) = if (projectId == null) chat else if (shelf.isEmpty()) chat.filter { it.projectId == projectId } else (shelf.flatMap { it.chat } + chat).filter { it.projectId == projectId }.distinctBy { it.id }.sortedBy { it.id }

/** A page that Sema read for an answer. */
@Serializable
data class WebPage(val title: String, val address: String)

@Serializable
enum class Shade(val label: String) { DARK("Dark"), LIGHT("Light"), PHONE("Match phone") }

@Serializable
data class Settings(val theme: Shade = Shade.DARK, val team: Boolean = false, /** Whether Sema may look things up online. Null until it asked you. */ val online: Boolean? = null)

/** The real app reads these from the phone. Here you can switch them on to see the screens. */
@Serializable
data class Trouble(
    val hot: Boolean = false,
    val lowBattery: Boolean = false,
    val offline: Boolean = false,
    val stickNext: Boolean = false,
) {
    /** Nothing runs in a phone that is too hot. A low battery only stops the long work: talking costs little. */
    val stops get() = hot || lowBattery
}

/** One of the projects that come with the app, to look around in. Everything in them is made up. */
fun World.isSample(projectId: String?) = project(projectId)?.let { it.id in com.emilioeh.semachorus.ai.SampleWorld.ids || it.repo in com.emilioeh.semachorus.ai.SampleWorld.names } == true
/** No AI made this: it belongs to a sample, or to a version of this app that couldn't build yet. */
fun World.madeUp(job: Job) = isSample(job.projectId) || job.workspaceId == null && job.steps.isNotEmpty()
fun World.madeUp(item: Item) = isSample(item.projectId) || item.kind == Kind.BUILD && !item.realBuild
/** Two jobs can't change the same app on this phone at once, so the second starts from what you decide about the first. */
fun World.waitsBehind(job: Job): Job? = jobs.firstOrNull { it.id < job.id && it.projectId == job.projectId && it.live && it.workspaceId != null && it.branch == null }.takeIf { job.workspaceId == null }
/** The question about an app that still waits, while you talk about something else. After [WAITS] messages it is over. */
fun World.waitingQuestion(said: Msg? = null): Msg? = chat.lastOrNull { it.await == Await.CLARIFY && job(it.awaitJob)?.phase == Phase.ASKING }?.takeIf { q -> chat.count { it.mine && it.id > q.id && it.id != said?.id } <= WAITS }
const val WAITS = 8
/** The build that you can open as this project's app. */
fun World.keptBuild(project: Project): Item? = project.kept?.let { kept -> items.lastOrNull { i -> i.kind == Kind.BUILD && i.webPreviewPath != null && job(i.jobId)?.workspaceId == kept } }
/** Goes in front of what a sample project is doing. */
fun World.sampleWord(projectId: String) = if (isSample(projectId)) "Sample. " else ""
