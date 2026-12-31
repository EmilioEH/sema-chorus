package com.emilioeh.semachorus.ai

import com.emilioeh.semachorus.*
import com.emilioeh.semachorus.work.*
import kotlinx.coroutines.flow.FlowCollector
import java.io.File

/**
 * Small web apps, written by a small model. It writes well what it can see, and it guesses the rest. So the app does
 * the parts that are always the same: it picks the steps, shows every file every time, notices when a try went wrong
 * the same way twice, opens the page, and goes back to the best version when a fix made it worse.
 */
internal class WebCoder(
    /** System words, what is asked, the most words, heat, seed. */
    /** The system's words, the ask, the most it may write, how freely, a number for chance, how the answer begins, and when it has enough. */
    private val say: suspend (String, String, Int, Float, Int, String, (String) -> Boolean) -> String,
    private val apply: (Workspace, Action, Set<String>?) -> String,
    private val check: PageCheck?,
) {
    /** A new try has to be a different try, or the model writes the same thing again. */
    private var shake = 0

    /** The version you kept, opened once. The plan, the change and the comparison all look at the same one. */
    private var saw: Pair<Map<String, String>, PageReport>? = null
    suspend fun look(root: File): PageReport? {
        val now = snapshot(Workspace(root)); saw?.takeIf { it.first == now }?.let { return it.second }
        return check?.check(root)?.also { saw = now to it }
    }
    /** What is on the page, with the real names. From the files alone it once made “.result-box p” bigger, and there was no p. */
    suspend fun shown(root: File): String = runCatching { look(root) }.getOrNull()?.looks?.takeIf { it.isNotEmpty() }?.let { "What is really on the page when it's used, with the names to use in style.css:\n" + it.take(24).joinToString("\n") { l -> "- $l" } }.orEmpty()

    // ---- the plan ----

    fun steps(change: Boolean, screen: String, does: String, example: String): List<Step> {
        val more = if (example.isBlank()) "" else "\nHow it gets used, for example: $example"
        fun step(short: String, title: String, files: List<String>, what: String) = Step(0, short, title, Hat.BUILDER, 0, ownedPaths = files, instructions = what)
        return if (change) listOf(step("Change", "Make the change", emptyList(), "$does$more"))
        else listOf(
            step("Write", "Write the page and what it does", listOf("index.html", "app.js"), "On the page, from top to bottom: $screen\nWhat it does: $does$more"),
            step("Look", "Make it look good and easy to tap", listOf("style.css"), "Style the page that is there: $screen"),
        )
    }

    // ---- one step ----

    /** True when the step is done. Otherwise it said why not. */
    suspend fun FlowCollector<Work>.edit(ws: Workspace, step: Step, job: Job, project: Project, change: Boolean, shown: String = "") {
        val seed = job.id + 1_000 * shake++
        val owned = step.ownedPaths.toSet().ifEmpty { null }
        if (!change && owned == setOf("style.css") && File(ws.workDir, Kit.LOOK).isFile && !Kit.looksAsked((job.answers + job.ask).joinToString("\n"))) { ws.write("style.css", Kit.colors(project.name)); emit(Work.Line("Gave it a clean look and a color of its own")); emit(Work.Line("Finished ${step.title.replaceFirstChar { it.lowercase() }}")); emit(Work.Done); return }
        val begin = snapshot(ws); val unwiredBefore = unwired(ws) + popups(ws)
        var told = ""; var lastReply = ""; var lastProblem = ""; var same = 0; var rewrite = !change; var changed = false; var askedAgain = false; var fault1 = ""
        for (turn in 1..8) {
            val ask = buildString {
                appendLine(request(job, project))
                appendLine("The files right now:\n${files(ws)}")
                if (shown.isNotEmpty()) appendLine(shown)
                if (!change && "app.js" in step.ownedPaths) Examples.tell((job.answers + job.ask + job.title).joinToString("\n"))?.let { appendLine(it) }
                appendLine("Your step: ${step.title}\n${step.instructions}")
                appendLine(when {
                    change -> "Change only what the request needs. Everything else in the app has to stay and keep working. Use <edit> with a <find> and a <replace>: a few lines of old text copied exactly from the files above, and the new text. Leave out every file that stays the same. Add no list, section or button that wasn't asked for."
                    "app.js" in step.ownedPaths -> "Use <write>, and not <edit>. Write index.html and app.js, both whole, in one reply. First index.html, then app.js. Every id that app.js uses has to be in index.html. Show results on the page and not with alert(). Read what the user types from boxes on the page and never with prompt() or confirm(). What starts hidden, app.js has to show again. Keep it short: only what the request needs. One entry of a list is a div with the class row, and its words have the class name. Give the other elements a class too, and set no colors or sizes in app.js, because style.css comes in the next step. Fill the list's own element, and never empty the whole page."
                    else -> "Use <write path=\"${step.ownedPaths.first()}\"> to write ${step.ownedPaths.joinToString()} whole, once, and no other file. Use the ids and classes from the files above, and don't change those files. kit.css gives every part a good basic look already, so write only what makes this app nicer: its colors, the main button, the sizes that matter. Keep it under 40 lines. Large text and buttons, clear results, dark text on a light page or the other way round. In a list, one entry is one line: a check box stands left of its text, and a Delete button is small and quiet, at the right end of that line. Only the main button gets a strong color."
                })
                if (told.isNotEmpty()) appendLine("\nYour last try, and what came of it:\n$told")
                append("Do it now, then write <done/>.")
            }
            // A file that isn't there yet: the answer starts with its first line, and ends when the last of them is complete.
            val left = if (change) emptyList() else snapshot(ws).let { now -> step.ownedPaths.filter { now[it] == begin[it] } }.takeIf { it.isNotEmpty() && "ERROR:" !in told }.orEmpty()
            val reply = say(SYSTEM, ask, if (change) 3000 else if ("app.js" in step.ownedPaths) 5000 else 2500, if (same > 0) .6f else .15f, seed + turn * 17, left.firstOrNull()?.let { "<write path=\"$it\">\n" }.orEmpty()) { complete(it, left) }
            val parsed = ActionParser.parse(reply); val notes = mutableListOf<String>(); var wrote = false
            val earlier = mutableListOf<Action.Edit>()
            // A new file has no old text to find, and an edit without it means the whole file.
            for (a in parsed.actions + parsed.whole.filter { change || it.path in step.ownedPaths }) {
                if (a is Action.Delete) { notes += "ERROR: ${a.path} stays. The app needs its files."; continue }
                val file = (a as? Action.Write)?.path
                val mixed = (a as? Action.Write)?.takeIf { change }?.let { w -> File(ws.workDir, w.path).takeIf { it.isFile }?.readText()?.takeIf { !carriesOver(it, w.content) }?.let { partOf(w.path, it, w.content) } }
                val said = if (mixed != null) put(ws, Action.Write(file!!, mixed), owned, earlier).replace(Regex("^Wrote .*"), "Changed a part of $file") else if (file != null && !rewrite && File(ws.workDir, file).let { it.isFile && it.readLines().size > 15 && !carriesOver(it.readText(), a.content) }) "ERROR: $file is already there and has to stay as it is, apart from your change. Use <edit> for it." else put(ws, a, owned, earlier)
                notes += said
                if (a is Action.Write || a is Action.Edit || a is Action.Delete) { emit(Work.Line(if (said.startsWith("ERROR:")) "A piece for ${file ?: (a as? Action.Edit)?.path ?: "the app"} didn't fit, so I left it out" else said.take(110))); if (!said.startsWith("ERROR:") && !said.startsWith("Already")) { wrote = true; changed = true } }
            }
            notes += (if (parsed.whole.isNotEmpty()) emptyList() else parsed.problems).map { "$it Your reply may have been too long. Write one file at a time, and shorter." }
            if (changed) { ownDay(ws); named(ws) }
            val wrong = problems(ws) + (if (turn <= 4) (unwired(ws) + popups(ws)) - unwiredBefore.toSet() else emptyList())
            if (changed) fault1 = wrong.firstOrNull().orEmpty()
            if (wrong.isNotEmpty() && changed) { notes += "This is wrong now:\n" + wrong.joinToString("\n") { "- $it" }; emit(Work.Line("Not right yet: ${wrong.first().take(90)}")) }
            val todo = if (change || !changed) emptyList() else snapshot(ws).let { now -> step.ownedPaths.filter { now[it] == begin[it] } }
            if (todo.isNotEmpty()) notes += "Still to write in this step: ${todo.joinToString()}."
            // It likes to send the other files along. Those stay as they are, and that is no reason to do the step again.
            val failed = notes.any { it.startsWith("ERROR:") && !(changed && !change && todo.isEmpty() && "outside" in it) } || notes.any { "not closed" in it } && (change || todo.isNotEmpty())
            if (changed && wrong.isEmpty() && !failed && todo.isEmpty() && (parsed.done || wrote)) { emit(Work.Line("Finished ${step.title.replaceFirstChar { it.lowercase() }}")); emit(Work.Done); return }
            if (!changed && parsed.done && !failed) {
                if (askedAgain && !change) { emit(Work.Line("Nothing was left to change here")); emit(Work.Done); return }
                askedAgain = true; notes += "No file was changed. Make the change now, with the file tags."
            }
            // The same words, or the same fault again: from here on it goes in circles. So it starts this step over, warmer.
            val fault = (wrong + notes.filter { it.startsWith("ERROR:") }).joinToString()
            if (reply == lastReply || fault.isNotEmpty() && fault == lastProblem) {
                same++; rewrite = true
                if (same >= 2) { restore(ws, begin); changed = false; notes.clear(); notes += "That went wrong the same way several times, so the files are back to how they were before this step. Do it in another way. You may write a file whole with <write>."; emit(Work.Line("That went in circles, so I'm starting this step over")); same = 1 }
            }
            lastReply = reply; lastProblem = fault
            told = notes.joinToString("\n").take(3_000)
        }
        if (changed && problems(ws).isEmpty()) { emit(Work.Line("The files read fine, and the check comes next")); emit(Work.Done); return }
        restore(ws, begin)
        emit(if (fault1.isEmpty()) Work.Stuck("Stuck on “${step.title}”", "I tried 8 times and changed nothing.", "The model kept answering without writing a change that fits the files. That mostly happens when a step is too big or too vague for it.", "Try another way starts it over. A smaller ask, or one exact thing to change, helps more.")
            else Work.Stuck("Stuck on “${step.title}”", plain(fault1), "Each of my 8 tries left the files broken, so I put them back to how they were.", "Try another way starts it over. A smaller ask helps more."))
    }

    /**
     * One change to a file. All edits of a reply were written for the files as they were at its start, so the second one may
     * look for a line that the first one just changed. That cost a gift list four rounds and 45 minutes. So it
     * follows the earlier edits, sees what is already there, and finds the one other file that has these lines.
     */
    private fun put(ws: Workspace, a: Action, owned: Set<String>?, earlier: MutableList<Action.Edit>): String {
        listOf(Kit.FILE to "app.js", Kit.LOOK to "style.css").forEach { (kept, own) -> if ((a as? Action.Write)?.path == kept || (a as? Action.Edit)?.path == kept) return "ERROR: $kept stays as it is. Change $own instead." }
        val said = apply(ws, a, owned)
        if (a !is Action.Edit) return said
        if (!said.startsWith("ERROR:")) { earlier += a; return said }
        if ("found 0" !in said) return said
        fun flat(t: String) = t.trim().replace(Regex("\\s+"), " ")
        val moved = earlier.filter { it.path == a.path && it.find.isNotBlank() }.fold(a) { e, was ->
            val old = was.find.trim(); val new = was.replace.trim()
            if (old !in e.find) e else e.copy(find = e.find.replace(old, new), replace = if (new in e.replace) e.replace else e.replace.replace(old, new))
        }
        if (moved != a) apply(ws, moved, owned).let { if (!it.startsWith("ERROR:")) { earlier += moved; return it } }
        val texts = ws.list(limit = 40).filter { it.substringAfterLast('.') in setOf("html", "js", "css") }.associateWith { flat(File(ws.workDir, it).readText()) }
        val new = flat(a.replace); val old = flat(a.find)
        if (new.length > 20) texts.entries.firstOrNull { new in it.value }?.let { return "Already in ${it.key}" }
        // Rows that app.js writes aren't in the page's own file, however much they look like it.
        texts.filter { (name, t) -> name != a.path && old.length >= 8 && old in t }.keys.singleOrNull()?.takeIf { owned == null || it in owned }?.let { other -> apply(ws, a.copy(path = other), owned).let { if (!it.startsWith("ERROR:")) { earlier += a.copy(path = other); return it } } }
        return if (a.path.endsWith(".html") && "\${" in a.find) "Already said: ${a.path} doesn't hold these rows, app.js makes them. Change them there." else said
    }

    // ---- opening it ----

    class Outcome(val report: PageReport?, val before: PageReport?, removing: Boolean = false, asked: String = "") {
        /** What you could do before this change, and can't anymore. */
        val missing = if (removing) emptyList() else Life.lost(before?.moments.orEmpty(), report?.moments.orEmpty(), asked)
        val lost = before?.names.orEmpty().filter { it !in report?.names.orEmpty() }
        /** Something broke that worked before this change. */
        val brokeIt = before != null && report != null && (weight(report) > weight(before) || missing.isNotEmpty())
    }

    /** Opens the page and presses its buttons. What breaks goes back to the model. The best version stays. */
    suspend fun FlowCollector<Work>.openAndFix(ws: Workspace, job: Job, project: Project, keptRoot: File?): Outcome {
        val page = check ?: return Outcome(null, null)
        // What the app was made for, and what you asked now.
        val words = (project.notes.map { it.text } + project.name + job.ask + job.answers).joinToString("\n")
        val opener = PageCheck { root -> (if (root == keptRoot) look(root)!! else page.check(root)).let { r -> r.copy(unmet = Life.unmet(words, r.moments, r.names) + listOfNotNull(Life.tooMany(r), Life.wrongOrder(listOf(job.ask) + job.answers + project.notes.map { it.text }.reversed(), r))) } }
        val before = keptRoot?.let { opener.check(it) }
        val removing = Regex("\\b(remove|delete|drop|get rid|without|replace|hide|rename|call it|instead)\\b", RegexOption.IGNORE_CASE).containsMatchIn(job.ask)
        // What this change itself brought has to stay too, or the easiest fix for a button is no button.
        var first: PageReport? = null
        fun gone(r: PageReport): List<String> = ((if (before == null || removing) emptyList() else before.names.filter { it !in r.names }.map { "The button “$it” was there before this change, and now it's gone." } + Life.lost(before.moments, r.moments, job.ask) + (if (before == null || removing) emptyList() else Life.goneBoxes(before.looks, r.looks))) +
            first?.let { f -> f.names.filter { it !in r.names }.map { "The button “$it” was there a moment ago, and now it's gone. Fix what went wrong and keep the button." } + Life.lost(f.moments, r.moments) }.orEmpty()).distinctBy { it.substringBefore(" was there") }
        // "Make it bigger" gave a rule for a part that isn't there. Nothing broke, and nothing changed either.
        fun same(r: PageReport) = before != null && before.looks.isNotEmpty() && !unseenAsk.containsMatchIn(job.ask) && still(r.looks) == still(before.looks) && still(r.moments) == still(before.moments) && r.names == before.names && r.order == before.order
        fun pushed(r: PageReport) = if (before == null) emptyList() else Life.pushedOut(before.looks, r.looks)
        fun extra(r: PageReport) = if (before == null) emptyList() else uninvited(job.ask, before.names, r.names)
        fun bad(r: PageReport) = weight(r) + 2 * extra(r).size + 4 * gone(r).size + (if (same(r)) 3 else 0) + 3 * pushed(r).size
        emit(Work.Line("Opening it and pressing every button"))
        val seed = job.id + 500 + 1_000 * shake++
        if (keptRoot == null) fit(ws)
        var best = opener.check(ws.webRoot()!!); if (best.wide > 8 && fit(ws)) best = opener.check(ws.webRoot()!!)
        if (best.bare.isNotEmpty() && dress(ws)) best = opener.check(ws.webRoot()!!)
        // Three of three tea timers stood still after opening again. The line that is missing is always the same one, so code puts it in.
        suspend fun goesOn(r: PageReport): PageReport { if (r.broken.none { STILL in it }) return r; val had = snapshot(ws); if (!tick(ws)) return r
            val next = opener.check(ws.webRoot()!!); return if (bad(next) < bad(r)) next else { restore(ws, had); r } }
        best = goesOn(best)
        var files = snapshot(ws); var now = best; first = best; var unfit = ""
        for (round in 1..5) {
            val wrong = now.broken + now.quiet.map { "Pressing “$it” changed nothing on the page." } + gone(now) + (if (same(now)) listOf(SAME) else emptyList()) + pushed(now) + extra(now)
            if (wrong.isEmpty()) break
            emit(Work.Line("${plain(wrong.first()).take(120)} Fixing that, try $round of 5"))
            val ask = buildString {
                appendLine(request(job, project)); appendLine("The files right now:\n${files(ws)}")
                appendLine("The page was opened in a browser at ${PageReport.NARROW} px wide. Every empty box was filled in (12 in number boxes, “Test” in text boxes), and ${now.pressed} buttons were pressed. Then it was closed and opened again, and opened once more the next day. This went wrong:")
                if (SAME in wrong || pushed(now).isNotEmpty()) appendLine("What is really on the page, with the names to use in style.css:\n" + now.looks.take(24).joinToString("\n") { "  $it" })
                wrong.take(5).forEach { appendLine("- $it"); excerpt(ws, it)?.let { e -> appendLine(e) } }
                if (unfit.isNotEmpty()) appendLine(unfit)
                appendLine("Find the cause. Look at the ids, at what starts hidden, and at whether the result is written where it can be seen. Fix all of these.")
                append(if (round <= 2) "Fix it with <edit>: in each a <find> with a few lines of old text copied exactly from the files above, and a <replace> with the new text. Leave out every file and every line that stays the same. Then write <done/>." else "Small fixes didn't work. Write app.js whole again with <write>, simple and short, for the page that is there. Keep everything the app can do now: every button, list and check box. Then write <done/>.")
            }
            val parsed = ActionParser.parse(say(SYSTEM, ask, if (round <= 2) 2500 else 4500, if (round <= 1) .15f else .5f, seed + round * 31, "") { complete(it, emptyList()) })
            // A right repair once came as an edit with the whole file in it. It was thrown away, and seven minutes with it.
            val whole = parsed.whole.mapNotNull { w -> File(ws.workDir, w.path).takeIf { it.isFile }?.readText()?.let { old -> if (carriesOver(old, w.content)) w else partOf(w.path, old, w.content)?.let { w.copy(content = it) } } }
            val did = (parsed.actions.filter { it is Action.Write || it is Action.Edit || it is Action.Delete } + whole).let { all -> val earlier = mutableListOf<Action.Edit>(); all.map { put(ws, it, null, earlier) } }
            if (did.none { !it.startsWith("ERROR:") }) {
                unfit = "Your last fix didn't fit, so nothing was changed:\n" + (did + parsed.problems).ifEmpty { listOf("There was no complete <edit> or <write> in it. An <edit> needs a <find> with old text and a <replace>.") }.take(4).joinToString("\n") { "- ${it.take(300)}" }
                emit(Work.Line("That fix didn't fit the files, so I'm trying again")); continue
            }
            unfit = ""
            if (problems(ws).any { "no page" in it } || ws.webRoot() == null) { restore(ws, files); continue }
            if (keptRoot == null || best.wide > 8) fit(ws)
            ownDay(ws)
            now = opener.check(ws.webRoot()!!); if (now.bare.isNotEmpty() && dress(ws)) now = opener.check(ws.webRoot()!!)
            now = goesOn(now)
            // Worse than before: go back, and try from there.
            if (bad(now) <= bad(best)) { best = now; files = snapshot(ws) } else { restore(ws, files); now = best }
        }
        return Outcome(best, before, removing, job.ask)
    }

    // ---- what it needs for that ----

    private fun request(job: Job, project: Project) = buildString {
        appendLine("The user's request, word for word: ${job.ask}")
        job.asked.zip(job.answers).forEach { (q, a) -> appendLine("Asked: ${q.take(200)}\nAnswer: $a") }
        if (project.notes.size > 1) appendLine("Notes:\n" + project.notes.drop(1).takeLast(6).joinToString("\n") { "- ${it.text}" })
        knowHow((job.answers + job.ask + job.title).joinToString("\n")).forEach { appendLine(it) }
    }

    companion object {
        /** A file that comes back whole still holds what was in it. A small model often sends all of it for one change. */
        fun carriesOver(old: String, new: String): Boolean {
            fun lines(s: String) = s.lines().map { it.trim() }.filter { it.length > 3 }
            val had = lines(old); val has = lines(new).toSet()
            return had.isNotEmpty() && had.count { it in has } >= had.size * .75
        }

        /** Without the time of day: that is another one every time the page is opened. */
        private fun still(t: List<String>) = t.map { it.replace(Regex("\\d{1,2}:\\d\\d(:\\d\\d)?( ?[AP]M)?", RegexOption.IGNORE_CASE), "0:00") }
        /** What nobody can see in a picture of the page. */
        private val unseenAsk = Regex("\\b(sounds?|beeps?|vibrat\\w*|buzz\\w*|notif\\w*|remembers?|saves?|keeps?|offline|faster|sort(ed)?|order|top)\\b", RegexOption.IGNORE_CASE)
        /** "Show yesterday's total too" got a second box and button to type yesterday's pushups in. Nobody wanted that. */
        fun uninvited(ask: String, before: List<String>, now: List<String>): List<String> = if (!Regex("^\\W*(please |can you |could you )*(show|make|round|hide|sort|move|use|turn|write)\\b", RegexOption.IGNORE_CASE).containsMatchIn(ask) || Regex("\\b(buttons?|box(es)?|field|add|let me|enter|type|tap|press|delete|edit|remove|undo|check)\\b", RegexOption.IGNORE_CASE).containsMatchIn(ask)) emptyList()
            else (now - before.toSet()).filter { n -> n.any(Char::isLetter) && before.none { b -> b.replace(Regex("[\\d.,:]+"), "#") == n.replace(Regex("[\\d.,:]+"), "#") } }.take(1).map { "The button “$it” is new, and nobody asked for it. The user only asked: “$ask”. Fix: take that button and what belongs to it out again, and keep what was asked for." }
        const val SAME = "This change made no difference on the page: it looks and works exactly as before. The rule or code that was changed belongs to nothing that is shown."
        val SYSTEM = "You are a careful web developer. You write a small web app for a phone, for someone who can't code.\n${CoderBrain.WEB_APP}\nReady-made parts are already on the page, tested, under the name kit. Use them and don't write your own: kit.load(\"plants\", []) reads what was saved, or gives the second one when nothing was. kit.save(\"plants\", items) saves it. kit.newId() makes an id.\n${ActionParser.EDIT_HELP}\nWrite no explanations outside the tags."

        /** [new] is a part of a file, without a word about where it goes. The whole file with that part in it, or null when the place isn't certain. */
        fun partOf(path: String, old: String, new: String) = (if (path.endsWith(".css")) mix(old, new) else null) ?: blend(old, new)

        private val skips = Regex("(//|/\\*|<!--)\\s*(\\.{3}|…|(the )?(rest|existing|other|same|previous)\\b)", RegexOption.IGNORE_CASE)
        /**
         * "Add white tea" came back as the two buttons that were there and the new one, without a word about where. The old
         * lines in it say where. Only when that is certain: every old line in between is still there, or it is one whole function.
         */
        fun blend(old: String, new: String): String? {
            if (skips.containsMatchIn(new)) return null
            val o = old.lines(); val n = new.lines().dropWhile { it.isBlank() }.dropLastWhile { it.isBlank() }
            if (n.size < 2) return null
            fun same(a: String, b: String) = a.isNotBlank() && a.trim() == b.trim()
            fun place(l: String) = if (l.trim().length < 4) -1 else o.indices.filter { same(o[it], l) }.singleOrNull() ?: -1
            var x = n.indexOfFirst { place(it) >= 0 }; if (x < 0) return null
            var a = place(n[x]); while (x > 0 && a > 0 && same(o[a - 1], n[x - 1])) { a--; x-- }
            // One whole function, from its first line to the bracket that closes it.
            if (x == 0 && o[a].trimEnd().endsWith("{") && n.last().trim().startsWith("}")) {
                val pad = o[a].takeWhile { it.isWhitespace() }
                val end = (a + 1 until o.size).firstOrNull { o[it].trim() == n.last().trim() && o[it].takeWhile { c -> c.isWhitespace() } == pad }
                if (end != null && n.drop(1).dropLast(1).none { l -> l.isNotBlank() && l.takeWhile { it.isWhitespace() }.length <= pad.length && n[0].startsWith(pad) }) return (o.take(a) + n + o.drop(end + 1)).joinToString("\n")
            }
            var y = n.indices.lastOrNull { place(n[it]) >= a } ?: return null; var b = place(n[y])
            while (y < n.lastIndex && b < o.lastIndex && same(o[b + 1], n[y + 1])) { b++; y++ }
            val left = n.toMutableList()
            for (l in o.subList(a, b + 1)) if (l.isNotBlank()) { val at = left.indexOfFirst { same(it, l) }; if (at < 0) return null; left.subList(0, at + 1).clear() }
            return (o.take(a) + n + o.drop(b + 1)).joinToString("\n").takeIf { it.trim() != old.trim() }
        }

        private val rule = Regex("([^{}]+)\\{([^{}]*)\\}")
        /**
         * A few rules for a style.css that has many: they go into it, and the rest stays. "A bigger amount" came back as one rule,
         * twice, was turned down twice, and then replaced everything. Null when [new] isn't only a few rules.
         */
        fun mix(old: String, new: String): String? {
            fun plain(t: String) = t.replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
            fun key(t: String) = t.trim().replace(Regex("\\s+"), " ")
            val rules = rule.findAll(plain(new)).toList()
            if (rules.isEmpty() || rule.replace(plain(new), "").isNotBlank() || rules.size > maxOf(3, rule.findAll(plain(old)).count() / 2)) return null
            var all = old.trimEnd()
            for (r in rules) {
                val at = rule.findAll(all).filter { key(plain(it.groupValues[1])) == key(r.groupValues[1]) }.toList().singleOrNull()
                val outer = at?.let { a -> all.take(a.range.first).let { t -> t.count { it == '{' } == t.count { it == '}' } } } == true
                all = if (at != null && outer && r.groupValues[2].count { it == ':' } >= at.groupValues[2].count { it == ':' }) all.replaceRange(at.groups[2]!!.range, r.groupValues[2]) else "$all\n\n${r.value.trim()}"
            }
            return "$all\n"
        }

        /** All files, whole. A small model invents names for what it can't see. */
        fun files(ws: Workspace, most: Int = 26_000): String {
            var left = most
            return ws.list(limit = 40).filter { it.substringAfterLast('.') in setOf("html", "js", "css", "json", "svg") && it != Kit.FILE && it != Kit.LOOK }.sortedBy { listOf("html", "js", "css").indexOf(it.substringAfterLast('.')).let { i -> if (i < 0) 9 else i } }.joinToString("\n") { name ->
                val text = File(ws.workDir, name).readText(); val part = text.take(left); left -= part.length
                "===== $name =====\n$part${if (part.length < text.length) "\n(the rest is left out)" else ""}"
            } + (if (File(ws.workDir, Kit.FILE).isFile) "\n" + Kit.SEEN else "") + (if (File(ws.workDir, Kit.LOOK).isFile) "\n" + Kit.SEEN_LOOK else "")
        }

        private val used = Regex("getElementById\\(\\s*['\"]([\\w-]+)['\"]\\s*\\)|querySelector(?:All)?\\(\\s*['\"]#([\\w-]+)['\"]\\s*\\)")
        /** Names that app.js looks for and that nothing ever makes. That is how most small apps break. */
        fun missing(ws: Workspace): List<String> {
            val root = ws.webRoot() ?: return listOf("There is no page: index.html is missing.")
            val all = root.walkTopDown().filter { it.isFile && it.extension in setOf("html", "js") }.associate { it.name to it.readText() }
            val made = all.values.flatMap { t -> Regex("\\bid\\s*[=:]\\s*\\\\?['\"`]([\\w-]+)").findAll(t).map { it.groupValues[1] } + Regex("setAttribute\\(\\s*['\"]id['\"]\\s*,\\s*['\"]([\\w-]+)").findAll(t).map { it.groupValues[1] } }.toSet()
            return all.flatMap { (name, t) -> asked(t).filter { it !in made }.map { "$name uses the id “$it”, and no element has it." } }
        }
        private val short = Regex("(?:const|let|var)\\s+(\\w+)\\s*=\\s*\\(?\\s*(\\w+)\\s*\\)?\\s*=>\\s*document\\.getElementById\\(\\s*\\2\\s*\\)|function\\s+(\\w+)\\s*\\(\\s*(\\w+)\\s*\\)\\s*\\{\\s*return\\s+document\\.getElementById\\(\\s*\\4\\s*\\)")
        /** The ids that this code looks for, also through a short name for that, like at("total"). The examples it learns from have one. */
        private fun asked(code: String): List<String> = (used.findAll(code).map { it.groupValues[1].ifEmpty { it.groupValues[2] } } +
            short.findAll(code).map { it.groupValues[1].ifEmpty { it.groupValues[3] } }.toList().flatMap { n -> Regex("(?<![\\w.])$n\\(\\s*['\"]([\\w-]+)['\"]\\s*\\)").findAll(code).map { it.groupValues[1] } }).distinct().toList()
        /** The page had <span class="total">, and app.js looked for the id "total". So a pushup counter showed nothing, and the model never saw why. When only one thing on the page has that name, it gets the id. */
        fun named(ws: Workspace) {
            val page = File(ws.workDir, "index.html").takeIf { it.isFile }?.readText() ?: return; var now = page
            for (id in missing(ws).mapNotNull { Regex("the id “([\\w-]+)”").find(it)?.groupValues?.get(1) }.distinct()) {
                val tag = Regex("<[a-z][\\w-]*(?=[^>]*\\bclass=[\"'](?:[^\"']*\\s)?${Regex.escape(id)}(?:\\s[^\"']*)?[\"'])(?![^>]*\\bid=)", RegexOption.IGNORE_CASE).findAll(now).toList().singleOrNull() ?: continue
                now = now.replaceRange(tag.range, tag.value + " id=\"$id\"")
            }
            if (now != page) ws.write("index.html", now)
        }
        /** Everything asked for is there: each of the [files] was written to its end, or it said that it is done. */
        fun complete(text: String, files: List<String>) = "<done/>" in text || files.isNotEmpty() && files.all { f -> text.indexOf("<write path=\"$f\"").let { it >= 0 && text.indexOf("</write>", it) >= 0 } }

        private val worldDay = Regex("new Date\\(\\)\\.toISOString\\(\\)\\.(split\\(\\s*['\"`]T['\"`]\\s*\\)\\[0\\]|(slice|substring|substr)\\(\\s*0\\s*,\\s*10\\s*\\))")
        /** "Today", the way small models write it, is the day in London: in the evening it's already tomorrow. The app puts the phone's own day there. */
        fun ownDay(code: String) = worldDay.replace(code, "new Date().toLocaleDateString('sv')")
        fun ownDay(ws: Workspace) = ws.list(limit = 40).filter { it.endsWith(".js") || it.endsWith(".html") }.forEach { name -> val was = File(ws.workDir, name).readText(); val now = ownDay(was).let { if (name.endsWith(".js") && name != "kit.js") lifted(placed(it)) else it }; if (now != was) ws.write(name, now) }.also { Kit.into(ws) }

        /** The usual reason a page is a bit too wide: the space inside a box is added to its width. One line ends that, so the app writes it. */
        fun fit(ws: Workspace): Boolean {
            val css = File(ws.workDir, "style.css"); val page = File(ws.workDir, "index.html")
            val has = Regex("(^|[},\\s])\\*[^{}]*\\{[^}]*box-sizing")
            if (!page.isFile || listOf(css, page).any { it.isFile && has.containsMatchIn(it.readText()) }) return false
            val line = "*, *::before, *::after { box-sizing: border-box; }\n"
            if (css.isFile && "style.css" in page.readText()) { ws.write("style.css", line + css.readText()); return true }
            val html = page.readText(); val at = Regex("<style[^>]*>").find(html) ?: return false
            ws.write("index.html", html.substring(0, at.range.last + 1) + "\n" + line + html.substring(at.range.last + 1)); return true
        }

        /** A button without a style gets a plain one. It stands first, so whatever style.css says about a button still wins. A gift list spent 24 minutes on this. */
        fun dress(ws: Workspace): Boolean {
            val css = File(ws.workDir, "style.css"); val page = File(ws.workDir, "index.html")
            if (!css.isFile || !page.isFile || "style.css" !in page.readText() || PLAIN in css.readText()) return false
            ws.write("style.css", PLAIN + css.readText()); return true
        }
        private const val PLAIN = "button { min-height: 44px; padding: 8px 16px; font: inherit; color: inherit; background: transparent; border: 1px solid currentColor; border-radius: 10px; }\n"

        const val STILL = "the clock stands still"
        /** The page draws itself when it opens, but only a button gets its clock going. Then the clock starts there too. */
        fun tick(ws: Workspace): Boolean {
            val file = File(ws.workDir, "app.js"); if (!file.isFile) return false
            val js = file.readText(); val draw = Regex("setInterval\\(\\s*(\\w+)\\s*,\\s*\\d{2,4}\\s*\\)").find(js)?.groupValues?.get(1) ?: return false
            val lines = js.lines(); val wrapped = lines.firstOrNull { it.isNotBlank() && !it.trim().startsWith("//") }.orEmpty().let { it.trimEnd().endsWith("{") && ("function" in it || "=>" in it) && !Regex("^\\s*(async )?function \\w").containsMatchIn(it) }
            var deep = 0; var at = -1
            lines.forEachIndexed { i, line -> if (deep == (if (wrapped) 1 else 0) && Regex("^\\s*$draw\\(\\);?\\s*$").matches(line)) at = i; deep += line.count { it == '{' } - line.count { it == '}' } }
            if (at < 0 || lines.any { "setInterval($draw, 1000); // goes on" in it }) return false
            ws.write("app.js", (lines.take(at + 1) + (lines[at].takeWhile { it == ' ' || it == '\t' } + "setInterval($draw, 1000); // goes on after the app was closed") + lines.drop(at + 1)).joinToString("\n")); return true
        }

        private val MADE = Regex("^\\s*(?:const|let|var)\\s+(\\w+)\\s*=\\s*document\\.createElement\\(\\s*[\"'`](?!canvas|template|audio|script|style|a[\"'`])\\w+[\"'`]\\s*\\)")
        /** What a script makes and then forgets: the line it's made on, and its name. A plant app's "Delete" was made this way, and Sema called it ready with no such button to see. */
        private fun forgotten(lines: List<String>): List<Pair<Int, String>> = lines.indices.mapNotNull { i ->
            val name = MADE.find(lines[i])?.groupValues?.get(1) ?: return@mapNotNull null
            val rest = lines[i].substringAfter(")") + "\n" + lines.drop(i + 1).takeWhile { MADE.find(it)?.groupValues?.get(1) != name }.joinToString("\n")
            val whole = Regex("(?<![\\w.${"$"}])$name(?![\\w${"$"}]|\\s*[.\\[]|\\s*=[^=])"); val read = Regex("\\b$name\\s*\\.\\s*(click\\(|innerHTML\\s*[^=\\s]|outerHTML)")
            if (whole.containsMatchIn(rest) || read.containsMatchIn(rest)) null else i to name
        }
        private val PUT = Regex("^(\\s*)([\\w.]+)\\.(appendChild|append)\\(\\s*(\\w+)\\s*\\);?\\s*${"$"}")
        /** The thing made just before it, in the same place, does get onto the page. What was forgotten goes right after that one. */
        fun placed(js: String): String {
            val lines = js.lines().toMutableList()
            repeat(8) {
                val (at, name) = forgotten(lines).firstOrNull { (i, _) -> spot(lines, i) != null } ?: return lines.joinToString("\n")
                val to = spot(lines, at)!!; val (space, box, how) = PUT.find(lines[to])!!.destructured
                lines.add(to + 1, "$space$box.$how($name);")
            }
            return lines.joinToString("\n")
        }
        private fun spot(lines: List<String>, i: Int): Int? {
            val deep = lines[i].takeWhile { it == ' ' || it == '\t' }
            val before = lines.take(i).asReversed().takeWhile { it.isBlank() || it.startsWith(deep) || MADE.containsMatchIn(it) }.mapNotNull { MADE.find(it)?.groupValues?.get(1) }
            return before.firstNotNullOfOrNull { b -> (i until lines.size).firstOrNull { PUT.find(lines[it])?.groupValues?.get(4) == b } }
        }
        private val listens = Regex("^(\\w+)\\s*(\\?\\.|\\.)\\s*(addEventListener\\(|on\\w+\\s*=)")
        /** The button is looked up inside render(), and used outside of it, where nobody knows it. The line that finds it goes to the top as well. Two gift lists in a row needed that. */
        fun lifted(js: String): String {
            val lines = js.lines(); var deep = 0; val top = mutableSetOf<String>(); val used = linkedSetOf<String>()
            for (l in lines) { if (deep == 0) { Regex("^(?:const|let|var)\\s+(\\w+)").find(l)?.let { top += it.groupValues[1] }; listens.find(l)?.let { used += it.groupValues[1] } }; deep += l.count { it == '{' } - l.count { it == '}' } }
            val need = (used - top - setOf("document", "window", "self", "globalThis")).mapNotNull { n -> lines.firstOrNull { Regex("^\\s+(const|let|var)\\s+$n\\s*=\\s*document\\.(getElementById|querySelector)\\([^)]*\\);?\\s*${"$"}").matches(it) }?.trim() }
            return if (need.isEmpty()) js else need.joinToString("\n") + "\n" + js
        }
        fun lost(ws: Workspace): List<String> = ws.list(limit = 40).filter { it.endsWith(".js") && it != "kit.js" }.flatMap { f -> forgotten(File(ws.workDir, f).readText().lines()).map { (_, n) -> "$f makes “$n” but never puts it on the page, so nobody sees it. Add it where the things next to it are added, for example with appendChild($n)" } }
        private val reads = Regex("dataset\\.(\\w+)"); private val boxes = Regex("<(input|textarea|select)\\b[^>]*>", RegexOption.IGNORE_CASE); private val idOf = Regex("\\bid=[\"']([\\w-]+)[\"']")
        /** A gift list read each person's number and never wrote it anywhere, so nobody could be opened. And its box for a name did nothing. */
        fun unwired(ws: Workspace): List<String> {
            val js = ws.list(limit = 40).filter { it.endsWith(".js") && it != "kit.js" }.joinToString("\n") { File(ws.workDir, it).readText() }; val page = File(ws.workDir, "index.html").takeIf { it.isFile }?.readText().orEmpty()
            if (js.isBlank()) return emptyList(); val all = page + "\n" + js
            val unset = reads.findAll(js).map { it.groupValues[1] }.distinct().filter { k -> val dashed = k.replace(Regex("[A-Z]")) { "-" + it.value.lowercase() }
                !Regex("dataset\\.$k\\s*=[^=]").containsMatchIn(js) && "data-$dashed" !in all && !Regex("dataset\\s*,|\\.\\.\\.\\w*dataset").containsMatchIn(js) }.map { "app.js reads dataset.$it, but nothing ever sets it, so it's always empty. Set it where the element is made, for example el.dataset.$it = item.id" }.toList()
            val unused = if (!Regex("\\bprompt\\(").containsMatchIn(js)) emptyList() else boxes.findAll(page).mapNotNull { idOf.find(it.value)?.groupValues?.get(1) }.filter { id -> id !in all.replace(Regex("\\b(id|for)=[\"']$id[\"']"), "") && !Regex("FormData|\\.elements|querySelector(All)?\\([^)]*(input|textarea|select)|getElementsBy").containsMatchIn(all) }.map { "the box with id “$it” in index.html isn't used by app.js, and app.js asks with prompt() instead, so typing in the box does nothing. Read the box's value there and take the prompt() out" }.toList()
            // The next gift list knew how to show one person's ideas, and tapping a person did nothing.
            val shut = Regex("(?:\\blet|\\bvar)\\s+(\\w+)\\s*=\\s*(?:null|undefined)\\s*;").findAll(js).map { it.groupValues[1] }.distinct().filter { v ->
                val uses = Regex("(?<![\\w.])$v\\b").findAll(js).count(); val sets = Regex("(?<![\\w.])$v\\s*=(?![=>])\\s*([^;\\n}]*)").findAll(all).map { it.groupValues[1].trim() }.toList()
                uses > sets.size && sets.all { it == "null" || it == "undefined" } }
                .map { "app.js uses $it, but only ever sets it to null, so what it opens can never be seen. Set it where the user taps the entry, for example nameEl.onclick = () => { $it = item.id; draw it again }" }.toList()
            // A laundry timer asked what is left of a clock that nobody ever started, and showed nothing.
            val still = if (("kit.secondsLeft(" in js || "kit.timers(" in js) && "kit.startTimer(" !in js) listOf("app.js asks kit how much time is left, but never calls kit.startTimer(name, minutes), so no time ever shows. The button that starts it has to do kit.startTimer(\"Green tea\", 3); draw(); with minutes, not seconds. Keep no timer, no start time and no seconds of your own, not in a variable and not with kit.save")
                // The next one started the clock and never read it, and gave it seconds: 55 minutes became 55 hours.
                else if ("kit.startTimer(" in js && "kit.secondsLeft(" !in js && "kit.timers(" !in js) listOf("app.js calls kit.startTimer(), but never kit.timers(), so the time that is left never shows. In draw(), go through kit.timers().forEach(t => …) and write t.name and kit.clock(t.left)") else emptyList()
            // A tea timer started a clock, saved its own list of timers just as empty as it was, and showed nothing. Four tries in a row.
            val never = if (Regex("\\.(push|unshift|splice|concat)\\(|\\.\\.\\.|\\w\\]\\s*=(?!=)|\\.length\\]\\s*=").containsMatchIn(js)) emptyList() else Regex("kit\\.load\\(\\s*[\"'`](\\w[\\w-]*)[\"'`]\\s*,\\s*\\[\\s*\\]\\s*\\)").findAll(js).map { it.groupValues[1] }.distinct()
                .map { n -> if ("kit.startTimer(" in js) "app.js shows the list “$n”, but nothing ever puts anything into it, so nothing shows after a tap. Take that list out. Draw kit.timers().forEach(t => …) instead: it has every timer that runs, with t.name and t.left" else "app.js shows the list “$n”, but nothing ever puts anything into it. Whatever adds an entry has to do items.push(…) and then kit.save(\"$n\", items)" }.toList()
            val inSeconds = Regex("kit\\.startTimer\\(([^;\\n]*)\\)").findAll(js).map { it.groupValues[1].substringAfterLast(',').trim() }.filter { m -> Regex("\\*\\s*60\\b").containsMatchIn(m) || Regex("^\\w+$").matches(m) && Regex("(?<![\\w.])$m\\s*=\\s*[^;\\n]*\\*\\s*60\\b").containsMatchIn(js) }.distinct()
                .map { "app.js gives kit.startTimer() seconds ($it), but it takes minutes. So 55 minutes would run for 55 hours. Give it the plain number of minutes, without * 60" }.toList()
            return unset + unused + shut + still + never + inSeconds + Kit.misused(js)
        }

        /** A pop-up that asks for a name looks like a warning from the phone, and the page check can't type into it. */
        fun popups(ws: Workspace): List<String> = ws.list(limit = 40).filter { it.endsWith(".js") && it != "kit.js" }.filter { Regex("(?<![\\w.])(window\\.)?(prompt|confirm)\\(").containsMatchIn(File(ws.workDir, it).readText()) }.map { "$it asks with a pop-up, prompt() or confirm(). Put a text box with a button on the page instead, and read its value" }

        fun problems(ws: Workspace) = ws.staticSyntaxCheck() + missing(ws) + Kit.unknown(ws) + lost(ws)

        fun snapshot(ws: Workspace): Map<String, String> = ws.list(limit = 200).filter { it.substringAfterLast('.') in setOf("html", "js", "css", "json", "svg", "txt", "md") }.associateWith { File(ws.workDir, it).readText() }
        fun restore(ws: Workspace, files: Map<String, String>) {
            snapshot(ws).keys.filter { it !in files }.forEach { ws.delete(it) }
            files.forEach { (name, text) -> if (File(ws.workDir, name).let { !it.isFile || it.readText() != text }) ws.write(name, text) }
        }

        /** The lines around "app.js, line 57". */
        fun excerpt(ws: Workspace, wrong: String): String? {
            val (name, at) = Regex("^([\\w./-]+), line (\\d+)").find(wrong)?.destructured ?: return null
            val lines = ws.webRoot()?.let { File(it, name) }?.takeIf { it.isFile }?.readLines() ?: return null; val n = at.toInt()
            if (n !in 1..lines.size) return null
            return (maxOf(1, n - 3)..minOf(lines.size, n + 3)).joinToString("\n") { "  ${if (it == n) ">>" else "  "} $it: ${lines[it - 1]}" }
        }

        fun weight(r: PageReport) = if (r.froze) 100 else (Life.faults(r.moments).size + r.unmet.size) * 6 + r.bare.size + r.pale.size.coerceAtMost(2) * 3 + (if (r.shows == 0) 50 else 0) + r.errors.distinct().size.coerceAtMost(4) * 10 + r.odd.size * 5 + r.unseen.size * 4 + r.quiet.size * 4 + (if (r.wide > 8) 2 else 0)

        /** The same fault in words for someone who doesn't code. */
        fun plain(wrong: String) = when {
            Regex("SyntaxError|unmatched|unclosed").containsMatchIn(wrong) -> "The code has a typing mistake, so the app can't start."
            Regex("null|undefined|not defined|not a function").containsMatchIn(wrong) && "Error" in wrong || "no element has it" in wrong -> "The code looks for something that isn't on the page."
            Regex("^[\\w./-]+, line \\d+").containsMatchIn(wrong) -> "Something breaks while the app runs."
            else -> wrong.substringBefore(" Fix: ")
        }

        /** What small models get wrong again and again, told only when the request is about it. */
        fun knowHow(words: String) = KNOW.filter { it.first.containsMatchIn(words) }.map { it.second }
        private val KNOW = listOf(
            Regex("\\b(timers?|count ?down|minutes?|hours?|how long|remind(er|s)?|clock|stopwatch)\\b", RegexOption.IGNORE_CASE) to
                "Time: kit.startTimer(\"Green tea\", 3) starts 3 minutes and remembers them when the phone closes the app. The name is what the user reads, never an id. kit.timers() gives every timer that was started and not ended yet, like [{ name: \"Green tea\", left: 175 }], and left is 0 when it's over. Draw from that alone, kit.timers().forEach(t => …), and keep no list of timers of your own. kit.clock(t.left) writes 2:55. kit.stopTimer(t.name) ends it. End app.js with kit.everySecond(draw): it calls draw() now and every second, so use no setInterval of your own. A button that names what is timed, like “Green tea”, starts it right away, unless the user wants a start button. When the user said how long something takes, make one such button for each, with its minutes on it, like “Washer, 55 min”, and nobody has to type a name. Show the time that is left big, on its own line. When nothing is running, show no time. When 0 is left, say so in big words and keep it there until the user taps it away.",
            Regex("\\b(today|days?|daily|every ?day|yesterday|weekly|week|streaks?|habits?)\\b", RegexOption.IGNORE_CASE) to
                "Days: kit.today() is the day today, like \"2026-06-15\". kit.addDays(day, 7), kit.daysBetween(day, kit.today()) and kit.sayDay(day), which writes “today”, “yesterday” or “Jun 15”, work with such days. Make no Date of your own. Every entry keeps its day, like { id: kit.newId(), day: kit.today(), count: 40 }, all in one list. The total of a day adds up the entries with that day. Call kit.today() each time the page draws itself, not once at the start. Today starts at 0 by itself, and the days before stay saved.",
            // A freezer list showed bare dates, for someone who asked how old the bag is.
            Regex("\\b(how (old|long ago|long has|long have)|when i (put|bought|got|opened|made|started|last)|old(est)?|expir\\w*|go(es|ne)? bad|freezer|fridge|pantry|leftovers?)\\b", RegexOption.IGNORE_CASE) to
                "How old things are: every entry keeps the day it went in, as item.day, from a date box that is filled in with kit.today() already (dateBox.value = kit.today();, and again after every add). Show the age on every entry in big words, like kit.daysBetween(item.day, kit.today()) + \" days\". items.sort((a, b) => kit.daysBetween(b.day, a.day)) puts the oldest first. The whole list is always there in that order, so no button is needed to show the oldest.",
            // The first plan for a plant list had a check box and nothing that says how often: every plant was thirsty every day.
            Regex("\\b(water(ed|ing|s)? .{0,30}(plants?|garden|flowers)|plants? .{0,40}water\\w*|chores?|clean(ed|ing) schedule|every (few|couple of|other|\\d+|two|three) (days?|weeks?|months?)|overdue|due again|last time i (did|changed|cleaned|watered|fed)|feed(ing)? .{0,20}(fish|cat|dog|starter))\\b", RegexOption.IGNORE_CASE) to
                "Things that come back: every entry has a name, after how many days it is due again (a number box, filled in with 7) and the day it was last done, made with kit.today(). It is due on kit.addDays(item.last, item.every), and kit.due(that day) writes “today”, “2 days late” or “in 3 days”. items.sort((a, b) => kit.daysBetween(b.due, a.due)) puts what is due first at the top. One button on every entry, like “Watered”, sets item.last = kit.today(). A new entry that was never done is due today.",
            Regex("\\b(lists?|check(ing|ed|s)? .{0,25}\\boff|notes?|ideas?|items?|collect\\w*|remember|entries)\\b", RegexOption.IGNORE_CASE) to
                "Lists: keep the list in one variable for the whole page (let items = kit.load(\"items\", []);) and never load a second copy inside a function. Every add, check and delete changes that one variable, saves it with kit.save and draws the list again. Give every entry its own id with kit.newId() and find it by that id, because two entries can have the same name. Every entry has a small Delete button. Give it a check box, and no Done button, only when the user wants to tick things off. The box means “done”: box.checked = !!item.done; box.onchange = () => { item.done = box.checked; then save and draw }; and the row gets className = item.done ? \"row done\" : \"row\", so that it can be seen. Saving happens by itself, so no box or button is about saving.",
            // A gift list had one box for all, "Save All", and no place to type an idea for Mom.
            Regex("\\b(for|by|per|each|every|which|whose) (people|persons?|friends?|family|kids?|child|members?|rooms?|shops?|stores?|trips?|clients?|guests?)\\b", RegexOption.IGNORE_CASE) to
                "Lists inside a list: every person (or room, or shop) has a name, an id and its own list, like {id: kit.newId(), name: \"Mom\", ideas: []}. The page first shows the names, with a box and an Add button for a new one. Tapping a name opens it: the name on top, a Back button, a box and an Add button for a new entry, and the entries of that one only. Keep the id of the open one in a variable (let openId = null;) and draw the page from it.",
            Regex("\\b(bill|tip|price|cost|money|pay|budget|dollars?|split)\\b|\\$", RegexOption.IGNORE_CASE) to
                "Money: kit.money(12.5) writes 12.50, and you put the sign in front.",
            Regex("\\b(count(er|ing)?|sets|tally|how (many|much))\\b", RegexOption.IGNORE_CASE) to
                "Counting: count what the user counts. When it comes in groups, like sets of pushups or glasses of water, the user types or taps how many, and that number is added to the total. Let the user take back the last one.",
        )
    }
}
