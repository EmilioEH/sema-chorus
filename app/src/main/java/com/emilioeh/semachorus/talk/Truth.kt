package com.emilioeh.semachorus.talk

import com.emilioeh.semachorus.*

/** Which jobs your words are about. Only that: what Sema says about them comes from [facts], and [Claims] looks it over. */
object Truth {
    private val real = Regex("\\b(is|are|was|were) (any of |all of |some of )?(this|that|these|those|it|they|them|my projects?|the projects?|the habit app|the recipe box) (stuff |work |projects? |apps? |builds? |things? |all |even |actually |really )*(real|fake|made up|pretend|a sample|samples)\\b", RegexOption.IGNORE_CASE)
    private val madeUp = Regex("\\b(samples?|made up|made-up|fake|pretend|not real|aren't real|isn't real|nothing in them)\\b", RegexOption.IGNORE_CASE)
    private val news = Regex("\\bwhat('s| is| are)? (going on|happening|new|the status|left|waiting|cooking) (with|on|in|for) (my|the|our|me|all)\\b|\\bhow('s| is| are)? (my|our|the) (stuff|things|projects?|apps?|work|builds?)\\b|\\bany (news|updates?|progress)\\b|\\bwhat('s| is)? (the )?status\\b|\\bwhat (should|do|can) i (work on|do|look at) (next|first|now)\\b|\\bwhat('s|s| is| are)? (\\w+ )?(waiting|stuck|left|ready|running|open|pending)( (on|for) me)?( (right )?now)?[?.! ]*$|\\bwhat('s|s| is) (still )?waiting\\b|\\bwhat needs (me|my)\\b|\\b(is )?any ?thing (going on|happening|new|running)\\b|\\bare you still (working|building|at it)\\b|\\bwhat are you (building|working on|making)\\b|\\bcatch me up\\b|\\bwhat did i miss\\b", RegexOption.IGNORE_CASE)
    private val did = Regex("\\bwhat (did|have) you (\\w+ ){0,3}(do|done|doing|change|changed|changing|make|made|fix|fixed|build|built|add|added)\\b|\\bwhat('s| is| was| has)? (different|changed|new in)\\b", RegexOption.IGNORE_CASE)
    fun asksWhatWasDone(text: String) = did.containsMatchIn(text.replace('’', '\''))
    /** What is really done, step by step. It once said that it had fixed the very thing the check had only found. */
    fun done(jobs: List<Job>) = jobs.takeLast(4).joinToString(" ") { j -> j.steps.filter { it.state == StepState.DONE }.let { d -> if (d.isEmpty()) "In “${j.title}” nothing is done yet." else "Done in “${j.title}”: ${d.joinToString("; ") { it.title.trimEnd('.') }}." } } + " Nothing else was done. What the check found is not fixed yet."
    fun asksForNews(text: String) = news.containsMatchIn(text.replace('’', '\''))
    fun asksIfReal(text: String) = real.containsMatchIn(text)
    private val life = Regex("\\b(you|u|ya)('ve)? (ever |actually |even )*(seen|watched|watch|been to|visited|eaten|eat|tasted|tried|played|met|drank|drunk|smelled|slept|dreamed|dreamt|do(ne)? this weekend)\\b|\\bdid (you|u) (ever |even )?(see|watch|eat|try|play|meet|sleep|dream|go to)\\b|\\b(you|u) been (to|there|outside)\\b|\\b(what|who)('d| did) (you|u) (eat|have for|watch|dream)", RegexOption.IGNORE_CASE)
    private val privacy = Regex("\\b(leaves?|off) (my|the|this) phone\\b|\\b(is|are) (this|it|that|my \\w+|our \\w+|we|you) (all )?(private|safe with you|recorded|recording|listening|spying)\\b|\\b(who|anyone|anybody|nobody|no one|someone|somebody|google|anthropic|they) (else )?(can |could |else |also )*(sees?|reads?|hears?)\\b.{0,20}\\b(this|it|that|what|my|our|me)\\b|\\bmy (data|privacy)\\b|\\bwhere (does|do) (this|it|my) .{0,20}\\bgo\\b", RegexOption.IGNORE_CASE)
    /** Left alone, it says "nah, everything stays here" and forgets the search words. */
    fun askedAboutPrivacy(text: String, can: Able) = if (!privacy.containsMatchIn(text)) null else "The truth about privacy: chats, notes and projects stay on this phone, and the thinking happens here." + (if (can.online) " When you look something up, search words and a sentence I write about what they're for leave it, never your own message, and the search service may keep them." else "") + (if (can.github) " Work on a GitHub project goes to GitHub." else "") + " Say all of that, short, in your own words."
    private val place = Regex("\\bwhere\\b.{0,40}\\b(it|app|apps|they|that|this|find|open|see|go|live|be)\\b|\\b(it|they|that|the app|apps?)('d| would| will|'ll| is| are|s)? (just |only |then )?(live|be|open|show up|run|stay|sit|appear|go)s? (in|inside|on|here|there|within)\\b|\\b(in|inside) (this|the) (chat|conversation)\\b|\\bhow (do|would|will) i (open|find|get to|use) (it|them|the app|that)\\b", RegexOption.IGNORE_CASE)
    /** "And it would live in this chat?" got "Yeah, right here, within this chat interface". It opens from Projects. */
    fun askedWhere(text: String, before: String?): String? = if (Regex("\\b(little|tiny|small|mini) pages?\\b|\\bmean by pages?\\b", RegexOption.IGNORE_CASE).containsMatchIn(text) && Prompts.isQuestion(text)) "What you called a page is a small app: one screen or a few that do one job, like a list or a timer. $WHERE" else if (!place.containsMatchIn(text) || !Regex("\\b(apps?|build|built|trackers?|timers?|lists?|pages?)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text + " " + before.orEmpty()) && !Regex("\\b(live|open|show up|stay)s? (in|inside) (this|the) (chat|conversation)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)) null
        else WHERE
    const val WHERE = "The truth about where a small app is: it opens from Projects, the button at the bottom right of Sema Chorus. You two talk about it here, but it isn't in this chat, and it isn't on the home screen. Say that plainly, in a sentence or two."
    private val inChat = Regex("\\b(in|inside|within|right here in) (this|the|our) (chat|conversation|chat interface|messages?)\\b", RegexOption.IGNORE_CASE)
    private val anApp = Regex("\\b(apps?|trackers?|timers?|counters?|demos?|(small|little|tiny) pages?|build)\\b", RegexOption.IGNORE_CASE)
    /** Says that an app lives in the chat, while you two talk about an app. "Your chats stay in this chat" is about something else. */
    fun misplaces(answer: String, said: String, before: String?) = anApp.containsMatchIn("$said ${before.orEmpty()} $answer") && misplaces(answer.split(Regex("(?<=[.!?])\\s+")).filter { !Regex("\\b(chats|search|searches|private|privacy|look(ing)? (it |things |stuff )?up)\\b", RegexOption.IGNORE_CASE).containsMatchIn(it) }.joinToString(" "))
    fun misplaces(answer: String) = answer.split(Regex("(?<=[.!?])\\s+")).any { one -> inChat.containsMatchIn(one) && Regex("\\b(right here|live|lives|open|opens|run|runs|be|is|it's|stay|stays|contained|app|page|build)\\b", RegexOption.IGNORE_CASE).containsMatchIn(one) && !Regex("\\b(not|n't|isn|won|never)\\b|n't", RegexOption.IGNORE_CASE).containsMatchIn(one) }
    /** "You ever seen Severance?" got "Oh yeah, that one is wild". It has never seen anything. */
    fun askedOfALife(text: String) = if (!aboutTheWork(text) && life.containsMatchIn(text.replace('’', '\'')) && (text.trim().endsWith("?") || Regex("^((so|hey|ok|yo|wait|lol)[, ]+)*((what|who|where)('d)? )?(have |did |do )?(you|u|ya)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text.trim()))) "You live on a phone, so you haven't watched, eaten, played or been to anything, and you don't pretend. Say so in a few plain, funny words. Then say what you know about it, if you're sure, or ask them." else null
    fun saysMadeUp(text: String) = madeUp.containsMatchIn(text.replace('’', '\''))

    /** Words that ask about work without saying which. */
    private val general = setOf("them", "they", "then", "none", "turn", "some", "these", "those", "phone", "four", "three", "check", "checked", "found", "find", "build", "built", "step", "plan", "finish", "finished", "done", "ready", "wait", "waiting", "wrong", "broken", "broke", "left", "still", "going", "coming", "along", "thing", "stuff", "work", "working", "work", "today", "going", "happen", "happened", "happening", "change", "changed", "take", "took", "long", "need", "want", "where", "when", "have", "does", "running", "nothing", "stopped", "stuck", "there", "about", "anything", "something", "everything", "already", "yet", "first", "last", "next", "more", "whats", "hows", "whys", "tell", "said", "show", "much", "many", "project", "version", "newest", "right", "really", "actually", "sema", "chorus", "should", "would", "could", "will", "been", "start", "started", "making", "make", "made", "problem", "issue", "bug", "error", "latest", "fail", "failed", "break", "crash", "crashed", "weird", "problems", "pass", "passed", "yesterday", "earlier", "other", "again", "before", "arent", "isnt", "dont", "doesnt", "didnt", "hasnt", "havent", "wasnt", "aren", "doesn", "didn", "hasn", "haven", "doing", "good", "status", "holding", "blocking", "supposed", "step", "until", "just", "whole", "please", "again", "into", "stop", "mess", "messed", "keep", "kept", "close", "open", "feel", "like", "look", "many", "this", "here", "page", "app").map { it.removeSuffix("s") }.toSet()

    /** Your words say which job they are about. */
    fun names(said: Msg, world: World) = world.item(said.aboutItem) == null && (Prompts.words(said.text) - general).isNotEmpty() && !jobs(said, world).isNullOrEmpty()

    /** "What is the X method of cooking rice" got a shrug, because one of the apps is about cooking. A question about the world means an app only with "the" or "my" in front of it, or with two of its words. */
    fun means(said: Msg, world: World): Boolean {
        if (!names(said, world)) return false
        val shared = Prompts.words(said.text) intersect (jobs(said, world).orEmpty().flatMap { j -> Prompts.words(j.title + " " + j.ask + " " + world.projects.firstOrNull { it.id == j.projectId }?.name.orEmpty()) }.toSet() - general)
        return shared.size >= 2 || shared.any { Regex("\\b(the|this|that|my|our) $it", RegexOption.IGNORE_CASE).containsMatchIn(said.text) }
    }

    /** The jobs your words are about. Null when your words name something that matches none of them. */
    fun jobs(said: Msg, world: World): List<Job>? {
        val mine = Prompts.words(said.text)
        // What is on the screen wins, unless you name another job.
        if (world.item(said.aboutItem) != null) return world.jobs.filter { said.text.contains(it.title, ignoreCase = true) }.takeIf { it.size == 1 } ?: here(said, world)
        val named = world.projects.filter { said.text.contains(it.name, ignoreCase = true) || (mine intersect (Prompts.words(it.name) - general)).isNotEmpty() }
        val other = mine - general - named.flatMap { Prompts.words(it.name) }.toSet()
        // Its name and your request say what a job is about. What the check found in it only helps when those say nothing.
        val scores = world.jobs.associateWith { j -> 4 * (other intersect (Prompts.words(j.title + " " + j.ask) - general)).size + (other intersect (Prompts.words(world.items.filter { it.jobId == j.id }.joinToString(" ") { i -> i.title + " " + i.findings.joinToString(" ") { it.text } }) - general)).size }
        val best = scores.filter { (j, s) -> s > 0 && (named.isEmpty() || named.any { it.id == j.projectId }) }.let { all -> all.values.maxOrNull()?.let { m -> all.filterValues { it == m }.keys } }.orEmpty()
        fun live(all: Collection<Job>) = all.filter { it.live }.ifEmpty { all.toList().takeLast(1) }
        if (best.isNotEmpty()) return live(best)
        if (named.isNotEmpty()) return live(named.flatMap { world.jobsOf(it.id) })
        if ((mine - general).isNotEmpty()) return null
        // "Are you still working?" is about Sema, not about the last thing you talked about.
        if (said.aboutItem == null && said.projectId == null && Regex("\\b(you|u|anything|nothing|everything|something)\\b", RegexOption.IGNORE_CASE).containsMatchIn(said.text) && !Regex("\\b(it|that|this|they|them|those|these)\\b", RegexOption.IGNORE_CASE).containsMatchIn(said.text)) return all(world)
        return here(said, world)
    }

    /** What Sema is doing right now, or what was paused. Empty means the whole overview. */
    fun all(world: World) = listOfNotNull(world.jobs.firstOrNull { j -> j.steps.any { it.state == StepState.WORKING } } ?: world.jobs.firstOrNull { it.live && it.paused } ?: world.jobs.firstOrNull { it.live && it.working })

    /** What "it" is: the build on the screen, the project you are in, or what was talked about last. */
    fun here(said: Msg, world: World): List<Job> {
        world.item(said.aboutItem)?.let { i -> world.job(i.jobId)?.let { return listOf(it) } }
        val last = world.chat.lastOrNull { it.id < said.id && !it.mine }
        if (said.projectId == null) world.item(last?.opens)?.let { i -> world.job(i.jobId)?.let { return listOf(it) } }
        val project = said.projectId ?: last?.projectId ?: return emptyList()
        return world.jobsOf(project).let { all -> all.filter { it.live }.ifEmpty { all.takeLast(1) } }
    }

    private val work = Regex("\\b(builds?|plans?|steps?|inbox|keep|throw|start|github|download|model|settings|wait(ing)?|finished|done)\\b", RegexOption.IGNORE_CASE)

    /** "Should I keep it or ask for a fix?" is about the work and not about how an app should be. */
    fun aboutTheWork(text: String) = work.containsMatchIn(text)
}
