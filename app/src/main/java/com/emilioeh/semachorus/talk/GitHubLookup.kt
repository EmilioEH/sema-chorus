package com.emilioeh.semachorus.talk

import com.emilioeh.semachorus.*
import com.emilioeh.semachorus.work.GitHubClient
import java.io.IOException

/** Read-only summary of a GitHub repository's open pull requests and latest check run. */
fun interface GitHubStatus {
    suspend fun check(repo: String): String?
}

/** Reads pull requests and workflow runs from GitHub using the user's connected token. */
class LiveGitHubStatus(private val github: GitHubClient) : GitHubStatus {
    override suspend fun check(repo: String): String? {
        val parts = repo.trim().split('/')
        if (parts.size != 2 || parts.any { it.isBlank() }) return null
        val (owner, name) = parts
        val prs = try {
            github.openPullRequests(owner, name, limit = 10)
        } catch (_: IOException) {
            return null
        }
        var runsFailed = false
        val runs = try {
            github.recentRuns(owner, name, limit = 3)
        } catch (_: IOException) {
            runsFailed = true
            emptyList()
        }
        val prLine = when (prs.size) {
            0 -> "No open pull requests on $repo."
            1 -> {
                val pr = prs.first()
                "1 open pull request on $repo: #${pr.number} “${pr.label()}”."
            }
            else -> {
                val count = if (prs.size >= 10) "At least 10" else "${prs.size}"
                val latest = prs.first()
                "$count open pull requests on $repo, including #${latest.number} “${latest.label()}”."
            }
        }
        val runLine = when {
            runsFailed -> " Couldn't read recent GitHub checks."
            else -> runs.firstOrNull()?.let { r ->
                val state = when {
                    r.failed -> "failed"
                    r.status != "completed" -> "is still running"
                    r.conclusion == "success" -> "passed"
                    r.conclusion == "skipped" || r.conclusion == "neutral" -> "was ${r.conclusion}"
                    else -> "finished (${r.conclusion ?: r.status})"
                }
                val label = r.name.trim().ifBlank { "Check" }.take(80)
                " Latest check “$label” $state."
            } ?: " No recent GitHub checks."
        }
        return prLine + runLine
    }

    private fun com.emilioeh.semachorus.work.PullRequest.label() =
        title.trim().ifBlank { headRef.trim().ifBlank { "Untitled" } }.take(80)
}

/** Recognizes read-only questions about GitHub pull requests, checks, or workflows and picks the repo to inspect. */
object GitHubAsk {
    private val topic = Regex(
        "\\b(pull requests?|prs?|github actions?|actions runs?|workflows?|ci|github checks?|checks? on github|github status|status on github|repo status|repository status)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val directStatus = Regex(
        "\\b(check\\s+(my\\s+|the\\s+)?(github|repo|repository)\\b|(what('s| is)|how('s| is)|show|tell me)\\s+(my\\s+|the\\s+)?(github|repo|repository)\\s+status\\b|how('s| is)\\s+(my\\s+|the\\s+)?(github|repo|repository)(\\s+doing|\\s+looking)?\\b)",
        RegexOption.IGNORE_CASE,
    )
    private val writeOrder = Regex(
        "\\b(open|create|make|start|submit|send|file|merge|close|delete|fix|edit|update|change|add|write|build|remove|disable|enable|rerun|restart|trigger)\\s+(a|an|the|my|this|that|it|new)\\s+(pull requests?|prs?|workflows?|github actions?|ci)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val leadingOrder = Regex(
        "^((hey|ok|please|can you|could you|sema)[, ]+)*(fix|add|change|update|edit|write|make|build|create|merge|close|delete|remove|push|commit|rerun|restart|trigger)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val asksStatus = Regex(
        "(\\?|^((hey|ok|please|can you|could you|sema)[, ]+)*(check|show|list|tell me|what('s|s| is| are)|are there|is there|any|did|do|does|has|have|how('s|s| is| are)|status of)\\b|\\b(status|passing|passed|failing|failed|still running|green|red|open)\\b)",
        RegexOption.IGNORE_CASE,
    )

    const val NOT_CONNECTED = "GitHub isn't connected yet. Connect it in Settings, and I can check your pull requests and checks."
    const val NO_REPOS = "None of your projects is connected to a GitHub repo yet."
    const val OFFLINE = "I can't check GitHub right now because the phone is offline."
    const val FAILED = "I couldn't reach GitHub to check that right now."

    fun whichRepo(repos: List<String>) = "Which repo should I check: ${repos.take(5).joinToString(", ")}?"

    fun wants(text: String): Boolean {
        val clean = text.trim().replace('’', '\'')
        if (clean.isEmpty()) return false
        if (writeOrder.containsMatchIn(clean) || leadingOrder.containsMatchIn(clean)) return false
        if (directStatus.containsMatchIn(clean)) return true
        return topic.containsMatchIn(clean) && asksStatus.containsMatchIn(clean)
    }

    fun connected(world: World): List<Project> =
        world.projects.filter { !world.isSample(it.id) && !it.repo.isNullOrBlank() }

    fun repo(said: Msg, world: World): String? {
        val all = connected(world)
        if (all.isEmpty()) return null
        val text = said.text
        val named = all.filter { p ->
            val full = p.repo.orEmpty()
            val short = full.substringAfter('/')
            text.contains(full, ignoreCase = true) ||
                (p.name.length > 2 && text.contains(p.name, ignoreCase = true)) ||
                (short.length > 2 && Regex("\\b${Regex.escape(short)}\\b", RegexOption.IGNORE_CASE).containsMatchIn(text))
        }
        if (named.size == 1) return named.single().repo
        said.projectId?.let { id -> all.firstOrNull { it.id == id }?.repo?.let { return it } }
        return if (all.size == 1) all.single().repo else null
    }
}
