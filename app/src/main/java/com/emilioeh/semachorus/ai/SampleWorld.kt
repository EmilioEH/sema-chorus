package com.emilioeh.semachorus.ai

import com.emilioeh.semachorus.*
import com.emilioeh.semachorus.StepState.*

/** The sample projects the app opens with. */
object SampleWorld {
    val repos = listOf("Workout Log" to "Counts sets and rest time", "Budget Pulse" to "Bills and what's left this month", "Trail Notes" to "Walks, with photos and distance")

    val names = repos.map { it.first }.toSet()
    val ids = setOf("habit", "recipe", "chorus")

    fun make(now: Long): World {
        val h = 3_600_000L
        fun done(id: Int, short: String, title: String, who: Hat = Hat.BUILDER, vararg log: String) = Step(id, short, title, who, id, DONE, log.toList())
        return World(
            projects = listOf(
                Project("habit", "Habit App", "Daily habits and streaks", lastBuild = 4, notes = listOf(
                    Note(1, "You", "Check the cover screen and the open screen before every build."),
                    Note(2, "Sema", "Lists stay plain, with thin lines between rows."),
                    Note(3, "Sema", "Streak bars are too dark in dim light.", problem = true),
                )),
                Project("recipe", "Recipe Box", "Recipes you can cook from", lastBuild = 2, notes = listOf(
                    Note(4, "Sema", "The large icon leaves more room under the name."),
                )),
                Project("chorus", "Sema Chorus", "This app", notes = listOf(
                    Note(5, "You", "Icon colors only show status."),
                    Note(6, "You", "Say things straight. No jokes."),
                )),
            ),
            jobs = listOf(
                Job(10, "habit", "Dark mode", "Add a dark mode to the habit app.", listOf("Both"), Phase.REVIEW, listOf(
                    done(1, "Plan", "Write the plan", Hat.PLANNER),
                    done(2, "Colors", "Add the dark colors", Hat.BUILDER, "Added 12 colors", "Every screen uses them"),
                    done(3, "Top bar", "Fit the top bar on the cover screen", Hat.BUILDER, "Filters now fit on one row"),
                    done(4, "Build", "Make a build you can try", Hat.BUILDER, "Build 0.4 opens"),
                ), look = Look.HABIT_CHART),
                Job(11, "habit", "Simpler settings", "The settings feel like too many taps. Clean them up.", emptyList(), Phase.WORKING, listOf(
                    done(1, "Plan", "Write the plan", Hat.PLANNER),
                    Step(2, "Settings", "Put the switches where they belong", Hat.BUILDER, 2, WAITING, listOf("Found 4 switches in 3 tabs")),
                    Step(3, "Build", "Make a build you can try", Hat.BUILDER, 3),
                ), look = Look.HABIT_SETTINGS),
                Job(12, "recipe", "Icon size", "The recipe icons are hard to tap.", emptyList(), Phase.WORKING, listOf(
                    done(1, "Plan", "Write the plan", Hat.PLANNER),
                    done(2, "Drafts", "Draw 2 sizes", Hat.BUILDER, "Drew small and large"),
                    Step(3, "Icons", "Use the size you pick", Hat.BUILDER, 3, WAITING),
                    Step(4, "Build", "Make a build you can try", Hat.BUILDER, 4),
                ), look = Look.RECIPE_ICONS),
                Job(13, "chorus", "First test app", "Build the first test app with one full loop.", emptyList(), Phase.PLAN_READY, listOf(
                    done(1, "Plan", "Write the plan", Hat.PLANNER),
                    Step(2, "Start", "Set up the project", Hat.BUILDER, 2),
                    Step(3, "Engine", "Put the AI engine in", Hat.BUILDER, 3),
                    Step(4, "Screens", "Check that the screens open", Hat.CHECKER, 3),
                    Step(5, "Check", "Run one job from start to end", Hat.CHECKER, 4),
                    Step(6, "Build", "Make a build you can try", Hat.BUILDER, 5),
                ), PlanDoc(
                    listOf("An app that opens on your Fold", "One job from your words to a build", "Keep it or fix it at the end"),
                    listOf("Overnight work", "More than one job at a time"),
                    "The model that writes code and the one that talks don't fit in memory together. They take turns, so replies can wait for a step to end.",
                ), team = true),
                Job(14, "habit", "Save streaks on the phone", "Keep my streaks when I close the app.", emptyList(), Phase.DONE, listOf(
                    done(1, "Plan", "Write the plan", Hat.PLANNER), done(2, "Save", "Save streaks on the phone"), done(3, "Build", "Make a build you can try"),
                ), look = Look.HABIT_CHART),
            ),
            items = listOf(
                Item(20, "habit", 10, Kind.BUILD, "Dark mode is ready to try", "I found 1 problem.",
                    findings = listOf(Finding("Streak bars are hard to see in dim light", true), Finding("Filters now fit on one row")), fix = "Fix the bars", build = 4, stepId = 4, at = now - h),
                Item(21, "habit", 11, Kind.QUESTION, "Merge 3 settings tabs into 1?", "They hold 4 switches.",
                    "Your settings are split over 3 tabs, but there are only 4 switches. On one screen you save 2 taps. Keep the tabs if you plan to add more.",
                    listOf(Option("Merge into one", "Saves 2 taps. All 4 switches fit."), Option("Keep 3 tabs", "Leaves room to add more later.")), stepId = 2, at = now - 2 * h),
                Item(22, "recipe", 12, Kind.PICK, "Pick an icon size", "2 versions to compare.",
                    "Large is easier to tap and leaves room under the name. Small fits one more recipe on the cover screen.",
                    listOf(Option("Small", "5 recipes on the cover screen"), Option("Large", "4 recipes, easier to tap")), stepId = 3, at = now - 3 * h),
                Item(23, "chorus", 13, Kind.PLAN, "Plan ready: First test app", "6 steps.", at = now - 4 * h),
                Item(24, "habit", 14, Kind.BUILD, "Save streaks on the phone is ready to try", "I found no problems.", findings = listOf(Finding("Streaks stay after a restart", good = true)), build = 3, tried = true, outcome = "You kept it", at = now - 6 * h),
                Item(25, "habit", 14, Kind.QUESTION, "How long should streaks be kept?", "Longer uses a little more space.", "A year of streaks takes less space than one photo.",
                    listOf(Option("Forever", "Takes very little space."), Option("One year", "Older ones are removed.")), stepId = 2, outcome = "You chose: Forever", at = now - 26 * h),
            ),
            chat = listOf(
                Msg(30, true, "Add a dark mode to the habit app.", now - 25 * h, "habit"),
                Msg(31, false, "Got it. The plan has 4 steps, and I started on the colors.", now - 25 * h + 60_000, "habit", seen = true),
                Msg(32, false, "Dark mode is ready to try. Look at the streak chart first.", now - h, "habit", opens = 20, seen = true),
                Msg(33, true, "The recipe icons are hard to tap.", now - 4 * h, "recipe"),
                Msg(34, false, "I drew 2 sizes. Pick one and I'll use it everywhere.", now - 3 * h, "recipe", opens = 22, seen = true),
            ).sortedBy { it.at },
            welcomed = true,
        )
    }
}
