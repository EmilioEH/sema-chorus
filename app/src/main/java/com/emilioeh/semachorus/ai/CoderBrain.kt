package com.emilioeh.semachorus.ai

import com.emilioeh.semachorus.*
import com.emilioeh.semachorus.talk.Learn
import com.emilioeh.semachorus.talk.TalkFailed
import com.emilioeh.semachorus.talk.Talker
import com.emilioeh.semachorus.work.Action
import com.emilioeh.semachorus.work.ActionParser
import com.emilioeh.semachorus.work.GitHubClient
import com.emilioeh.semachorus.work.PageCheck
import com.emilioeh.semachorus.work.PageReport
import com.emilioeh.semachorus.work.Life
import com.emilioeh.semachorus.work.Workspace
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

/**
 * Real on-device planner, builder, and checker driven by the selected Qwen3.5 / Ornith model in `:talker`.
 * Only the sample projects that come with the app go to [fallback], which makes things up. Your own projects never do:
 * without a coding model there is no plan and no build, and [CantStart] says what is missing.
 */
class CoderBrain(
    private val talker: Talker,
    private val workspacesDir: File,
    private val github: GitHubClient,
    private val hasGitHubToken: () -> Boolean,
    private val defaultBranchOf: (String) -> String = { "main" },
    private val ready: () -> Boolean,
    private val fallback: Brain = SampleBrain(),
    private val ciPollIntervalMs: Long = 10_000L,
    private val ciMaxWaitMs: Long = 240_000L,
    private val onSpeed: (Double) -> Unit = {},
    /** Really opens the web app that was made. Null only in tests. */
    private val pageCheck: PageCheck? = null,
) : Brain by fallback {
    private val json = Json { ignoreUnknownKeys = true }
    fun isRealJob(job: Job, world: World): Boolean = world.project(job.projectId) != null && !world.isSample(job.projectId)

    private fun mustBeReady(project: Project) {
        if (!ready()) throw CantStart(Missing.CODER, "I can talk, but I can't build yet: the model that writes the code isn't on your phone. Open Settings and tap “Writes the code” to download it. I'll go on by myself once it's there.")
        if (project.repo != null && !hasGitHubToken()) throw CantStart(Missing.GITHUB, "${project.name} lives on GitHub, and I'm not connected to it. Connect GitHub in Settings, and I'll go on by myself.")
    }

    override suspend fun plan(job: Job, world: World): Plan {
        if (!isRealJob(job, world)) return fallback.plan(job, world)
        val project = world.project(job.projectId)!!
        mustBeReady(project)
        val wsId = job.workspaceId ?: "job-${job.id}"
        val ws = Workspace(File(workspacesDir, wsId))
        val connectedRepo = project.repo
        var baseSha = job.baseSha
        var branch = job.branch

        if (connectedRepo != null) {
            val owner = connectedRepo.substringBefore('/')
            val repo = connectedRepo.substringAfter('/')
            val defaultBranch = defaultBranchOf(connectedRepo)
            if (ws.list(limit = 1).isEmpty()) {
                baseSha = github.defaultBranchSha(owner, repo, defaultBranch)
                github.downloadTarball(owner, repo, baseSha, ws.workDir)
            } else if (baseSha == null) {
                baseSha = github.defaultBranchSha(owner, repo, defaultBranch)
            }
            if (branch == null) {
                branch = "chorus/job-${job.id}-${slug(job.title).take(24).ifBlank { "update" }}"
            }
        } else if (ws.list(limit = 1).isEmpty()) {
            // The version you kept is where a change starts.
            val kept = project.kept?.let { Workspace(File(workspacesDir, it)) }?.takeIf { it.list(limit = 1).isNotEmpty() }
            if (kept != null) ws.startFrom(kept.workDir) else ws.initWebStarter(project.name)
        }

        val explored = if (connectedRepo != null) explore(ws, job) else emptyList()
        val filesListing = ws.list(limit = 80).joinToString("\n").ifBlank { "(empty)" }
        val change = connectedRepo == null && project.kept != null
        val userBrief = if (connectedRepo == null) webBrief(job, project, ws, change, if (change) Workspace(File(workspacesDir, project.kept!!)).webRoot()?.let { web.shown(it) }.orEmpty() else "", if (change) emptyList() else Learn.forApp(world, listOf(job.title, job.ask).plus(job.answers).joinToString(" "))) else formatBrief(job, project, true, filesListing, explored)
        val system = if (connectedRepo != null) {
            "You are the planner for a coding agent editing an existing GitHub repository. Return JSON only, no markdown fences."
        } else {
            "You are the planner for a coding agent building a small static web app (HTML, CSS, JS, no external libraries or build step). Return JSON only, no markdown fences."
        }

        val notes = mutableListOf<Pair<String, String>>()
        val web1 = if (connectedRepo == null) ::planned else null // a small app's plan is cut off when it goes in circles
        val candidateA = timedSay(qwenChat(system, listOf("user" to userBrief)), most = 1100, heat = 0.25f, seed = job.id + 11, enough = web1)
        val chosenRaw = if (job.team) {
            val candidateB = timedSay(qwenChat(system, listOf("user" to userBrief)), most = 1100, heat = 0.45f, seed = job.id + 47)
            val pick = judgeBestOfTwo(
                "Two coding plans were written for the same user request.\nRequest: ${job.ask}\nWhich plan is clearer, safer, and more likely to produce working code?",
                candidateA,
                candidateB,
            )
            val winner = if (pick.first == 0) "A" else "B"
            notes += "Planner" to "Team mode compared 2 plans and picked plan $winner (avg score ${"%.2f".format(pick.second)})."
            if (pick.first == 0) candidateA else candidateB
        } else {
            candidateA
        }

        var parsed = parsePlanJson(chosenRaw, job, ws, connectedRepo != null, change)
        if (parsed == null) {
            val retry = timedSay(
                qwenChat(
                    system,
                    listOf(
                        "user" to userBrief,
                        "assistant" to stripThink(chosenRaw).take(1200),
                        "user" to "That was not valid JSON matching the required keys. Return ONLY a single valid JSON object with keys: title, youGet, notNow, watchFor, ${if (connectedRepo != null) "steps" else "screen, does, example"}.",
                    ),
                ),
                most = 1100,
                heat = 0.1f,
                seed = job.id + 99,
                enough = web1,
            )
            parsed = parsePlanJson(retry, job, ws, connectedRepo != null, change)
        }

        // "With the tip", said the request, and the plan left the tip calculation for later.
        if (connectedRepo == null && !change) parsed?.let { p -> leftOut(job, p) }?.let { left ->
            val again = timedSay(qwenChat(system, listOf("user" to userBrief, "assistant" to stripThink(chosenRaw).take(2500),
                "user" to "Your plan leaves out: ${left.joinToString("; ")}. The user's request says: “${job.ask}” Whatever they named there has to be in the plan: a box or button for it in “screen”, and what it does in “does”. Add nothing else. Write the whole JSON again, corrected.")), most = 1100, heat = 0.1f, seed = job.id + 71, enough = web1)
            parsePlanJson(again, job, ws, false, false)?.let { better -> if (leftOut(job, better).orEmpty().size < left.size) parsed = better }
        }

        // "Not now: the white tea button is missing", in the plan that adds the white tea button.
        if (connectedRepo == null && change) parsed?.let { p -> val asked = nouns(job.ask); val rest = p.doc.notNow.filter { n -> nouns(n).none { it in asked } }; if (rest.size < p.doc.notNow.size) parsed = p.copy(doc = p.doc.copy(notNow = rest.ifEmpty { listOf("Everything else stays as it is") })) }

        val finalPlan = parsed ?: if (connectedRepo != null) fallbackPlan(job, ws, true) else assemblePlan(job.title, web.steps(change, "what the request needs", job.ask, ""), PlanDoc(listOf(job.title), listOf("Anything you didn't ask for"), "Try it before you keep it."), ws, false)
        return finalPlan.copy(
            workspaceId = wsId,
            baseSha = baseSha,
            branch = branch,
            notes = notes,
        )
    }

    override fun work(step: Step, job: Job, world: World): Flow<Work> = flow {
        if (!isRealJob(job, world)) {
            fallback.work(step, job, world).collect { emit(it) }
            return@flow
        }
        if (world.trouble.stickNext) {
            emit(Work.Line("Stopped by test switch"))
            emit(
                Work.Stuck(
                    "Stuck on “${step.title}”",
                    "This step was stopped by the test switch in Settings.",
                    "No files were changed by this run.",
                    "Turn off the switch in Settings and try again.",
                ),
            )
            return@flow
        }
        val project = world.project(job.projectId) ?: run {
            emit(Work.Stuck("Missing project", "Could not find this project.", "It may have been removed.", "Go back to Projects and try again."))
            return@flow
        }
        mustBeReady(project)
        val wsId = job.workspaceId ?: "job-${job.id}"
        val ws = Workspace(File(workspacesDir, wsId))
        val connectedRepo = project.repo

        try {
            if (step.short == "Build") {
                runBuildStep(ws, wsId, step, job, world, project, connectedRepo)
            } else if (connectedRepo == null) {
                val shown = project.kept?.let { Workspace(File(workspacesDir, it)).webRoot() }?.let { web.shown(it) }.orEmpty()
                // Asked for the order that is there already, it turned the list around and needed eight minutes to turn it back.
                val order = Life.orderAsked(listOf(job.ask))?.takeIf { step.short == "Change" && job.ask.length < 60 && !Regex("\\b(and|also|but|plus)\\b", RegexOption.IGNORE_CASE).containsMatchIn(job.ask) }
                if (order != null && project.kept?.let { Workspace(File(workspacesDir, it)).webRoot() }?.let { runCatching { web.look(it) }.getOrNull() }?.let { it.order.size == 3 && Life.wrongOrder(listOf(job.ask), it) == null } == true) { emit(alreadyDoes(order)); return@flow }
                with(web) { edit(ws, step, job, project, change = project.kept != null || step.short.equals("Fix", ignoreCase = true), shown = shown) }
            } else {
                runEditStep(ws, step, job, project, connectedRepo != null)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: TalkFailed) {
            emit(
                Work.Stuck(
                    "Stuck on “${step.title}”",
                    e.message ?: "The coding model stopped responding.",
                    "Your previous files are still safe in the workspace.",
                    "Tap Try another way to restart this step.",
                ),
            )
        }
    }

    private var tries = 0
    private val web = WebCoder({ system, ask, most, heat, seed, begin, enough -> stripThink(timedSay(qwenChat(system, listOf("user" to ask)) + begin, most, heat, seed) { enough(begin + it) }).let { if (Regex("^\\s*<(write|edit|delete|done)\\b").containsMatchIn(it)) it else begin + it } }, ::applyAction, pageCheck)

    private suspend fun kotlinx.coroutines.flow.FlowCollector<Work>.runEditStep(
        ws: Workspace,
        step: Step,
        job: Job,
        project: Project,
        isRepo: Boolean,
    ) {
        val isFix = step.short.equals("Fix", ignoreCase = true)
        val allowed = if (isFix || step.ownedPaths.isEmpty()) null else step.ownedPaths.toSet()
        val envDesc = if (isRepo) {
            "Existing GitHub repository. Respect project conventions and make minimal, focused edits."
        } else {
            WEB_APP
        }
        val system = """
            You are a careful coding agent completing one step of a plan.
            $envDesc
            ${ActionParser.LOOKUP_HELP}
            ${ActionParser.EDIT_HELP}
            Keep text outside tags very brief.
        """.trimIndent()

        val initial = buildString {
            appendLine("Original user request (verbatim): ${job.ask}")
            if (job.answers.isNotEmpty()) appendLine("User answers: ${job.answers.joinToString(" | ")}")
            if (project.notes.isNotEmpty()) appendLine("Notes:\n" + project.notes.takeLast(6).joinToString("\n") { "- ${it.who}: ${it.text}" })
            appendLine("Step: ${step.title}")
            if (step.instructions.isNotBlank()) appendLine("What to do: ${step.instructions}")
            if (step.doneWhen.isNotEmpty()) appendLine("Done when:\n" + step.doneWhen.joinToString("\n") { "- $it" })
            appendLine("Files allowed: ${allowed?.joinToString(", ") ?: "any non-blocked workspace file"}")
            appendLine("Current files:\n${ws.list(limit = 80).joinToString("\n").ifBlank { "(empty)" }}")
            appendLine("Do this step now, then write <done/>.")
        }

        val turns = mutableListOf<Pair<String, String>>("user" to initial)
        var lastError: String? = null
        var repeatErrorCount = 0
        var changed = false
        var askedAgain = false
        // A new try has to be a different try.
        val seed = job.id + 1_000 * tries++

        for (turn in 1..10) {
            trimTurns(turns, maxChars = 26_000)
            val raw = timedSay(qwenChat(system, turns), most = 3500, heat = if (repeatErrorCount >= 2) 0.5f else 0.15f, seed = seed + turn * 17)
            val reply = stripThink(raw)
            val parsed = ActionParser.parse(reply)
            val feedback = mutableListOf<String>()
            var changedAny = false

            for (action in parsed.actions) {
                val msg = applyAction(ws, action, allowed)
                feedback += msg
                if (action is Action.Write || action is Action.Edit || action is Action.Delete) {
                    emit(Work.Line(msg.take(110)))
                    if (!msg.startsWith("ERROR:")) { changedAny = true; changed = true }
                } else {
                    emit(Work.Line(briefLookupLabel(action)))
                }
            }
            feedback += parsed.problems

            val syntaxErrors = if (changedAny) ws.staticSyntaxCheck() else emptyList()
            if (syntaxErrors.isNotEmpty()) {
                val errText = syntaxErrors.joinToString("; ")
                emit(Work.Line("Syntax check found ${syntaxErrors.size} issue(s)"))
                if (errText == lastError) repeatErrorCount++ else { lastError = errText; repeatErrorCount = 1 }
                if (job.team && repeatErrorCount >= 2) {
                    val ideaA = timedSay(
                        qwenChat(system, turns + ("assistant" to reply) + ("user" to "The same syntax error happened twice: $errText. In 3 lines, describe the root cause and fix.")),
                        most = 220, heat = 0.25f, seed = job.id + turn * 31,
                    )
                    val ideaB = timedSay(
                        qwenChat(system, turns + ("assistant" to reply) + ("user" to "The same syntax error happened twice: $errText. In 3 lines, propose an alternative fix.")),
                        most = 220, heat = 0.5f, seed = job.id + turn * 53,
                    )
                    val pick = judgeBestOfTwo("Syntax error: $errText\nWhich fix idea is more likely to solve it cleanly?", ideaA, ideaB)
                    val chosen = if (pick.first == 0) ideaA else ideaB
                    feedback += "Team judge selected fix idea: ${stripThink(chosen).take(400)}"
                    emit(Work.Note("Checker", "Team compared 2 fix ideas for syntax issue and chose idea ${if (pick.first == 0) "A" else "B"}."))
                }
                feedback += "Static syntax check errors (fix before <done/>):\n" + syntaxErrors.joinToString("\n")
            } else if (parsed.done && !changed && !askedAgain) {
                // Saying "done" is not doing it. A step can have nothing left to do, but it has to say so twice.
                askedAgain = true
                feedback += "No file was changed in this step yet. Make the change now. Only if an earlier step already did all of it, write <done/> again."
            } else if (parsed.done) {
                emit(Work.Line(if (changed) "Finished ${step.title}" else "Nothing was left to change here"))
                emit(Work.Done)
                return
            }

            if (feedback.isEmpty()) {
                feedback += "Use the file tags to inspect or edit files, or write <done/> when finished."
            }
            turns += "assistant" to reply.take(6_000)
            turns += "user" to feedback.joinToString("\n").take(6_000)
        }

        val leftover = ws.staticSyntaxCheck()
        if (!changed) {
            emit(
                Work.Stuck(
                    "Stuck on “${step.title}”",
                    "I tried 10 times and changed nothing.",
                    "The coding model kept reading and planning, and never got to writing. That mostly happens when a step is too big or too vague for it.",
                    "Try another way starts it over. A smaller ask, or one exact thing to change, helps more.",
                ),
            )
        } else if (leftover.isEmpty()) {
            emit(Work.Line("Stopped after 10 rounds. The files read fine, and the check comes next"))
            emit(Work.Done)
        } else {
            emit(
                Work.Stuck(
                    "Stuck on “${step.title}”",
                    leftover.first(),
                    "The edited files still have a syntax issue after 10 turns, so I stopped before building.",
                    "Try another way to fix the syntax error, or tell me what to adjust.",
                ),
            )
        }
    }

    private suspend fun kotlinx.coroutines.flow.FlowCollector<Work>.runBuildStep(
        ws: Workspace,
        wsId: String,
        step: Step,
        job: Job,
        world: World,
        project: Project,
        connectedRepo: String?,
    ) {
        emit(Work.Line("Checking edited files"))
        var syntax = ws.staticSyntaxCheck()
        if (syntax.isNotEmpty()) {
            emit(Work.Line("Fixing ${syntax.size} syntax issue(s)"))
            fixFromError(ws, job, "Fix these static syntax errors:\n" + syntax.joinToString("\n"))
            syntax = ws.staticSyntaxCheck()
            if (syntax.isNotEmpty()) {
                emit(
                    Work.Stuck(
                        "Build check failed",
                        syntax.first(),
                        "A file still has a syntax problem, so the build can't run cleanly yet.",
                        "Try another way, or point me to the file you want changed.",
                    ),
                )
                return
            }
        }

        val changes = ws.changes()
        if (changes.isEmpty()) {
            emit(
                Work.Stuck(
                    "There's nothing to build",
                    "The steps ended, and no file was changed.",
                    "A build is only the changed files put together, so there would be nothing new to try.",
                    "Try another way, or tell me which part should change.",
                ),
            )
            return
        }


        if (connectedRepo == null) {
            val webRoot = ws.webRoot()
            if (webRoot == null) {
                emit(Work.Stuck("There's no page to open", "The app has no index.html any more.", "That is the file a web app opens with, so without it there is nothing to show.", "Try another way, and I'll make it again."))
                return
            }
            val keptRoot = project.kept?.let { Workspace(File(workspacesDir, it)).webRoot() }
            val seen = with(web) { openAndFix(ws, job, project, keptRoot) }
            // A change that breaks what worked isn't a build. You keep the version you have.
            if (seen.brokeIt) {
                emit(Work.Stuck("I couldn't make this change without breaking the app", seen.missing.firstOrNull()?.substringBefore(" Bring ") ?: seen.report?.broken?.firstOrNull()?.let { WebCoder.plain(it) } ?: seen.report?.quiet?.firstOrNull()?.let { "Pressing “$it” does nothing anymore." } ?: "Something that worked before doesn't work now.",
                    "I tried to fix it 5 times. The version you kept is untouched and still works as before.", "Try another way starts this step over. A smaller change, one thing at a time, helps more."))
                return
            }
            // "Put the oldest ones at the top" of a list that has them there already.
            val order = Life.orderAsked(listOf(job.ask))
            if (keptRoot != null && order != null && ws.unifiedDiff().isBlank() && seen.before?.let { Life.wrongOrder(listOf(job.ask), it) == null && it.order.size == 3 } == true) {
                emit(alreadyDoes(order))
                return
            }
            val findings = findings(seen.report, seen.lost)
            val problemCount = findings.count { it.problem }
            val sub = if (problemCount == 0) "It opens and works as far as I can check." else "It opens, but I found ${if (problemCount == 1) "a problem" else "$problemCount problems"}."
            emit(
                Work.Built(
                    sub = sub,
                    findings = findings,
                    fix = if (problemCount > 0) "Fix it" else null,
                    diff = ws.unifiedDiff(),
                    webPreviewPath = webRoot.absolutePath,
                    realBuild = true,
                    workspaceId = wsId,
                ),
            )
            return
        }

        if (world.trouble.offline) {
            emit(
                Work.Stuck(
                    "Waiting for internet",
                    "There is no internet connection to push to GitHub.",
                    "Your changes are saved safely on this phone.",
                    "Reconnect to the internet and tap Try another way.",
                ),
            )
            return
        }

        val owner = connectedRepo.substringBefore('/')
        val repo = connectedRepo.substringAfter('/')
        val defaultBranch = defaultBranchOf(connectedRepo)
        val baseSha = job.baseSha ?: github.defaultBranchSha(owner, repo, defaultBranch)
        val treeBase = job.treeSha ?: baseSha
        val branch = job.branch ?: "chorus/job-${job.id}-${slug(job.title).take(24).ifBlank { "update" }}"
        // A fix comes after the build before it. Asking GitHub is right even when the last try broke off halfway.
        var headSha = github.pushBranch(owner, repo, branch, github.branchSha(owner, repo, branch) ?: treeBase, ws.changes(), job.title, treeBase)
        emit(Work.Line("Saved the change on GitHub, on a branch of its own"))
        val pr = github.ensurePullRequest(
            owner = owner,
            repo = repo,
            head = branch,
            base = defaultBranch,
            title = job.title,
            // Your own words stay on the phone. A public project shows this text to everyone.
            body = (job.plan?.youGet.orEmpty().ifEmpty { listOf(job.title) }).joinToString("\n") { "- $it" } + "\n\nMade with Sema Chorus.",
        )
        if (job.prNumber != pr.number) emit(Work.Note("Builder", "“${job.title}” is change #${pr.number} on GitHub, on the branch $branch."))
        emit(Work.Line("It's change #${pr.number}. Waiting for GitHub's checks"))

        var ciOutcome = pollCi(owner, repo, headSha)
        var fixRounds = 0
        while (ciOutcome is CiOutcome.Failed && fixRounds < 2) {
            fixRounds++
            emit(Work.Line("The check “${ciOutcome.name}” failed. Fixing it, try $fixRounds of 2"))
            val log = runCatching { github.failedJobLog(owner, repo, ciOutcome.runId) }.getOrDefault("")
            val errPrompt = "GitHub Actions check '${ciOutcome.name}' failed.\nLog tail:\n${log.take(4000)}\nFix the cause using the edit/write tags."
            val fixed = fixFromError(ws, job, errPrompt)
            if (!fixed || ws.staticSyntaxCheck().isNotEmpty()) break
            headSha = github.pushBranch(owner, repo, branch, headSha, ws.changes(), "${job.title} (fix $fixRounds)", treeBase)
            emit(Work.Line("Saved the fix. GitHub is checking it again"))
            ciOutcome = pollCi(owner, repo, headSha)
        }

        val findings = when (val c = ciOutcome) {
            is CiOutcome.Passed -> listOf(
                Finding("All of GitHub's checks passed (${c.summary})", good = true),
            )
            is CiOutcome.Failed -> listOf(
                Finding("The GitHub check “${c.name}” failed, and I couldn't fix it in ${fixRounds} ${if (fixRounds == 1) "try" else "tries"}", problem = true),
            )
            CiOutcome.NoChecks -> listOf(
                Finding("This project has no checks on GitHub, so nothing but me has looked at the change"),
            )
            CiOutcome.TimedOut -> listOf(
                Finding("GitHub's checks are still running. You can keep it once they pass"),
            )
        } + Finding("It isn't in your main version yet. That happens when you press Keep it")
        val problem = ciOutcome is CiOutcome.Failed
        // Many projects have an index.html that shows nothing until it is built. Then there is no page to try here.
        val page = ws.webRoot()?.takeIf { root -> pageCheck?.let { runCatching { it.check(root).broken.isEmpty() }.getOrDefault(false) } ?: false }
        emit(
            Work.Built(
                sub = if (problem) "Change #${pr.number} on GitHub has a failing check." else "It's change #${pr.number} on GitHub.",
                findings = findings,
                fix = if (problem) "Fix the check" else null,
                diff = ws.unifiedDiff(),
                webPreviewPath = page?.absolutePath,
                prUrl = pr.htmlUrl,
                realBuild = true,
                branch = branch,
                baseSha = baseSha,
                headSha = headSha,
                prNumber = pr.number,
                workspaceId = wsId,
            ),
        )
    }

    private sealed interface CiOutcome {
        data class Passed(val summary: String) : CiOutcome
        data class Failed(val name: String, val runId: Long) : CiOutcome
        data object NoChecks : CiOutcome
        data object TimedOut : CiOutcome
    }

    private suspend fun pollCi(owner: String, repo: String, headSha: String): CiOutcome {
        val deadline = System.currentTimeMillis() + ciMaxWaitMs
        var emptyPolls = 0
        while (true) {
            val runs = runCatching { github.latestRuns(owner, repo, headSha) }.getOrDefault(emptyList())
            if (runs.isEmpty()) {
                emptyPolls++
                if (emptyPolls >= 2) return CiOutcome.NoChecks
            } else {
                val failed = runs.firstOrNull { it.failed }
                if (failed != null) return CiOutcome.Failed(failed.name, failed.id)
                if (runs.all { it.status == "completed" }) {
                    return CiOutcome.Passed("${runs.size} passed")
                }
            }
            if (System.currentTimeMillis() >= deadline) return CiOutcome.TimedOut
            delay(ciPollIntervalMs)
        }
    }

    private suspend fun fixFromError(ws: Workspace, job: Job, errorPrompt: String): Boolean {
        val system = "Fix the reported error using minimal edits.\n${ActionParser.LOOKUP_HELP}\n${ActionParser.EDIT_HELP}"
        val turns = mutableListOf(
            "user" to "Request: ${job.ask}\nFiles:\n${ws.list(limit = 60).joinToString("\n")}\n\n$errorPrompt",
        )
        var changed = false
        for (i in 1..4) {
            trimTurns(turns, maxChars = 22_000)
            val reply = stripThink(timedSay(qwenChat(system, turns), most = 3000, heat = 0.1f, seed = job.id + 200 + i))
            val parsed = ActionParser.parse(reply)
            val notes = mutableListOf<String>()
            for (action in parsed.actions) {
                val res = applyAction(ws, action, allowed = null)
                notes += res
                if ((action is Action.Write || action is Action.Edit || action is Action.Delete) && !res.startsWith("ERROR:")) {
                    changed = true
                }
            }
            if (parsed.done || (changed && ws.staticSyntaxCheck().isEmpty())) break
            turns += "assistant" to reply.take(5_000)
            turns += "user" to notes.joinToString("\n").ifBlank { "Apply the fix and write <done/>." }.take(5_000)
        }
        return changed
    }

    /** Only what was really seen. Whether it looks right or does what you meant is not something code can tell. */
    private fun findings(report: PageReport?, lost: List<String> = emptyList()): List<Finding> {
        if (report == null) return listOf(Finding("I couldn't open it myself, so nothing is checked yet"))
        val presses = when (report.pressed) { 0 -> null; 1 -> "I pressed its button, and nothing broke"; else -> "I pressed ${if (report.pressed == 2 && report.buttons <= 2) "both" else if (report.pressed >= report.buttons) "all ${report.pressed}" else "${report.pressed}"} buttons, and nothing broke" }
        val wrong = report.broken.map { WebCoder.plain(it) }.distinct() + report.quiet.map { "Pressing “$it” does nothing that I can see" }
        val kept = report.moments.size >= 5 && "Test" in report.moments[2] && "Test" in report.moments[3]
        val gone = lost.map { Finding("The button “$it” isn't there anymore") }
        return if (wrong.isNotEmpty()) wrong.map { Finding(it.trimEnd('.'), problem = true) } + gone
        else gone + listOfNotNull(Finding("It opens without errors", good = true), presses?.let { Finding(it, good = true) }, if (kept) Finding("What you enter is still there after closing the app and the next day", good = true) else null, Finding("I can't tell if it looks right or does what you meant. That part is yours"))
    }

    private suspend fun explore(ws: Workspace, job: Job): List<String> {
        val system = "Explore the repository briefly to plan the request. Only use read-only lookup tags, then <done/>.\n${ActionParser.LOOKUP_HELP}"
        val turns = mutableListOf(
            "user" to "Request: ${job.ask}\nTop files:\n${ws.list(limit = 50).joinToString("\n")}",
        )
        val findings = mutableListOf<String>()
        for (i in 1..4) {
            val raw = runCatching { stripThink(timedSay(qwenChat(system, turns), most = 400, heat = 0.1f, seed = job.id + i)) }.getOrNull() ?: break
            val parsed = ActionParser.parse(raw)
            val lookups = parsed.actions.filter { it is Action.ListFiles || it is Action.Search || it is Action.Read }
            if (lookups.isEmpty() || parsed.done) break
            val results = lookups.take(4).map { applyAction(ws, it, allowed = null) }
            findings += results.map { it.take(1_200) }
            turns += "assistant" to raw.take(1_500)
            turns += "user" to results.joinToString("\n").take(5_000)
        }
        return findings
    }

    private fun applyAction(ws: Workspace, action: Action, allowed: Set<String>?): String = try {
        when (action) {
            is Action.ListFiles -> ws.list(action.path, limit = 80).joinToString("\n").ifBlank { "(empty)" }
            is Action.Search -> ws.search(action.query, action.path, limit = 30).joinToString("\n").ifBlank { "(no matches)" }
            is Action.Read -> ws.read(action.path, action.start, action.end)
            is Action.Write -> {
                ws.write(action.path, action.content, allowed)
                "Wrote ${action.path} (${action.content.lines().size} lines)"
            }
            is Action.Edit -> {
                ws.replace(action.path, action.find, action.replace, allowed)
                "Edited ${action.path}"
            }
            is Action.Delete -> {
                ws.delete(action.path, allowed)
                "Deleted ${action.path}"
            }
        }
    } catch (e: Exception) {
        "ERROR: ${e.message ?: "action failed"}"
    }

    /** Swap-debiased Jev Best-of-2 judge: scores (A,B) and (B,A) and picks the higher average. */
    private suspend fun judgeBestOfTwo(question: String, a: String, b: String): Pair<Int, Float> {
        val cleanA = stripThink(a).take(2_500)
        val cleanB = stripThink(b).take(2_500)
        val p1 = qwenChat("Answer with one letter: A or B.", listOf("user" to "$question\n\nA:\n$cleanA\n\nB:\n$cleanB\n\nAnswer A or B."))
        val p2 = qwenChat("Answer with one letter: A or B.", listOf("user" to "$question\n\nA:\n$cleanB\n\nB:\n$cleanA\n\nAnswer A or B."))
        val s1 = talker.choose(p1, "AB")
        val s2 = talker.choose(p2, "AB")
        val avgA = (s1.getOrElse(0) { 0.5f } + s2.getOrElse(1) { 0.5f }) / 2f
        val avgB = (s1.getOrElse(1) { 0.5f } + s2.getOrElse(0) { 0.5f }) / 2f
        return if (avgA >= avgB) 0 to avgA else 1 to avgB
    }

    private suspend fun timedSay(prompt: String, most: Int, heat: Float, seed: Int, enough: ((String) -> Boolean)? = null): String {
        val t0 = System.nanoTime()
        return (if (enough == null) talker.say(prompt, most = most, heat = heat, seed = seed) else talker.until(prompt, most, heat, seed, enough)).also {
            onSpeed((System.nanoTime() - t0) / 1e9)
        }
    }

    private fun formatBrief(job: Job, project: Project, isRepo: Boolean, files: String, explored: List<String>): String = buildString {
        appendLine("Project: ${project.name} (${project.about})")
        appendLine("Type: ${if (isRepo) "Connected GitHub repository" else "New offline static web app"}")
        appendLine("User request (verbatim): ${job.ask}")
        if (job.asked.isNotEmpty() || job.answers.isNotEmpty()) {
            appendLine("Q&A:")
            val count = maxOf(job.asked.size, job.answers.size)
            for (i in 0 until count) {
                val q = job.asked.getOrNull(i)
                val a = job.answers.getOrNull(i)
                if (q != null) appendLine("  Q: $q")
                if (a != null) appendLine("  A: $a")
            }
        }
        if (project.notes.isNotEmpty()) {
            appendLine("Notes:\n" + project.notes.takeLast(8).joinToString("\n") { "- ${it.who}: ${it.text}" })
        }
        appendLine("Workspace files:\n$files")
        if (explored.isNotEmpty()) {
            appendLine("Lookups:\n" + explored.joinToString("\n---\n").take(4_000))
        }
        appendLine(
            """
            Return ONLY JSON with this shape:
            {
              "title": "short title (3-6 words)",
              "youGet": ["plain bullet"],
              "notNow": ["left out bullet"],
              "watchFor": "one risk to watch for",
              "steps": [
                {
                  "short": "Write",
                  "title": "Describe the step",
                  "ownedPaths": ["index.html", "app.js"],
                  "instructions": "Exact work to do",
                  "doneWhen": ["Checkable item"]
                }
              ]
            }
            Use 1 to 3 coding steps. Do not include a Build step; the app appends Build automatically.
            """.trimIndent(),
        )
    }

    private fun alreadyDoes(order: Life.Order) = Work.Stuck("It already does that", "I entered three things into the app you kept, and it showed ${order.say}.", "So there was nothing to change, and I left it alone.", "If you see something else, tell me what is at the top and what should be.")

    /** What the plan puts off although the request names it, and it stands nowhere else in the plan. "History of past splits" is only about the splitting that the whole app is for. */
    private fun leftOut(job: Job, plan: Plan): List<String>? {
        val asked = nouns(job.ask); val has = nouns(plan.title + " " + job.title + " " + plan.doc.youGet.joinToString(" ") + " " + plan.steps.joinToString(" ") { it.instructions })
        return plan.doc.notNow.filter { n -> nouns(n).any { w -> w in asked && has.none { it.startsWith(w) || w.startsWith(it) } } }.ifEmpty { null }
    }
    private fun nouns(t: String) = Regex("\\p{L}{3,}").findAll(t.lowercase()).map { it.value.removeSuffix("s") }.filter { it !in plain }.toSet()
    private val plain = "want app that the with and for make build something tell show how when what which need from this thing one some any more only simple small".split(" ").toSet()

    private fun webBrief(job: Job, project: Project, ws: Workspace, change: Boolean, shown: String = "", learned: List<String> = emptyList()) = buildString {
        appendLine("The app: ${project.name}")
        appendLine("The user's request, word for word: ${job.ask}")
        job.asked.zip(job.answers).forEach { (q, a) -> appendLine("Asked: ${q.take(300)}\nAnswer: $a") }
        if (project.notes.size > 1) appendLine("Notes:\n" + project.notes.drop(1).takeLast(8).joinToString("\n") { "- ${it.text}" })
        if (change) appendLine("The app is there and works. These are its files:\n${WebCoder.files(ws)}\n$shown\nPlan the smallest change that does what the request says. Everything else stays as it is. Change only the part that the request names, and no other part to match it.")
        else appendLine("Plan the smallest app that does this well: one screen, few boxes, the result big. Everything the user named in the request has to be in it, word by word. Leave out only what they didn't ask for. The list is kept by itself after every change, so plan no Save button. For everything that can be added, write into “screen” both: a text box to type it, and an Add button right beside that box. Only a tap on Add adds it, never the typing. No pop-up asks for anything. Whatever can be deleted has its own small Delete button on it.")
        if (learned.isNotEmpty()) appendLine("What you read about making such an app good. Use what fits this one, and leave out the rest:\n" + learned.joinToString("\n") { "- $it" })
        WebCoder.knowHow((job.answers + job.ask).joinToString("\n")).forEach { appendLine(it) }
        appendLine("""
            Return ONLY JSON with this shape:
            {
              "title": "short title (2-5 words)",
              "youGet": ["what the user can do with it, in plain words, at most 5"],
              "screen": "${if (change) "what looks different on the page" else "what is on the page, from top to bottom: boxes with their labels, buttons with their words, where the result shows"}",
              "does": "${if (change) "exactly what to change, and in which file" else "what each button does, how the result is worked out, what is saved"}",
              "example": "one example of using it: what the user types or taps, and which part of the page answers. Don't work out any result.",
              "watchFor": "one thing to look at when trying it",
              "notNow": ["what is left out, at most 3"]
            }""".trimIndent())
    }

    private fun parsePlanJson(raw: String, job: Job, ws: Workspace, isRepo: Boolean, change: Boolean = false): Plan? {
        val obj = extractJson(raw) ?: return null
        val title = obj["title"]?.jsonPrimitive?.contentOrNull?.trim().takeUnless { it.isNullOrBlank() } ?: job.title
        val youGet = (obj["youGet"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull?.trim()?.takeIf(String::isNotEmpty) }.orEmpty().distinct().take(8)
            .ifEmpty { listOf(if (isRepo) "Focused changes for “$title” on a new branch" else "A working offline version of $title") }
        val notNow = (obj["notNow"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull?.trim()?.takeIf(String::isNotEmpty) }.orEmpty().distinct().take(5)
            .ifEmpty { listOf("Unrelated screens or features") }
        val watchFor = obj["watchFor"]?.jsonPrimitive?.contentOrNull?.trim().takeUnless { it.isNullOrBlank() }
            ?: "Check that everything fits neatly on both cover and inner screens."
        val rawSteps = (obj["steps"] as? JsonArray).orEmpty().mapNotNull { el ->
            val s = el as? JsonObject ?: return@mapNotNull null
            val stTitle = s["title"]?.jsonPrimitive?.contentOrNull?.trim().takeUnless { it.isNullOrBlank() } ?: return@mapNotNull null
            val stShort = s["short"]?.jsonPrimitive?.contentOrNull?.trim().takeUnless { it.isNullOrBlank() } ?: "Write"
            if (stShort.equals("Build", ignoreCase = true) || stShort.equals("Plan", ignoreCase = true)) return@mapNotNull null
            val owned = (s["ownedPaths"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull?.trim()?.takeIf(String::isNotEmpty) }
                ?.filterNot { Workspace.isBlocked(it) }.orEmpty()
            val instructions = s["instructions"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val doneWhen = (s["doneWhen"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull?.trim()?.takeIf(String::isNotEmpty) }.orEmpty()
            Step(
                id = 0,
                short = stShort.take(12),
                title = stTitle,
                who = Hat.BUILDER,
                group = 0,
                ownedPaths = owned,
                instructions = instructions,
                doneWhen = doneWhen,
            )
        }.take(4)

        if (!isRepo) {
            fun words(key: String) = when (val v = obj[key]) { is JsonArray -> v.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.joinToString("; "); is JsonPrimitive -> v.contentOrNull.orEmpty(); else -> v?.toString().orEmpty() }.trim().take(1_200)
            val does = words("does"); if (does.isEmpty()) return null
            return assemblePlan(title, web.steps(change, words("screen"), does, words("example")), PlanDoc(youGet, notNow, watchFor), ws, false)
        }
        if (rawSteps.isEmpty()) return null
        return assemblePlan(title, rawSteps, PlanDoc(youGet, notNow, watchFor), ws, isRepo)
    }

    private fun fallbackPlan(job: Job, ws: Workspace, isRepo: Boolean): Plan {
        val defaultPaths = if (isRepo) emptyList() else listOf("index.html", "style.css", "app.js")
        val step = Step(
            id = 0,
            short = "Write",
            title = if (isRepo) "Implement requested change" else "Build the app files",
            who = Hat.BUILDER,
            group = 0,
            ownedPaths = defaultPaths,
            instructions = job.ask,
            doneWhen = listOf("Requested behavior works cleanly", "Syntax checks pass"),
        )
        val doc = PlanDoc(
            youGet = listOf(job.title),
            notNow = listOf("Unrelated changes"),
            watchFor = "Try it before you keep it.",
        )
        return assemblePlan(job.title, listOf(step), doc, ws, isRepo)
    }

    private fun assemblePlan(title: String, workSteps: List<Step>, doc: PlanDoc, @Suppress("UNUSED_PARAMETER") ws: Workspace, isRepo: Boolean): Plan {
        var id = 1
        var group = 1
        val steps = buildList {
            add(Step(id++, "Plan", "Write the plan", Hat.PLANNER, group, StepState.DONE))
            workSteps.forEach { s -> add(s.copy(id = id++, group = ++group)) }
            add(
                Step(
                    id = id,
                    short = "Build",
                    title = if (isRepo) "Save it on GitHub and run its checks" else "Open it and press every button",
                    who = Hat.CHECKER,
                    group = ++group,
                ),
            )
        }
        return Plan(title, steps, doc)
    }

    private fun extractJson(raw: String): JsonObject? {
        val clean = stripThink(raw).replace(Regex("```(?:json)?", RegexOption.IGNORE_CASE), "").replace("```", "").trim()
        val start = clean.indexOf('{')
        val end = clean.lastIndexOf('}')
        if (start < 0) return null
        return (if (end <= start) null else runCatching { json.parseToJsonElement(clean.substring(start, end + 1)).jsonObject }.getOrNull()) ?: mend(clean.substring(start))?.let { runCatching { json.parseToJsonElement(it).jsonObject }.getOrNull() }
    }

    /** The plan is all there, or its list of what is left out goes on and on: "Split by who owes howsoeververver", ninety times, and no plan. */
    private fun planned(text: String): Boolean {
        val said = stripThink(text); if (said.trimEnd().endsWith("}") && extractJson(said) != null) return true
        val list = Regex("\"(notNow|youGet)\"\\s*:\\s*\\[([^\\]]*)$").find(said) ?: return false
        return Regex("\"[^\"]*\"\\s*,").findAll(list.groupValues[2]).count() >= if (list.groupValues[1] == "notNow") 5 else 8
    }

    /** What a cut-off answer holds up to its last complete value, closed properly. */
    internal fun mend(text: String): String? {
        val open = ArrayDeque<Char>(); var i = 0; var good = -1; var closers = ""; var value = false
        while (i < text.length) {
            when (val c = text[i]) {
                '"' -> {
                    var k = i + 1; while (k < text.length && text[k] != '"') k += if (text[k] == '\\') 2 else 1
                    if (k >= text.length) break
                    i = k; if (value || open.lastOrNull() == '[') { good = i; closers = open.reversed().joinToString("") { if (it == '{') "}" else "]" }; value = false }
                }
                '{', '[' -> { open.addLast(c); value = false }
                '}', ']' -> { open.removeLastOrNull() ?: return null; good = i; closers = open.reversed().joinToString("") { if (it == '{') "}" else "]" }; if (open.isEmpty()) break }
                ':' -> value = true
            }
            i++
        }
        return if (good < 0) null else text.substring(0, good + 1) + closers
    }

    private fun trimTurns(turns: MutableList<Pair<String, String>>, maxChars: Int) {
        while (turns.size > 4 && turns.sumOf { it.second.length } > maxChars) {
            turns.removeAt(1)
            turns.removeAt(1)
        }
    }

    private fun briefLookupLabel(action: Action): String = when (action) {
        is Action.ListFiles -> "Listing ${action.path.ifBlank { "files" }}"
        is Action.Search -> "Searching for “${action.query.take(30)}”"
        is Action.Read -> "Reading ${action.path}"
        else -> "Working"
    }

    private fun slug(text: String): String =
        text.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')

    companion object {
        const val WEB_APP = "Small web app: plain HTML, CSS and JS, opened from index.html. There is no internet and no build step, so load nothing from other sites. It runs on a phone, 380 px wide folded and 800 px unfolded: big touch targets, nothing wider than the screen. Keep what the user enters in localStorage, so it is still there next time."

        fun qwenChat(system: String, turns: List<Pair<String, String>>): String = buildString {
            if (system.isNotBlank()) append("<|im_start|>system\n").append(system.trim()).append("<|im_end|>\n")
            turns.forEach { (role, text) ->
                append("<|im_start|>").append(role).append('\n').append(text.trim()).append("<|im_end|>\n")
            }
            append("<|im_start|>assistant\n<think>\n\n</think>\n")
        }

        fun stripThink(text: String): String =
            text.replace(Regex("""<think>.*?</think>""", setOf(RegexOption.DOT_MATCHES_ALL)), "")
                .substringBefore("<|im_end|>")
                .trim()
    }
}

/** Something is missing that only you can add, so there is no plan or build. The words are for the chat. */
class CantStart(val missing: Missing, says: String) : Exception(says)
