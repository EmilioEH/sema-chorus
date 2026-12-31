package com.emilioeh.semachorus.work

import java.io.File

/**
 * Ready-made parts for the small apps: saving, days, money and clocks. Emilio's rule: "use code when it's a concrete
 * repeatable task that always has the same answer". The coder wrote these itself until December 30, 2026, a little
 * differently each time. A plant app never got its days right in an hour, and three tea timers stood still.
 */
object Kit {
    const val FILE = "kit.js"; const val LOOK = "kit.css"
    private val uses = Regex("\\bkit\\.(?!(?:js|css)\\b)(\\w+)"); private val own = Regex("\\b(const|let|var|function|class) kit\\b")
    private val tag = Regex("[ \\t]*<script[^>]*src=[\"'](\\./)?kit\\.js[\"'][^>]*>\\s*</script>\\n?")
    /** Everything it can do, read from the parts themselves, so that this list can't go out of date. */
    val names: Set<String> = Regex("return \\{ ([\\w, ]+) \\};\\n\\}\\)").find(JS)!!.groupValues[1].split(", ").toSet()

    private fun code(ws: Workspace) = ws.list(limit = 40).filter { (it.endsWith(".js") || it.endsWith(".html")) && it != FILE }.associateWith { File(ws.workDir, it).readText() }
    /** The first model that got these parts wrote "const kit = {" and all of them once more by hand, two of them wrong. That copy goes. */
    fun withoutCopy(js: String): String {
        val start = Regex("(?m)^[ \\t]*(const|let|var) kit\\s*=").find(js) ?: return js
        var deep = 0; var quote = ' '; var i = start.range.last + 1
        while (i < js.length) { val c = js[i]
            if (quote != ' ') { if (c == '\\') i++ else if (c == quote) quote = ' ' }
            else when (c) { '\'', '"', '`' -> quote = c; '{', '(', '[' -> deep++; '}', ')', ']' -> { deep--; if (deep < 0) return js }
                ';', '\n' -> if (deep == 0 && js.substring(start.range.last + 1, i).isNotBlank() && (c == ';' || !js.substring(i).trimStart().startsWith("(") && !js.substring(i).trimStart().startsWith("."))) { return js.substring(0, start.range.first) + js.substring(i + 1).trimStart('\n') } }
            i++ }
        return js
    }
    /** "const loads = kit.load(…)", and further down "loads = loads.filter(…)": the browser stops right there, and Delete does nothing. One word fixes it. A name that is made twice is left alone. */
    fun changeable(js: String): String = Regex("\\bconst(?=\\s+(\\w+)\\s*=)").replace(js) { m -> val v = m.groupValues[1]
        val made = Regex("\\b(const|let|var)\\s+$v\\b").findAll(js).count(); val set = Regex("(?<![\\w.$'\"-])$v\\s*(=(?![=>])|[-+*/]=|\\+\\+|--)").findAll(js).count { !Regex("\\b(const|let|var)\\s+$").containsMatchIn(js.substring(maxOf(0, it.range.first - 12), it.range.first)) }
        if (made == 1 && set > 0) "let" else "const" }
    /** Puts the parts next to a page that uses them, before its own code. Nothing happens to a page that doesn't. */
    fun into(ws: Workspace) { dressed(ws)
        code(ws).forEach { (name, t) -> if (name.endsWith(".js")) changeable(withoutCopy(t)).let { if (it != t) ws.write(name, it) } }
        val all = code(ws); val page = all["index.html"] ?: return
        if (all.values.none { uses.containsMatchIn(it) } || all.values.any { own.containsMatchIn(it) }) return
        if (File(ws.workDir, FILE).let { !it.isFile || it.readText() != JS }) ws.write(FILE, JS)
        val bare = tag.replace(page, ""); val at = bare.indexOf("<script").takeIf { it >= 0 } ?: bare.indexOf("</body>").takeIf { it >= 0 } ?: bare.length
        val start = bare.lastIndexOf('\n', at - 1).let { n -> if (n >= 0 && bare.substring(n + 1, at).isBlank()) n + 1 else at }
        val now = bare.substring(0, start) + bare.substring(start, at) + "<script src=\"$FILE\"></script>\n" + bare.substring(start)
        if (now != page) ws.write("index.html", now)
    }
    /** A page that is written whole loses the link to the basic look. Apps from before there was one stay as they are. */
    fun dressed(ws: Workspace) { if (!File(ws.workDir, LOOK).isFile) return; if (File(ws.workDir, LOOK).readText() != CSS) ws.write(LOOK, CSS)
        val page = File(ws.workDir, "index.html").takeIf { it.isFile }?.readText() ?: return; val link = "<link rel=\"stylesheet\" href=\"$LOOK\" />"; if (LOOK in page) return
        val at = Regex("[ \\t]*<link[^>]*stylesheet").find(page)?.range?.first ?: Regex("[ \\t]*<style").find(page)?.range?.first ?: page.indexOf("</head>").takeIf { it >= 0 } ?: page.indexOf("<body").takeIf { it >= 0 } ?: 0
        ws.write("index.html", page.substring(0, at) + "  $link\n" + page.substring(at)) }
    /** Parts that the page wants and that don't exist. */
    fun unknown(ws: Workspace): List<String> = code(ws).let { all -> if (all.values.any { own.containsMatchIn(it) }) emptyList() else all.flatMap { (name, t) -> uses.findAll(t).map { it.groupValues[1] }.filter { it !in names }.distinct().map { "$name uses kit.$it, and there is no such part. There are only: ${names.joinToString { n -> "kit.$n" }}." } } }

    private val takes = mapOf("due" to 1..3, "sayDay" to 1..1, "daysBetween" to 2..2, "addDays" to 2..2, "startTimer" to 2..2, "stopTimer" to 1..1, "timers" to 0..0, "secondsLeft" to 1..1, "clock" to 1..1, "money" to 1..1, "save" to 2..2, "load" to 1..2, "everySecond" to 1..1)
    /** kit.due(item.last, item.every, today) said "today" right after watering, and kit.everySecond = draw called nothing. */
    fun misused(js: String): List<String> = Regex("\\bkit\\.(\\w+)\\s*(\\(|=(?!=))").findAll(js).mapNotNull { m -> val name = m.groupValues[1]; val want = takes[name] ?: return@mapNotNull null
        if (m.groupValues[2] != "(") return@mapNotNull "app.js writes kit.$name = …, which calls nothing. Call it: kit.$name(${if (name == "everySecond") "draw" else "…"})"
        var depth = 0; var count = 0; var any = false; var quote = ' '; var i = m.range.last
        while (i < js.length) { val c = js[i]; if (quote != ' ') { if (c == '\\') i++ else if (c == quote) quote = ' ' } else when (c) { '"', '\'', '`' -> { quote = c; any = true } '(', '[', '{' -> { if (depth > 0) any = true; depth++ } ')', ']', '}' -> { depth--; if (depth == 0) break } ',' -> if (depth == 1) count++ else -> if (!c.isWhitespace()) any = true }; i++ }
        val got = if (any) count + 1 else 0
        if (got in want) null else "app.js gives kit.$name() $got values, but it takes ${if (want.first == want.last) "${want.first}" else "${want.first} or ${want.last}"}. ${if (name == "due") "kit.due(day) says when one day is, like “in 3 days” or “2 days late”. For the next watering give it that day: kit.due(kit.addDays(item.last, item.every))" else "Look at kit.js"}" }.distinct().toList()

    /** What the coder sees of it. */
    const val SEEN = "===== kit.js =====\n(ready-made parts, loaded before app.js. This file stays as it is.)\nconst kit = { load, save, newId, today, addDays, daysBetween, sayDay, due, money, clock, startTimer, stopTimer, timers, secondsLeft, everySecond };"

    const val SEEN_LOOK = "===== kit.css =====\n(a calm basic look that is there already, loaded before style.css. This file stays as it is. It covers the page, headings, buttons and boxes, and these classes: .row is one entry of a list, .row.done one that is checked off, crossed out, .name its words, .time, .total and .age big numbers. Four colors are set in style.css, on :root: --page behind everything, --ink for the words, --main for the main buttons and --on-main for the words on them. style.css adds only what this app needs, and wins.)"
    private val mains = listOf("#3F6B50", "#A8431F", "#66568F", "#2F5F86", "#80561A")
    /** The coder's own style made a gift list uglier than the look it started from: a red Back button over the whole width. So a new app gets the basic look and one color of its own, unless you ask for a look. */
    fun colors(name: String) = "/* This app's own look. The rest is in kit.css. */\n:root { --page: #FBF8F3; --ink: #1E2420; --main: ${mains[Math.floorMod(name.trim().lowercase().hashCode(), mains.size)]}; --on-main: #FFFFFF; }\n"
    private const val COLOR = "(black|white|red|pink|blue|green|purple|orange|yellow|teal|brown|gold|gr[ae]y|lilac|turquoise)"
    private val look = Regex("\\b(colou?r(s|ful|ed)?|dark mode|light mode|pastels?|neon|theme|stylish|pretty|cute|beautiful|fancy|retro|minimal(ist)?|elegant|font|background|gradient)\\b|\\b(dark|light|bright|$COLOR) (and $COLOR )?(app|page|screen|buttons?|letters|text|look|style|version)\\b|\\b(make|paint|want|like|have|keep) (it|them|everything|all of it|the (app|page|buttons?)) (all |in |look )?(dark|bright|$COLOR)\\b", RegexOption.IGNORE_CASE)
    fun looksAsked(words: String) = look.containsMatchIn(words)
    /** The coder forgot the look of half the parts, so a tea timer had its time in the smallest letters on the page. Everything stands in :where(), so any rule in style.css wins. */
    const val CSS = """/* The look every small app starts with. style.css comes after it and wins. */
:where(*) { box-sizing: border-box; }
:where(html) { font-family: system-ui, sans-serif; line-height: 1.35; -webkit-text-size-adjust: 100%; }
:where(body) { margin: 0; min-height: 100vh; background: var(--page, #FBF8F3); color: var(--ink, #1E2420); font-size: 18px; }
:where(main) { max-width: 640px; margin: 0 auto; padding: 20px 16px 40px; }
:where(h1) { font-size: 26px; margin: 4px 0 18px; }
:where(h2) { font-size: 21px; margin: 18px 0 10px; }
:where(ul, ol) { list-style: none; margin: 0; padding: 0; }
:where(label) { display: inline-block; margin: 6px 0; }
:where(button) { font: inherit; font-weight: 600; min-height: 48px; padding: 10px 16px; margin: 4px 0; border-radius: 14px; border: 1px solid color-mix(in srgb, currentColor 22%, transparent); background: transparent; color: inherit; }
:where(input, select, textarea) { font: inherit; min-height: 48px; max-width: 100%; padding: 10px 12px; margin: 4px 0; border-radius: 12px; border: 1px solid color-mix(in srgb, currentColor 30%, transparent); background: transparent; color: inherit; }
:where(input[type=number]) { width: 7em; }
:where(input[type=checkbox], input[type=radio]) { width: 24px; height: 24px; min-height: 24px; padding: 0; margin: 0; flex: none; }
:where(.row) { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; padding: 12px; margin: 10px 0; border-radius: 16px; background: color-mix(in srgb, currentColor 6%, transparent); }
:where(button:not(.row button, [id*=back i], [id*=cancel i], [id*=close i], [id*=delete i], [id*=remove i], [id*=clear i], [id*=reset i], [id*=undo i]), .row:has(input:not([type=checkbox], [type=radio])) button:last-of-type:not([id*=delete i])) { background: var(--main, transparent); color: var(--on-main, inherit); border-color: transparent; }
:where(.row button) { min-height: 44px; margin: 0; padding: 8px 10px; font-size: 16px; }
:where(.row input:not([type=checkbox], [type=radio], [type=number])) { flex: 1 1 50%; min-width: 0; }
:where(.row > button:first-child:has(+ button)) { flex: 1 1 40%; text-align: left; font-size: 19px; }
:where(.name) { font-size: 19px; font-weight: 600; overflow-wrap: anywhere; }
:where(.row .name) { flex: 1 1 40%; }
:where(.row.done .name) { text-decoration: line-through; opacity: .6; }
:where(.age, .due) { font-size: 20px; font-weight: 700; }
:where(.time, .total, #total) { font-size: 44px; font-weight: 700; line-height: 1.1; font-variant-numeric: tabular-nums; }
"""

    const val JS = """// The parts that every small app needs and that are easy to get wrong. Tested once, used everywhere.
const kit = (() => {
  const two = n => String(n).padStart(2, '0');
  const write = d => d.getFullYear() + '-' + two(d.getMonth() + 1) + '-' + two(d.getDate());
  const read = day => { const [y, m, d] = String(day).split('-').map(Number); return new Date(y, m - 1, d, 12); };
  const load = (name, start) => {
    try { const v = JSON.parse(localStorage.getItem(name)); if (v === null || v === undefined) return start; if (start === undefined || start === null) return v;
      if (Array.isArray(start) !== Array.isArray(v) || typeof start !== typeof v) return start; return v; } catch (e) { return start; }
  };
  const save = (name, value) => { localStorage.setItem(name, JSON.stringify(value)); return value; };
  const today = () => write(new Date());
  const addDays = (day, n) => { const d = read(day); d.setDate(d.getDate() + Number(n)); return write(d); };
  const daysBetween = (a, b) => Math.round((read(b) - read(a)) / 86400000);
  const months = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];
  const sayDay = day => { const n = daysBetween(today(), day); if (n === 0) return 'today'; if (n === 1) return 'tomorrow'; if (n === -1) return 'yesterday';
    const d = read(day); return months[d.getMonth()] + ' ' + d.getDate() + (d.getFullYear() === new Date().getFullYear() ? '' : ', ' + d.getFullYear()); };
  const due = (day, every) => { const n = daysBetween(today(), Number(every) ? addDays(day, every) : day); return n === 0 ? 'today' : n > 0 ? 'in ' + n + (n === 1 ? ' day' : ' days') : -n + (n === -1 ? ' day late' : ' days late'); };
  const clock = s => { s = Math.max(0, Math.round(s)); const h = Math.floor(s / 3600); return (h ? h + ':' + two(Math.floor(s % 3600 / 60)) : Math.floor(s / 60)) + ':' + two(s % 60); };
  const ends = () => load('kit-timers', {});
  const startTimer = (name, minutes) => { const t = ends(); t[name] = Date.now() + Number(minutes) * 60000; save('kit-timers', t); };
  const stopTimer = name => { const t = ends(); delete t[name]; save('kit-timers', t); };
  const secondsLeft = name => { const end = ends()[name]; return end === undefined ? null : Math.max(0, Math.ceil((end - Date.now()) / 1000)); };
  const timers = () => Object.keys(ends()).map(name => ({ name, left: secondsLeft(name) }));
  const everySecond = draw => { draw(); setInterval(draw, 1000); document.addEventListener('visibilitychange', () => { if (!document.hidden) draw(); }); };
  let last = 0; const newId = () => 'id' + (last = Math.max(Date.now(), last + 1));
  const money = n => (Math.round((Number(n) + Number.EPSILON) * 100) / 100).toFixed(2);
  return { load, save, newId, today, addDays, daysBetween, sayDay, due, money, clock, startTimer, stopTimer, timers, secondsLeft, everySecond };
})();
"""
}
