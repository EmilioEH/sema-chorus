package com.emilioeh.semachorus.ai

import com.emilioeh.semachorus.*
import com.emilioeh.semachorus.talk.Interview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/** Stands in for the AI with written-in-advance answers. Nothing here thinks. */
class SampleBrain(private val pace: Long = 1) : Brain {
    private suspend fun wait(ms: Long) = delay(ms * pace)

    private val status = Regex("^(status|progress|how('s| is| are| far)|what('s| is) (going|happening|left|running|next)|are you done|is it (done|ready))\\b", RegexOption.IGNORE_CASE)
    private val pause = Regex("^(please )?(pause|stop|hold on|wait)\\b", RegexOption.IGNORE_CASE)
    private val resume = Regex("^(please )?(resume|continue|go on|carry on|keep going)\\b", RegexOption.IGNORE_CASE)
    private val thanks = Regex("^(hi|hey|hello|thanks|thank you|ok|okay|great|cool|nice|good)( sema| there)?[.! ]*$", RegexOption.IGNORE_CASE)
    private val request = Regex("^(can|could|would|will) you\\b", RegexOption.IGNORE_CASE)
    private val newApp = Regex("\\b(new (app|project)|(build|make|create|start) (me )?(an? )?([a-z]+ ){0,3}(app|tracker|game|timer|website|site))\\b", RegexOption.IGNORE_CASE)

    private val known = setOf("A list", "A calendar", "One big button", "Cover screen", "Open screen", "Both")

    override suspend fun reply(said: Msg, world: World): Reply {
        wait(1100)
        val text = said.text.trim()
        val question = world.chat.firstOrNull { it.id == said.replyTo }
        val screen = world.item(said.aboutItem)?.takeIf { it.open }
        val fromChip = question != null && question.chips.any { it == text }

        Fixed.firstWords(said, world)?.let { return it }
        if (!fromChip) {
            if (status.containsMatchIn(text)) return Reply(world.report(said.projectId))
            if (pause.containsMatchIn(text)) return Fixed.paused
            if (resume.containsMatchIn(text)) return Fixed.goingOn
        }
        Fixed.rename(said, world)?.let { return it }
        if (question?.await == Await.CLARIFY && Fixed.justBuild(text)) return Reply("", does = Does.JustBuild)
        if (question?.await != null) return Reply("", does = Does.TakeAsAnswer)
        if (thanks.matches(text)) return Reply("Hey. What are we getting into?")

        val build = screen?.takeIf { it.kind == Kind.BUILD }
            ?: world.waitingItems(said.projectId).firstOrNull { it.kind == Kind.BUILD && said.projectId != null && Regex("bar|bright|chart|contrast", RegexOption.IGNORE_CASE).containsMatchIn(text) }
        if (build != null && world.job(build.jobId)?.look == Look.HABIT_CHART && build.fix != null && Regex("bright|bar|dark|dim|see", RegexOption.IGNORE_CASE).containsMatchIn(text))
            return Reply("Yes. Do you mostly check it outdoors, or in a dark room?", listOf("Outdoors", "Dark room", "Both"), Does.AskAboutLight(build.id))

        val asks = text.endsWith("?") && !request.containsMatchIn(text)
        if (asks) return Reply("I can't answer that yet. My replies are written in advance until you download the model I talk with, in Settings. You can ask how the work is going, or give me something to build.")
        if (screen != null) return Reply("", does = Does.TakeAsAnswer)

        val named = world.projects.firstOrNull { text.contains(it.name, ignoreCase = true) || text.contains(it.name.removeSuffix(" App") + " app", ignoreCase = true) }
        val home = named?.id ?: said.projectId
        return when {
            home != null -> Reply("", does = Does.Start(home))
            newApp.containsMatchIn(text) || world.projects.isEmpty() -> Reply("", does = Does.StartNewProject)
            else -> Fixed.askWhere(world)
        }
    }

    override suspend fun name(job: Job, world: World) = Interview.plainName(job)

    override suspend fun nextQuestion(job: Job, world: World): Question? {
        if (job.asked.isNotEmpty()) return null
        wait(500)
        return if (job.newProject) Question("What should you see first when you open it?", listOf("A list", "A calendar", "One big button"))
        else Question("Which screen matters most for this?", listOf("Cover screen", "Open screen", "Both"))
    }

    override suspend fun plan(job: Job, world: World): Plan {
        wait(4200)
        val name = world.project(job.projectId)?.name ?: "the app"
        var id = 1; var group = 1
        fun step(short: String, title: String, who: Hat, beside: Boolean = false) =
            Step(id++, short, title, who, if (beside) group else ++group)
        val steps = buildList {
            add(Step(id++, "Plan", "Write the plan", Hat.PLANNER, group, StepState.DONE))
            add(if (job.newProject) step("Start", "Set up the project", Hat.BUILDER) else step("Read", "Read the code it touches", Hat.BUILDER))
            add(step("Write", if (job.newProject) "Make the first screen" else "Write the change", Hat.BUILDER))
            if (job.team) add(step("Tests", "Write checks for it", Hat.CHECKER, beside = true))
            add(step("Check", "Check both screens", Hat.CHECKER))
            add(step("Build", "Make a build you can try", Hat.BUILDER))
        }
        val first = job.answers.firstOrNull()?.trimEnd('.')
        val get = buildList {
            if (job.newProject) add("A first version of $name that opens and works offline") else add("${job.title}, in $name")
            // A real question can have any answer, so it is repeated as it was said.
            if (first != null && first !in known) add("You said: $first")
            else if (first != null) add(if (job.newProject) "It opens on: ${first.replaceFirstChar { it.lowercase() }}" else "Made for " + if (first == "Both") "both screens" else "the ${first.replaceFirstChar { it.lowercase() }}")
            val asked = job.asked.size.coerceAtLeast(1)
            addAll(job.answers.drop(1).mapIndexed { i, it -> if (i + 1 < asked) "You said: $it" else "Your change: $it" })
            add("A build you can try before anything is kept")
        }
        return Plan(job.title, steps, PlanDoc(get, listOf("Changes to other screens", "Anything that needs an account"), "Long names may not fit on the cover screen. I'll check that before you get the build."))
    }

    override fun work(step: Step, job: Job, world: World): Flow<Work> = flow {
        val lines = when (step.short) {
            "Read" -> listOf("Found 3 files that matter", "Read the screen and its settings")
            "Start" -> listOf("Made the empty app", "Added a light and a dark look")
            "Tests" -> listOf("Wrote 4 checks", "2 of 4 pass so far")
            "Check" -> listOf("Cover screen: opened every part", "Open screen: opened every part")
            "Build" -> listOf("Putting the app together", "Opened it once to be sure it starts")
            "Fix" -> listOf("Found the cause", "Changed 1 file")
            "Settings" -> listOf("Moved the switches", "Checked that they still work")
            "Icons" -> listOf("Set the size on every recipe", "Checked rows with long names")
            "Engine" -> listOf("Added the engine", "Loaded a model once")
            "Screens" -> listOf("Inbox opens", "Project page opens")
            else -> listOf("Changed 2 files", "Reading it back")
        }
        wait(1500)
        if (world.trouble.stickNext) {
            emit(Work.Line("Tried twice, same error"))
            wait(1200)
            emit(Work.Stuck("Stuck on “${step.title}”", "This step broke twice in the same place.", "The app saves everything it has each time one thing changes, so two quick changes trip over each other, and the second one gets lost.", "Next I'd save only the thing that changed."))
            return@flow
        }
        emit(Work.Line(lines[0]))
        if (step.short == "Write" && !step.answered) {
            wait(2200)
            emit(
                if (job.newProject) Work.Asks("Keep your data only on this phone?", "You can change this later.", "I'm at the part that saves things. On the phone alone is simpler and private. A copy on GitHub survives a lost phone.",
                    listOf(Option("Only this phone", "Private. Gone if the phone is lost."), Option("Keep a copy too", "Safe if the phone is lost. Needs internet.")))
                else Work.Asks("Where should it open from?", "It fits in 2 places.", "This needs a way in. The main screen is one tap away but gets fuller. Settings stays tidy but hides it.",
                    listOf(Option("Main screen", "One tap. The screen gets fuller."), Option("Settings", "Tidy. Takes two taps.")))
            )
            return@flow
        }
        wait(2600)
        emit(Work.Line(lines[1]))
        wait(1700)
        if (step.short == "Build") emit(built(job)) else emit(Work.Done)
    }

    private fun built(job: Job): Work.Built = when {
        job.fixed -> Work.Built("The problem is fixed.", listOf(Finding(when (job.look) {
            Look.HABIT_CHART -> "The bars are brighter now"
            Look.LIST -> "Long names now fit"
            else -> "Your change is in"
        }, good = true), Finding("Nothing else changed", good = true)), null)
        job.look == Look.HABIT_CHART -> Work.Built("I found 1 problem.", listOf(Finding("Streak bars are hard to see in dim light", true), Finding("Filters now fit on one row")), "Fix the bars")
        job.look == Look.HABIT_SETTINGS -> Work.Built("I found no problems.", listOf(Finding("All 4 switches still work", good = true), Finding("Check that the names make sense to you")), null)
        job.look == Look.RECIPE_ICONS -> Work.Built("I found no problems.", listOf(Finding("Every recipe uses the size you picked", good = true), Finding("Long names still fit on one line", good = true)), null)
        else -> Work.Built("I found 1 problem.", listOf(Finding("Long names get cut off", true), Finding("It opens in under a second", good = true)), "Fix the names")
    }
}
