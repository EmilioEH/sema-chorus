package com.emilioeh.semachorus.ai

import com.emilioeh.semachorus.*
import com.emilioeh.semachorus.talk.TalkFailed
import com.emilioeh.semachorus.talk.Talker
import com.emilioeh.semachorus.work.Action
import com.emilioeh.semachorus.work.ActionParser
import com.emilioeh.semachorus.work.GitHubClient
import com.emilioeh.semachorus.work.Workspace
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

/**
 * Real on-device planner, builder, and checker driven by the selected Qwen3.5 / Ornith model in `:talker`.
 * Falls back cleanly to [fallback] when no coding model is downloaded or when running built-in sample projects.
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
) : Brain by fallback {
    private val json = Json { ignoreUnknownKeys = true }
    private val sampleProjectIds = setOf("habit", "recipe", "chorus")
    private val sampleRepos = SampleWorld.repos.map { it.first }.toSet()

    fun isRealJob(job: Job, world: World): Boolean {
        if (!ready()) return false
        val project = world.project(job.projectId) ?: return false
        if (project.id !in sampleProjectIds) return true
        return project.repo != null && hasGitHubToken() && project.repo !in sampleRepos
    }

    override suspend fun plan(job: Job, world: World): Plan {
        if (!isRealJob(job, world)) return fallback.plan(job, world)
        val project = world.project(job.projectId) ?: return fallback.plan(job, world)
        val wsId = job.workspaceId ?: "job-${job.id}"
        val ws = Workspace(File(workspacesDir, wsId))
        val connectedRepo = project.repo?.takeIf { hasGitHubToken() && it !in sampleRepos }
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
            ws.initWebStarter(project.name)
        }

        val explored = if (connectedRepo != null) explore(ws, job) else emptyList()
        val filesListing = ws.list(limit = 80).joinToString("\n").ifBlank { "(empty)" }
        val userBrief = formatBrief(job, project, connectedRepo != null, filesListing, explored)
        val system = if (connectedRepo != null) {
            "You are the planner for a coding agent editing an existing GitHub repository. Return JSON only, no markdown fences."
        } else {
            "You are the planner for a coding agent building a small static web app (HTML, CSS, JS, no external libraries or build step). Return JSON only, no markdown fences."
        }

        val notes = mutableListOf<Pair<String, String>>()
        val candidateA = timedSay(qwenChat(system, listOf("user" to userBrief)), most = 1100, heat = 0.25f, seed = job.id + 11)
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

        var parsed = parsePlanJson(chosenRaw, job, ws, connectedRepo != null)
        if (parsed == null) {
            val retry = timedSay(
                qwenChat(
                    system,
                    listOf(
                        "user" to userBrief,
                        "assistant" to stripThink(chosenRaw).take(1200),
                        "user" to "That was not valid JSON matching the required keys. Return ONLY a single valid JSON object with keys: title, youGet, notNow, watchFor, steps.",
                    ),
                ),
                most = 1100,
                heat = 0.1f,
                seed = job.id + 99,
            )
            parsed = parsePlanJson(retry, job, ws, connectedRepo != null)
        }

        val finalPlan = parsed ?: fallbackPlan(job, ws, connectedRepo != null)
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
        val wsId = job.workspaceId ?: "job-${job.id}"
        val ws = Workspace(File(workspacesDir, wsId))
        val connectedRepo = project.repo?.takeIf { hasGitHubToken() && it !in sampleRepos }

        try {
            if (step.short == "Build") {
                runBuildStep(ws, wsId, step, job, world, project, connectedRepo)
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
            "Small static web app (plain HTML, CSS, JS, opened from index.html, no internet, no build step)."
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

        for (turn in 1..10) {
            trimTurns(turns, maxChars = 26_000)
            val raw = timedSay(qwenChat(system, turns), most = 2000, heat = 0.15f, seed = job.id + turn * 17)
            val reply = stripThink(raw)
            val parsed = ActionParser.parse(reply)
            val feedback = mutableListOf<String>()
            var changedAny = false

            for (action in parsed.actions) {
                val msg = applyAction(ws, action, allowed)
                feedback += msg
                if (action is Action.Write || action is Action.Edit || action is Action.Delete) {
                    emit(Work.Line(msg.take(110)))
                    if (!msg.startsWith("ERROR:")) changedAny = true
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
            } else if (parsed.done) {
                emit(Work.Line("Finished ${step.title}"))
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
        if (leftover.isEmpty()) {
            emit(Work.Line("Reached step limit with clean syntax checks"))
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
        if (connectedRepo != null && changes.isEmpty()) {
            emit(
                Work.Stuck(
                    "No file changes found",
                    "The workspace has no edits to push to GitHub.",
                    "Without a changed file, there is nothing to put in a pull request.",
                    "Try another way, or clarify which part of the repo should change.",
                ),
            )
            return
        }

        val diff = ws.unifiedDiff()
        val webRoot = ws.webRoot()?.absolutePath

        if (connectedRepo == null) {
            emit(Work.Line("Reviewing the app against your request"))
            val findings = selfReviewFindings(ws, job, syntax)
            val problemCount = findings.count { it.problem }
            val sub = when {
                problemCount == 0 -> "Ready to try in live preview."
                problemCount == 1 -> "Ready to try. Found 1 issue."
                else -> "Ready to try. Found $problemCount issues."
            }
            emit(
                Work.Built(
                    sub = sub,
                    findings = findings,
                    fix = if (problemCount > 0) "Fix the issue" else null,
                    diff = diff,
                    webPreviewPath = webRoot,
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
        val branch = job.branch ?: "chorus/job-${job.id}-${slug(job.title).take(24).ifBlank { "update" }}"
        var headSha = github.pushBranch(owner, repo, branch, baseSha, ws.changes(), job.title)
        emit(Work.Line("Pushed branch $branch"))
        val pr = github.ensurePullRequest(
            owner = owner,
            repo = repo,
            head = branch,
            base = defaultBranch,
            title = job.title,
            body = "Requested in Sema Chorus:\n\n> ${job.ask}\n\nBranch: `$branch`",
            draft = true,
        )
        emit(Work.Note("Builder", "Opened PR #${pr.number} on branch $branch."))
        emit(Work.Line("Opened PR #${pr.number}; waiting for GitHub checks"))

        var ciOutcome = pollCi(owner, repo, headSha)
        var fixRounds = 0
        while (ciOutcome is CiOutcome.Failed && fixRounds < 2) {
            fixRounds++
            emit(Work.Line("GitHub check failed; trying auto-fix ($fixRounds/2)"))
            val log = runCatching { github.failedJobLog(owner, repo, ciOutcome.runId) }.getOrDefault("")
            val errPrompt = "GitHub Actions check '${ciOutcome.name}' failed.\nLog tail:\n${log.take(4000)}\nFix the cause using the edit/write tags."
            val fixed = fixFromError(ws, job, errPrompt)
            if (!fixed || ws.staticSyntaxCheck().isNotEmpty()) break
            headSha = github.pushBranch(owner, repo, branch, headSha, ws.changes(), "${job.title} (fix $fixRounds)")
            emit(Work.Line("Pushed fix $fixRounds; rechecking GitHub"))
            ciOutcome = pollCi(owner, repo, headSha)
        }

        val findings = when (val c = ciOutcome) {
            is CiOutcome.Passed -> listOf(
                Finding("All GitHub checks passed (${c.summary})", good = true),
                Finding("Ready in draft PR #${pr.number}"),
            )
            is CiOutcome.Failed -> listOf(
                Finding("GitHub check failed: ${c.name}", problem = true),
                Finding("Changes are saved in draft PR #${pr.number}"),
            )
            CiOutcome.NoChecks -> listOf(
                Finding("No automated GitHub checks ran for this branch"),
                Finding("Changes are saved in draft PR #${pr.number}"),
            )
            CiOutcome.TimedOut -> listOf(
                Finding("GitHub checks are still running on PR #${pr.number}"),
                Finding("Open the pull request to see live progress"),
            )
        }
        val problem = ciOutcome is CiOutcome.Failed
        emit(
            Work.Built(
                sub = if (problem) "Draft PR #${pr.number} has a failing check." else "Draft PR #${pr.number} is ready to review.",
                findings = findings,
                fix = if (problem) "Fix CI error" else null,
                diff = ws.unifiedDiff(),
                webPreviewPath = ws.webRoot()?.absolutePath,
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
                val failed = runs.firstOrNull { it.status == "completed" && it.conclusion != null && it.conclusion !in setOf("success", "skipped", "neutral") }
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
            val reply = stripThink(timedSay(qwenChat(system, turns), most = 1600, heat = 0.1f, seed = job.id + 200 + i))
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

    private suspend fun selfReviewFindings(ws: Workspace, job: Job, syntaxErrors: List<String>): List<Finding> {
        if (syntaxErrors.isNotEmpty()) {
            return syntaxErrors.map { Finding(it, problem = true) }
        }
        val diff = ws.unifiedDiff(maxChars = 8_000)
        val prompt = qwenChat(
            "You review a newly built static web app against the user's request. Return ONLY JSON: {\"findings\":[{\"text\":\"...\",\"problem\":false,\"good\":true}]}. Report at most 4 short, honest items.",
            listOf("user" to "Request: ${job.ask}\nAnswers: ${job.answers.joinToString(" | ")}\nFiles: ${ws.list(limit = 30).joinToString(", ")}\nDiff:\n$diff"),
        )
        val raw = runCatching { stripThink(timedSay(prompt, most = 450, heat = 0.1f, seed = job.id + 303)) }.getOrNull().orEmpty()
        val parsed = extractJson(raw)?.let { obj ->
            runCatching {
                (obj["findings"] as? JsonArray)?.mapNotNull { el ->
                    val o = el as? JsonObject ?: return@mapNotNull null
                    val text = o["text"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    if (text.isEmpty()) null else Finding(
                        text = text,
                        problem = o["problem"]?.jsonPrimitive?.booleanOrNull ?: false,
                        good = o["good"]?.jsonPrimitive?.booleanOrNull ?: false,
                    )
                }.orEmpty()
            }.getOrNull()
        }.orEmpty()
        if (parsed.isNotEmpty()) return parsed.take(4)
        return listOf(
            Finding("Files passed syntax and asset checks", good = true),
            Finding("Try the live preview to verify how it looks and behaves"),
        )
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

    private suspend fun timedSay(prompt: String, most: Int, heat: Float, seed: Int): String {
        val t0 = System.nanoTime()
        return talker.say(prompt, most = most, heat = heat, seed = seed).also {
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

    private fun parsePlanJson(raw: String, job: Job, ws: Workspace, isRepo: Boolean): Plan? {
        val obj = extractJson(raw) ?: return null
        val title = obj["title"]?.jsonPrimitive?.contentOrNull?.trim().takeUnless { it.isNullOrBlank() } ?: job.title
        val youGet = (obj["youGet"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull?.trim()?.takeIf(String::isNotEmpty) }.orEmpty()
            .ifEmpty { listOf(if (isRepo) "Focused changes for “$title” on a new branch" else "A working offline version of $title") }
        val notNow = (obj["notNow"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull?.trim()?.takeIf(String::isNotEmpty) }.orEmpty()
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
            watchFor = "Review the preview and diff before keeping it.",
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
                    title = if (isRepo) "Push branch and check CI" else "Check and build preview",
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
        if (start < 0 || end <= start) return null
        return runCatching { json.parseToJsonElement(clean.substring(start, end + 1)).jsonObject }.getOrNull()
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
