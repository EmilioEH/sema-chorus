package com.emilioeh.semachorus

import com.emilioeh.semachorus.ai.*
import com.emilioeh.semachorus.talk.Talker
import com.emilioeh.semachorus.work.*
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** What went wrong in the first whole jobs with the real model, played back: each of these really happened. */
class WebCoderTest {
    @get:Rule val tmp = TemporaryFolder()
    private val page = "<!doctype html><h1>Bill</h1><input id=\"bill\"><button id=\"go\">Split</button><div id=\"out\"></div><script src=\"app.js\"></script>"
    private val good = "const out = document.getElementById('out');\ndocument.getElementById('go').onclick = () => { out.textContent = '30.00' };"
    private fun write(path: String, text: String) = "<write path=\"$path\">\n$text\n</write>\n"

    /** Answers in order, and repeats the last one. */
    private class Coder(vararg val says: String) : Talker {
        val prompts = mutableListOf<String>(); val heats = mutableListOf<Float>()
        override suspend fun choose(prompt: String, letters: String) = letters.map { 1f / letters.length }
        override suspend fun say(prompt: String, most: Int, heat: Float, seed: Int): String { prompts += prompt; heats += heat; return says[minOf(prompts.size - 1, says.size - 1)] }
    }

    private class Shop(val dir: File, val coder: Coder, val check: PageCheck?, kept: Map<String, String>? = null) {
        val project = Project("p", "Bill", "splits a bill", kept = kept?.let { "kept" }); val job = Job(7, "p", "Bill", if (kept == null) "split the bill" else "make the amount bigger", workspaceId = "job-7")
        val world = World(projects = listOf(project), jobs = listOf(job)); val ws = Workspace(File(dir, "job-7"))
        val brain = CoderBrain(coder, dir, GitHubClient({ null }), { false }, ready = { true }, pageCheck = check)
        init { if (kept == null) ws.initWebStarter("Bill") else { val old = Workspace(File(dir, "kept")); kept.forEach { (n, t) -> old.write(n, t) }; ws.startFrom(old.workDir) } }
        val writes = Step(2, "Write", "Write the page and what it does", group = 2, ownedPaths = listOf("index.html", "app.js"), instructions = "do it")
        val change = Step(2, "Change", "Make the change", group = 2, instructions = "bigger"); val build = Step(3, "Build", "Open it", group = 3)
        fun run(step: Step) = runBlocking { brain.work(step, job, world).toList() }
        fun file(name: String) = File(ws.workDir, name).readText()
        /** Like an app from before there was a basic look. */
        fun old() { File(ws.workDir, "kit.css").delete(); ws.write("index.html", file("index.html").replace(Regex(".*kit\\.css.*\n"), "")) }
    }

    @Test fun `a name that no element has is caught before the app opens`() {
        val shop = Shop(tmp.newFolder(), Coder(write("index.html", page) + write("app.js", "document.getElementById('total').value = 1") + "<done/>", write("app.js", good) + "<done/>"), null)
        val said = shop.run(shop.writes)
        assertEquals(Work.Done, said.last()); assertTrue("uses the id “total”, and no element has it" in shop.coder.prompts[1]); assertTrue("it sees its own page", "<button id=\"go\">" in shop.coder.prompts[1])
        assertTrue(good in shop.file("app.js"))
    }

    @Test fun `half of a step isn't a step`() {
        val shop = Shop(tmp.newFolder(), Coder(write("index.html", page) + "<done/>", write("app.js", good) + "<done/>"), null)
        assertEquals(Work.Done, shop.run(shop.writes).last()); assertTrue("Still to write in this step: app.js" in shop.coder.prompts[1])
    }

    @Test fun `the same slip again and again starts the step over, and the files end up whole`() {
        val slip = write("index.html", page) + write("app.js", "function a() { } }") + "<done/>"
        val shop = Shop(tmp.newFolder(), Coder(slip, slip, slip, write("index.html", page) + write("app.js", good) + "<done/>"), null)
        val said = shop.run(shop.writes)
        assertEquals(Work.Done, said.last()); assertTrue(said.any { it is Work.Line && "in circles" in it.text }); assertTrue(shop.coder.heats[1] > shop.coder.heats[0] || shop.coder.heats[2] > shop.coder.heats[0])
        val never = Shop(tmp.newFolder(), Coder(slip), null); val start = never.file("app.js")
        val stuck = never.run(never.writes).last() as Work.Stuck
        assertEquals("The code has a typing mistake, so the app can't start.", stuck.broke); assertEquals(8, never.coder.prompts.size); assertEquals("nothing broken stays behind", start, never.file("app.js"))
    }

    @Test fun `a new file sent as an edit, with the page along, is done in one go`() {
        val css = "body { font-size: 20px; }"
        for (reply in listOf("<edit path=\"style.css\">\n<replace>$css</replace>\n</edit><done/>", "<edit path=\"style.css\">\n$css\n</edit>" + write("index.html", "<p>other</p>") + "<done/>")) {
            val shop = Shop(tmp.newFolder(), Coder(write("index.html", page) + write("app.js", good) + "<done/>", reply), null); shop.run(shop.writes); shop.old()
            assertEquals(Work.Done, shop.run(Step(3, "Look", "Make it look good", group = 3, ownedPaths = listOf("style.css"), instructions = "style")).last())
            assertEquals(2, shop.coder.prompts.size); assertEquals(css, shop.file("style.css").trim()); assertTrue("id=\"go\"" in shop.file("index.html"))
        }
        // A second copy that breaks off at the end takes nothing away from the first one.
        val cut = Shop(tmp.newFolder(), Coder(write("index.html", page) + write("app.js", good) + "<done/>", write("style.css", css) + "<write path=\"style.css\">\nbody { fo"), null); cut.run(cut.writes); cut.old()
        assertEquals(Work.Done, cut.run(Step(3, "Look", "Make it look good", group = 3, ownedPaths = listOf("style.css"), instructions = "style")).last()); assertEquals(css, cut.file("style.css").trim())
        val change = Shop(tmp.newFolder(), Coder("<edit path=\"app.js\">\nalert(1)\n</edit><done/>", edit("16px", "40px")), null, kept)
        change.run(change.change); assertTrue("a piece never replaces a file that works", good in change.file("app.js"))
    }

    @Test fun `another try is really another try`() {
        val seeds = mutableListOf<Int>()
        val t = object : Talker { override suspend fun choose(prompt: String, letters: String) = letters.map { 1f }; override suspend fun say(prompt: String, most: Int, heat: Float, seed: Int): String { seeds += seed; return "hm" } }
        val shop = Shop(tmp.newFolder(), Coder("hm"), null); val brain = CoderBrain(t, shop.dir, GitHubClient({ null }), { false }, ready = { true })
        repeat(2) { runBlocking { brain.work(shop.writes, shop.job, shop.world).toList() } }
        assertEquals(seeds.size, seeds.toSet().size)
    }

    private val kept = mapOf("index.html" to page, "app.js" to (good + "\n" + (1..20).joinToString("\n") { "// line $it" }), "style.css" to "#out { font-size: 16px; }")
    private fun edit(find: String, replace: String, file: String = "style.css") = "<edit path=\"$file\"><find>$find</find><replace>$replace</replace></edit><done/>"

    @Test fun `a change edits the app and doesn't write it again`() {
        val shop = Shop(tmp.newFolder(), Coder(write("app.js", "alert(1)") + "<done/>", edit("  #out {   font-size: 16px; }", "#out { font-size: 40px; }")), PageCheck { PageReport(shows = 20, buttons = 1, pressed = 1, names = listOf("Split")) }, kept)
        assertEquals(Work.Done, shop.run(shop.change).last()); assertTrue("has to stay as it is" in shop.coder.prompts[1]); assertTrue(good in shop.file("app.js")); assertTrue("40px" in shop.file("style.css"))
        val built = shop.run(shop.build).last() as Work.Built; assertNull(built.fix); assertTrue("40px" in built.diff && "app.js" !in built.diff)
    }

    @Test fun `a file that comes back whole, with the change in it, is a change`() {
        val whole = kept.getValue("app.js").replace("30.00", "31.00")
        for (reply in listOf(write("app.js", whole) + "<done/>", "<edit path=\"app.js\">\n$whole\n</edit><done/>")) {
            val shop = Shop(tmp.newFolder(), Coder(reply), null, kept); assertEquals(Work.Done, shop.run(shop.change).last()); assertTrue("31.00" in shop.file("app.js")); assertEquals(1, shop.coder.prompts.size)
        }
        val shop = Shop(tmp.newFolder(), Coder("<delete path=\"index.html\"/><delete path=\"style.css\"/><done/>", edit("16px", "40px")), null, kept)
        assertEquals(Work.Done, shop.run(shop.change).last()); assertTrue("Split" in shop.file("index.html"))
    }

    @Test fun `what a script makes and forgets goes on the page`() {
        val card = """
            |items.forEach(item => {
            |  const card = document.createElement("div");
            |const water = document.createElement("button");
            |  water.textContent = "Watered";
            |  const gone = document.createElement("button");
            |  gone.textContent = "Delete";
            |  gone.onclick = () => { items = items.filter(i => i !== item); render(); };
            |  const box = document.createElement("input");
            |  card.appendChild(water);
            |  card.appendChild(box);
            |  list.appendChild(card);
            |});""".trimMargin()
        val now = WebCoder.placed(card)
        assertTrue(now, "  card.appendChild(water);\n  card.appendChild(gone);\n  card.appendChild(box);" in now)
        assertEquals(now, WebCoder.placed(now))
        val fine = listOf("const b = document.createElement('button');\nrow.append(a, b);", "const d = document.createElement('div');\nd.textContent = s;\nreturn d.innerHTML;", "const a = document.createElement('a');\na.href = u;\na.click();",
            "const b = document.createElement('button');\n[a, b].forEach(x => row.append(x));", "function make() {\n  const b = document.createElement('li');\n  return b;\n}")
        fine.forEach { assertEquals(it, WebCoder.placed(it)) }
    }

    @Test fun `a button that is found inside and used outside is found at the top too`() {
        val js = "let items = [];\nfunction render() {\n  const addBtn = document.getElementById(\"add\");\n  addBtn.disabled = false;\n}\naddBtn.addEventListener(\"click\", () => render());"
        val now = WebCoder.lifted(js); assertTrue(now, now.startsWith("const addBtn = document.getElementById(\"add\");\nlet items")); assertEquals(now, WebCoder.lifted(now))
        val fine = "const go = document.getElementById(\"go\");\ngo.addEventListener(\"click\", run);\ndocument.addEventListener(\"x\", run);"; assertEquals(fine, WebCoder.lifted(fine))
    }
    @Test fun `an entry for every letter is noticed, and so are two for one tap`() {
        assertNull(Life.tooMany(PageReport())); assertTrue("Every letter" in Life.tooMany(PageReport(twice = "typing"))!!); assertTrue("two entries" in Life.tooMany(PageReport(twice = "adding"))!!)
        assertTrue("out.twice='typing'" in Page.ORDER && "out.twice='adding'" in Page.ORDER)
    }
    @Test fun `a clock that nobody starts is noticed`() {
        val ws = Workspace(java.nio.file.Files.createTempDirectory("laundry").toFile()); ws.initWebStarter("Laundry")
        ws.write("app.js", "kit.everySecond(() => show(kit.secondsLeft('Washer')));"); assertTrue(WebCoder.unwired(ws).single().contains("kit.startTimer"))
        ws.write("app.js", "go.onclick = () => kit.startTimer('Washer', 55);\nkit.everySecond(() => show(kit.secondsLeft('Washer')));"); assertEquals(emptyList<String>(), WebCoder.unwired(ws))
        val ask = "something that tells me how long the laundry still needs"; val none = List(6) { "Laundry Timer\nWasher" }
        assertEquals(1, Life.unmet(ask, none, listOf("Washer")).size); assertEquals(0, Life.unmet(ask, none, listOf("Washer", "Clear")).size); assertEquals(0, Life.unmet(ask, listOf("Laundry", "Washer 54:58", "Washer 54:54", "Washer 52:50"), listOf("Washer")).size)
        assertEquals(0, Life.unmet("how long have I had this milk", none, listOf("Add")).size)
    }
    @Test fun `what opens one entry has to be set by a tap`() {
        val ws = Workspace(java.nio.file.Files.createTempDirectory("gifts").toFile()); ws.initWebStarter("Gifts")
        val js = "let openId = null;\nfunction render() { if (openId === null) people(); else one(items.find(p => p.id === openId)); }\nback.onclick = () => { openId = null; render(); };"
        ws.write("app.js", js); val wrong = WebCoder.unwired(ws); assertEquals(1, wrong.size); assertTrue(wrong[0], "openId" in wrong[0])
        for (tap in listOf("name.onclick = () => { openId = person.id; render(); };", "function open(id) { openId = id; render(); }", "row.onclick = () => (openId = p.id, render());")) { ws.write("app.js", js + "\n" + tap); assertEquals(tap, emptyList<String>(), WebCoder.unwired(ws)) }
        ws.write("app.js", "let timer = null;\ngo.onclick = () => { timer = setInterval(draw, 1000); };\nstop.onclick = () => { clearInterval(timer); timer = null; };\nlet unused = null;"); assertEquals(emptyList<String>(), WebCoder.unwired(ws))
        ws.write("app.js", "const washerTime = 55 * 60;\nw.onclick = () => { kit.startTimer(kit.newId(), washerTime); draw(); };"); WebCoder.unwired(ws).let { w -> assertEquals("$w", 2, w.size); assertTrue("$w", w.any { "never kit.timers" in it } && w.any { "takes minutes" in it }) }
        ws.write("app.js", "const washerTime = 55;\nw.onclick = () => { kit.startTimer('Washer', washerTime); draw(); };\nt.textContent = kit.clock(kit.secondsLeft('Washer'));"); assertEquals(emptyList<String>(), WebCoder.unwired(ws))
    }
    @Test fun `a list that nothing goes into is noticed, and timers need none`() {
        val ws = Workspace(java.nio.file.Files.createTempDirectory("tea").toFile()); ws.initWebStarter("Tea")
        ws.write("app.js", "function draw() { const timers = kit.load('timers', []); timers.forEach(t => show(t.name, kit.secondsLeft(t.id))); }\ngo.onclick = () => { kit.startTimer('Green tea', 3); kit.save('timers', kit.load('timers', [])); };\nkit.everySecond(draw);")
        WebCoder.unwired(ws).let { assertEquals("$it", 1, it.size); assertTrue(it[0], "kit.timers()" in it[0]) }
        ws.write("app.js", "const app = { timers: kit.timers(), start(name, minutes) { this.t = { name, left: minutes * 60 }; kit.save('timers', [this.t]); } };\nkit.everySecond(draw);"); assertTrue(WebCoder.unwired(ws).any { "never calls kit.startTimer" in it })
        ws.write("app.js", "function draw() { kit.timers().forEach(t => show(t.name, kit.clock(t.left))); }\ngo.onclick = () => { kit.startTimer('Green tea', 3); draw(); };\nkit.everySecond(draw);"); assertEquals(emptyList<String>(), WebCoder.unwired(ws))
        ws.write("app.js", "let items = kit.load('items', []);\nitems.forEach(show);"); assertTrue(WebCoder.unwired(ws).single().contains("push"))
        for (add in listOf("items.push(x)", "items = [...items, x]", "items = [x, ...items]", "items = items.concat(x)", "items[items.length] = x")) { ws.write("app.js", "let items = kit.load('items', []);\ngo.onclick = () => { $add; kit.save('items', items); };"); assertEquals(add, emptyList<String>(), WebCoder.unwired(ws)) }
    }
    @Test fun `a number that disappears without a trace is noticed`() {
        fun page(total: Int, box: String) = "Pushup Counter\n$total\nSets\n[box $box]\nAdd Set"
        val ask = "I want to count my pushups every day"
        val dead = Life.unmet(ask, listOf(page(0, ""), page(0, "12"), page(0, "12"), page(0, ""), page(0, ""), page(0, "")), listOf("Add Set")); assertEquals("$dead", 1, dead.size); assertTrue(dead[0], "“12” was typed in and “Add Set” was pressed" in dead[0])
        assertEquals(emptyList<String>(), Life.unmet(ask, listOf(page(0, ""), page(12, "12"), page(12, "12"), page(12, ""), page(0, ""), page(0, "")), listOf("Add Set")))
        assertEquals(emptyList<String>(), Life.unmet("a dice", List(6) { "Roll" }, listOf("Roll"))); assertEquals(emptyList<String>(), Life.unmet("a unit converter", List(6) { "Miles\n[box 1]\n1.6 km" }, listOf("Clear")))
    }
    @Test fun `the model styles a new app only when you ask for a look`() {
        for (no in listOf("a timer for my tea\n3 minutes for green, 5 for black", "a list of birds", "I want to see today's total big", "count my red wine bottles", "an app that splits the dinner bill")) assertFalse(no, Kit.looksAsked(no))
        for (yes in listOf("a dark app for my gifts", "make it blue", "with pink buttons", "I like bright colors", "something cute for my kid", "a tip app with a green background", "black and white look")) assertTrue(yes, Kit.looksAsked(yes))
        val a = Kit.colors("Tea Timer"); assertEquals(a, Kit.colors("tea timer ")); assertTrue(a, "--main: #" in a && "--on-main: #FFFFFF" in a); assertTrue(listOf("Tea", "Gifts", "Freezer", "Bill", "Plants", "Pushups").map(Kit::colors).toSet().size > 1)
        val shop = Shop(tmp.newFolder(), Coder(), null); shop.ws.initWebStarter("Tea"); val lines = shop.run(Step(3, "Look", "Make it look good", group = 3, ownedPaths = listOf("style.css"), instructions = "style"))
        assertEquals("$lines", Work.Done, lines.last()); assertEquals(0, shop.coder.prompts.size); assertTrue("--main" in shop.file("style.css"))
    }
    @Test fun `a new app keeps the basic look, and an old one stays as it was`() {
        val ws = Workspace(java.nio.file.Files.createTempDirectory("look").toFile()); ws.initWebStarter("Tea"); fun page() = File(ws.workDir, "index.html").readText()
        assertTrue(page().indexOf("kit.css") in 1 until page().indexOf("style.css")); assertTrue("===== kit.css" in WebCoder.files(ws)); assertFalse(":where" in WebCoder.files(ws))
        for (head in listOf("<head><link rel=stylesheet href=style.css></head>", "<head><title>T</title></head>", "")) { ws.write("index.html", "<html>$head<body><p>Tea</p></body></html>"); Kit.into(ws); Kit.into(ws)
            assertEquals(head, 1, Regex("kit\\.css").findAll(page()).count()); if ("style.css" in head) assertTrue(page().indexOf("kit.css") < page().indexOf("style.css")) }
        assertEquals(emptyList<String>(), Kit.unknown(ws))
        File(ws.workDir, "kit.css").delete(); ws.write("index.html", "<body>old</body>"); Kit.into(ws); assertEquals("<body>old</body>", page())
    }
    @Test fun `every kind of app has an example that follows its own rules`() {
        val ws = Workspace(java.nio.file.Files.createTempDirectory("example").toFile()); ws.initWebStarter("Example")
        for (e in Examples.all) { ws.write("index.html", "<body>${e.html}<script src=\"app.js\"></script></body>"); ws.write("app.js", e.js)
            assertEquals(e.about, emptyList<String>(), WebCoder.unwired(ws) + WebCoder.popups(ws) + Kit.unknown(ws)); assertEquals(e.about, e.js, Kit.changeable(e.js))
            Regex("at\\(\"([\\w-]+)\"\\)").findAll(e.js).forEach { assertTrue("${e.about}: ${it.value}", "id=\"${it.groupValues[1]}\"" in e.html) } }
        fun kind(words: String) = Examples.of(words)?.about.orEmpty()
        assertEquals("a pasta timer", kind("a timer for my tea")); assertEquals("a pasta timer", kind("something that tells me how long the laundry still needs"))
        assertEquals("repairs for every room", kind("By person\nsomewhere to keep gift ideas for people")); assertTrue("filters" in kind("so I know which plant needs water today\nI forget which one I watered"))
        assertTrue("paint" in kind("helps me remember what i put in the freezer, like what it is and when i put it in")); assertTrue("pages" in kind("I want to count my pushups every day")); assertEquals("a list of birds", kind("a shopping list")); assertEquals("", kind("an app that splits the dinner bill with friends")); assertEquals("", kind("a dice for board games"))
    }
    @Test fun `someone who asks how old things are gets ages, and no box about saving`() {
        val said = WebCoder.knowHow("make me an app that helps me remember what i put in the freezer, like what it is and when i put it in").joinToString("\n")
        assertTrue("How old things are" in said && "Lists:" in said); assertTrue("A check box shows what is saved" !in said)
        assertTrue(WebCoder.knowHow("a tea timer").none { "How old" in it }); assertTrue(WebCoder.knowHow("keep my shopping going").none { "How old" in it })
    }
    @Test fun `people with their own ideas are a list inside a list, and nothing pops up`() {
        assertTrue(WebCoder.knowHow("somewhere to keep gift ideas for people").any { "Lists inside a list" in it }); assertTrue(WebCoder.knowHow("split a bill").none { "Lists inside a list" in it })
        val ws = Workspace(java.nio.file.Files.createTempDirectory("gifts").toFile()); ws.initWebStarter("Gifts"); ws.write("app.js", "add.onclick = () => save(prompt('Name?'));")
        assertEquals(1, WebCoder.popups(ws).size); ws.write("app.js", "add.onclick = () => save(box.value);\nitem.prompt(1);"); assertEquals(emptyList<String>(), WebCoder.popups(ws))
    }
    @Test fun `what is read has to be set, and every box has to do something`() {
        val ws = Workspace(java.nio.file.Files.createTempDirectory("gifts").toFile()); ws.initWebStarter("Gifts")
        ws.write("index.html", "<input type=\"text\" id=\"add-person-input\"><button id=\"add\">Add</button><div id=\"list\"></div><script src=\"kit.js\"></script><script src=\"app.js\"></script>")
        ws.write("app.js", "document.getElementById('add').onclick = () => save(prompt('Name?'));\ndocument.getElementById('list').onclick = e => open(e.target.dataset.id);")
        val wrong = WebCoder.unwired(ws); assertEquals(wrong.toString(), 2, wrong.size); assertTrue("dataset.id" in wrong[0] && "add-person-input" in wrong[1])
        ws.write("app.js", "const box = document.getElementById('add-person-input');\nrow.dataset.id = item.id;\ndocument.getElementById('list').onclick = e => open(e.target.dataset.id);")
        assertEquals(emptyList<String>(), WebCoder.unwired(ws))
    }

    @Test fun `a page that uses the ready-made parts gets them, before its own code`() {
        assertTrue(Kit.names.toString(), Kit.names.containsAll(listOf("load", "save", "today", "due", "startTimer", "everySecond", "money"))); assertEquals(15, Kit.names.size)
        val ws = Workspace(tmp.newFolder()); ws.initWebStarter("Plants"); assertTrue(File(ws.workDir, "kit.js").exists()); assertTrue(Kit.SEEN in WebCoder.files(ws) && "localStorage" !in WebCoder.files(ws))
        ws.write("app.js", "let items = kit.load('plants', []);\nkit.everySecond(draw);"); Kit.into(ws); val page = File(ws.workDir, "index.html").readText()
        assertTrue(page, page.indexOf("<script src=\"kit.js\">") in 1 until page.indexOf("<script src=\"app.js\">")); assertEquals(Kit.JS, File(ws.workDir, "kit.js").readText())
        Kit.into(ws); assertEquals("once is enough", page, File(ws.workDir, "index.html").readText()); assertEquals(emptyList<String>(), WebCoder.problems(ws)); assertEquals(Kit.names, Regex("\\{ ([\\w, ]+) \\}").find(Kit.SEEN)!!.groupValues[1].split(", ").toSet())
        // The model writes the page again and forgets it, or puts it after its own code.
        ws.write("index.html", page.replace(Regex(".*kit.js.*\\n"), "").replace("</body>", "<script src='kit.js'></script>\n</body>")); Kit.into(ws); assertEquals(1, Regex("kit\\.js").findAll(File(ws.workDir, "index.html").readText()).count()); assertTrue(File(ws.workDir, "index.html").readText().let { it.indexOf("kit.js") < it.indexOf("app.js") })
        // All of it written once more by hand, with mistakes in it.
        ws.write("app.js", "const kit = {\n  today: () => new Date().toLocaleDateString('sv'),\n  sayDay: (d) => { return `in ${"$"}{d} days;`; }\n};\n\nlet items = kit.load('plants', []);\n"); Kit.into(ws); assertEquals("let items = kit.load('plants', []);\n", File(ws.workDir, "app.js").readText())
        for (t in listOf("let items = [];\n", "const kitchen = 1;\n")) assertEquals(t, Kit.withoutCopy(t))
        ws.write("app.js", "kit.nextWeek()"); assertTrue(WebCoder.problems(ws).toString(), WebCoder.problems(ws).single().startsWith("app.js uses kit.nextWeek, and there is no such part."))
    }

    @Test fun `a clock that only a button gets going also goes on after opening again`() {
        val tea = "(function() {\n  let id = null, ends = +localStorage.getItem('ends');\n  function draw() {\n    if (ends) { out.textContent = ends - Date.now(); }\n  }\n  function start(m) {\n    id = setInterval(draw, 1000);\n    draw();\n  }\n  btn.addEventListener('click', () => start(3));\n  draw();\n})();"
        fun shown(back: String) = listOf("Tea", "Tea\n02:59", "Tea\n02:55", "Tea\n00:54", "Tea\nDone!", "Tea\n$back")
        val check = PageCheck { root -> PageReport(shows = 20, moments = shown(if ("goes on" in File(root, "app.js").readText()) "00:50" else "00:54")) }
        val shop = Shop(tmp.newFolder(), Coder("I can't."), check); shop.ws.write("index.html", page); shop.ws.write("app.js", tea); val turns = shop.coder.prompts.size
        val built = shop.run(shop.build).last() as Work.Built; assertNull(built.fix); assertEquals("no model needed", turns, shop.coder.prompts.size)
        assertTrue(shop.file("app.js"), "  draw();\n  setInterval(draw, 1000); // goes on after the app was closed\n})();" in shop.file("app.js")); assertFalse(WebCoder.tick(shop.ws))
        shop.ws.write("app.js", tea.replace("  draw();\n})", "})")); assertFalse("nothing draws when it opens", WebCoder.tick(shop.ws))
    }

    @Test fun `the app itself fixes a page that is a bit too wide`() {
        val check = PageCheck { root -> if (Regex("^\\*.*border-box").containsMatchIn(File(root, "style.css").readText())) PageReport(shows = 20) else PageReport(shows = 20, wide = 48, sticks = "main#app, 428 px wide") }
        val shop = Shop(tmp.newFolder(), Coder("I can't."), check, kept); val turns = shop.coder.prompts.size
        shop.ws.write("index.html", page.replace("<h1>", "<link rel=stylesheet href=style.css><h1>")); val built = shop.run(shop.build).last() as Work.Built
        assertNull(built.fix); assertEquals("no model needed", turns, shop.coder.prompts.size); assertFalse(WebCoder.fit(shop.ws))
    }

    @Test fun `the app itself gives a forgotten button a style`() {
        val check = PageCheck { root -> PageReport(shows = 20, buttons = 1, pressed = 1, names = listOf("Split"), bare = if (File(root, "style.css").readText().startsWith("button {")) emptyList() else listOf("Split")) }
        val linked = page.replace("<h1>", "<link rel=\"stylesheet\" href=\"style.css\"><h1>")
        val shop = Shop(tmp.newFolder(), Coder(write("index.html", linked) + write("app.js", good) + write("style.css", ".x { color: red }") + "<done/>"), check)
        shop.run(shop.writes); shop.ws.write("style.css", ".x { color: red }\n"); val built = shop.run(shop.build).last() as Work.Built
        assertEquals("no model for that", 1, shop.coder.prompts.size); assertNull(built.fix); assertTrue(".x { color: red }" in shop.file("style.css"))
    }

    @Test fun `what is known about time and days comes only when it's about that`() {
        assertEquals(1, WebCoder.knowHow("an app that splits the dinner bill").size); assertEquals(0, WebCoder.knowHow("a dice for board games").size); assertEquals(1, WebCoder.knowHow("a timer for my tea").size); assertEquals(2, WebCoder.knowHow("I want to count my pushups every day").size); assertEquals(1, WebCoder.knowHow("Let me check off a gift I already bought").size)
        assertTrue(WebCoder.knowHow("so I know which plant needs water today. I forget which one I watered").any { it.startsWith("Things that come back") }); assertTrue(WebCoder.knowHow("something to track my water").none { it.startsWith("Things that come back") })
    }

    @Test fun `a change that breaks the app is no build`() {
        val check = PageCheck { root -> if ("40px" in File(root, "style.css").readText()) PageReport(listOf("app.js, line 9: Uncaught SyntaxError: Identifier 'x' has already been declared"), shows = 20) else PageReport(shows = 20, buttons = 1, pressed = 1, names = listOf("Split")) }
        val shop = Shop(tmp.newFolder(), Coder(edit("16px", "40px"), "I can't."), check, kept)
        shop.run(shop.change); val stuck = shop.run(shop.build).last() as Work.Stuck
        assertEquals("I couldn't make this change without breaking the app", stuck.title); assertTrue("untouched" in stuck.why)
    }

    /** The gift list, December 30: the check mark was lost after closing, and the "fix" took out the check boxes and the whole list. */
    @Test fun `bigger letters don't make the bill bigger`() {
        fun page(sum: String) = listOf("Bill\n[box ]", "Bill\n[box 12]\n[box 1]\n[box 15]\nEach Person Pays\n$sum", "Bill\n[box 12]\n[box 1]\n[box 15]\nEach Person Pays\n$sum", "", "")
        assertTrue(Life.lost(page("13.80"), page("27.60"), "Make the amount per person much bigger").single().startsWith("With the same things typed in, the page showed 13.80"))
        assertEquals(emptyList<String>(), Life.lost(page("13.80"), page("13.80"), "Make the amount per person much bigger"))
        assertEquals(emptyList<String>(), Life.lost(page("13.80"), page("14"), "Round the amount up"))
        assertEquals(emptyList<String>(), Life.lost(page("13.80"), page("14.40"), "Set the tip to 20"))
    }

    @Test fun `the easiest fix for a check box isn't no check box`() {
        val none = List(5) { "Gifts\n[box ]\nSave" }; val lists = listOf("Gifts\n[box ]\nSave", "Gifts\n[box Test]\nSave\nTest", "Gifts\n[box Test]\nSave\nTest", "Gifts\n[box ]\nSave\nTest", "Gifts\n[box ]\nSave\nTest")
        val lost = lists.mapIndexed { i, m -> if (i == 0) m else if (i < 3) "$m\n[x]" else "$m\n[ ]" }; val right = lists.mapIndexed { i, m -> if (i == 0) m else "$m\n[x]" }
        val check = PageCheck { root -> File(root, "app.js").readText().let { t -> PageReport(shows = 40, buttons = 1, pressed = 1, names = listOf("Save"), moments = if ("RIGHT" in t) right else if ("GONE" in t) none else if ("LOST" in t) lost else lists) } }
        val shop = Shop(tmp.newFolder(), Coder(edit("// line 3\n", "// LOST\n", "app.js"), edit("// LOST\n", "// GONE\n", "app.js"), edit("// LOST\n", "// RIGHT\n", "app.js")), check, kept)
        shop.run(shop.change); val built = shop.run(shop.build).last()
        assertTrue("$built", built is Work.Built && built.fix == null); assertTrue("RIGHT" in shop.file("app.js"))
        val never = Shop(tmp.newFolder(), Coder(edit("// line 3\n", "// GONE\n", "app.js"), "I can't."), check, kept); never.run(never.change)
        val stuck = never.run(never.build).last() as Work.Stuck; assertTrue(stuck.broke, "no longer shows up" in stuck.broke)
        val ask = "Keep gift ideas for people\nLet me check off a gift I already bought"
        assertTrue(Life.unmet(ask, lists, listOf("Save")).single().startsWith("There is nothing to check off")); assertEquals(emptyList<String>(), Life.unmet(ask, right, listOf("Save"))); assertEquals(emptyList<String>(), Life.unmet(ask, lists, listOf("Save", "Mark bought")))
        assertEquals(1, Life.unmet("Keep gift ideas for people", listOf("a", "[box Test]\nSave", "[box Test]\nSave", "", "")).size); assertEquals(emptyList<String>(), Life.unmet("split the bill", listOf("a", "[box Test]\nSave", "[box Test]\nSave", "", "")))
    }

    /** Really happened: the second edit looked for a line that the first one had just changed, and the step was done four times over. */
    @Test fun `edits written for the files as they were still fit after each other`() {
        val js = "const items = [];\nfunction add(name) {\n  items.push({ name: name });\n  draw();\n}\n" + (1..20).joinToString("\n") { "// line $it" }
        fun e(f: String, find: String, new: String) = "<edit path=\"$f\">\n<find>\n$find\n</find>\n<replace>\n$new\n</replace>\n</edit>\n"
        val rows = e("index.html", "<li>\${item.name}</li>", "<li>\${item.name} \${item.done}</li>")
        val reply = rows + e("app.js", "  items.push({ name: name });", "  items.push({ name: name, done: false });") + e("app.js", "function add(name) {\n  items.push({ name: name });\n  draw();\n}", "function add(name) {\n  items.push({ name: name, done: false });\n  draw();\n}\nfunction check(i) { items[i].done = true; }") + e("index.html", "// line 7", "// line 7, changed here now") + "<done/>"
        val shop = Shop(tmp.newFolder(), Coder(reply), null, kept + ("app.js" to js)); val said = shop.run(shop.change)
        assertEquals("$said", Work.Done, said.last()); assertEquals("done in one go", 1, shop.coder.prompts.size)
        shop.file("app.js").let { assertTrue(it, "function check" in it && it.split("done: false").size == 2 && "changed here now" in it) }
        val twice = Shop(tmp.newFolder(), Coder(e("app.js", "// line 3", "// line 3, and it stays") + e("app.js", "// line 3 was here", "// line 3, and it stays") + "<done/>"), null, kept + ("app.js" to js)); assertEquals(Work.Done, twice.run(twice.change).last())
        val nowhere = Shop(tmp.newFolder(), Coder(e("app.js", "no such line at all", "x")), null, kept + ("app.js" to js)); assertTrue(nowhere.run(nowhere.change).last() is Work.Stuck)
    }

    @Test fun `a button that does nothing goes back to be fixed, and a worse fix is thrown away`() {
        val check = PageCheck { root -> File(root, "app.js").readText().let { if ("30.00" in it) PageReport(shows = 20, buttons = 1, pressed = 1, names = listOf("Split")) else if ("worse" in it) PageReport(listOf("app.js, line 1: Uncaught TypeError: x is null"), shows = 5) else PageReport(shows = 20, buttons = 1, pressed = 1, names = listOf("Split"), quiet = listOf("Split")) } }
        val quiet = "document.getElementById('go').onclick = () => { };"
        val shop = Shop(tmp.newFolder(), Coder(write("index.html", page) + write("app.js", quiet) + "<done/>", write("app.js", "worse()") + "<done/>", write("app.js", good) + "<done/>"), check)
        shop.run(shop.writes); val built = shop.run(shop.build).last() as Work.Built
        assertTrue("Pressing “Split” changed nothing on the page." in shop.coder.prompts[1]); assertTrue("the worse one is gone", quiet in shop.coder.prompts[2] && "worse()" !in shop.coder.prompts[2])
        assertNull(built.fix)
        val never = Shop(tmp.newFolder(), Coder(write("index.html", page) + write("app.js", quiet) + "<done/>", "no idea"), check)
        never.run(never.writes); val bad = never.run(never.build).last() as Work.Built
        assertEquals(listOf("Pressing “Split” does nothing that I can see"), bad.findings.map { it.text }); assertEquals("Fix it", bad.fix)
    }

    @Test fun `a right repair in the wrong wrapping counts, and one that doesn't fit is told why`() {
        val stood = PageReport(shows = 20, buttons = 1, pressed = 1, names = listOf("Split"), quiet = listOf("Split"))
        val check = PageCheck { root -> if ("30.00" in File(root, "app.js").readText()) stood.copy(quiet = emptyList()) else stood }
        val quiet = "const out = document.getElementById('out');\nconst go = document.getElementById('go');\nconst twenty = 20;\nconst ten = 10;\ngo.onclick = () => { };"
        val whole = "<edit path=\"app.js\">\n" + quiet.replace("{ }", "{ out.textContent = '30.00' }") + "\n</edit>\n<done/>"
        val shop = Shop(tmp.newFolder(), Coder(write("index.html", page) + write("app.js", quiet) + "<done/>", whole), check)
        shop.run(shop.writes); assertNull((shop.run(shop.build).last() as Work.Built).fix); assertTrue("30.00" in shop.file("app.js"))
        // Half a file in an edit would wipe out the rest.
        val half = Shop(tmp.newFolder(), Coder(write("index.html", page) + write("app.js", quiet) + "<done/>", "<edit path=\"app.js\">\nout.textContent = '30.00'\n</edit>\n<done/>", whole), check)
        half.run(half.writes); val lines = half.run(half.build); assertNull((lines.last() as Work.Built).fix)
        assertTrue(half.coder.prompts[2], "Your last fix didn't fit" in half.coder.prompts[2] && "const ten = 10;" in half.coder.prompts[2])
    }

    @Test fun `one rule for the look goes into the style that is there`() {
        val old = "* { box-sizing: border-box; }\nbody { color: #eee; background: #111 }\nbutton {\n  padding: 12px;\n  font-size: 18px;\n}\n.out p { font-size: 28px; }\n@media (min-width: 600px) {\n  .out p { font-size: 30px; }\n}\nh1 { margin: 0 }\ninput { padding: 8px }\n"
        val new = WebCoder.mix(old, ".out p {\n  font-size: 48px;\n}\n")!!
        assertTrue(new, "48px" in new && "28px" !in new || new.indexOf("48px") > new.indexOf("28px")); assertTrue("the rest stays", "30px" in new && "#111" in new && "padding: 12px" in new)
        assertTrue("half a rule adds to the whole one", WebCoder.mix(old, "button { font-size: 30px }")!!.let { "padding: 12px" in it && it.indexOf("30px", it.indexOf("padding: 12px")) > 0 })
        assertNull("not only rules", WebCoder.mix(old, "Here you go: make it bigger")); assertNull("a whole new look", WebCoder.mix(old, (1..9).joinToString("\n") { ".n$it { color: red }" }))
        // The way it went: the same rule twice in the wrong wrapping, turned down, and then everything else was gone.
        val shop = Shop(tmp.newFolder(), Coder("<edit path=\"style.css\">\n.out p {\n  font-size: 48px;\n}\n</edit>\n<done/>"), null, mapOf("index.html" to page, "app.js" to good, "style.css" to old))
        val lines = shop.run(shop.change); assertEquals(1, shop.coder.prompts.size); assertTrue("$lines", lines.last() is Work.Done); assertTrue("48px" in shop.file("style.css") && "padding: 12px" in shop.file("style.css"))
    }

    @Test fun `a part without a word about where it goes finds its place`() {
        val html = "<main>\n  <div id=\"tea\">\n    <button id=\"g\">Green</button>\n    <button id=\"b\">Black</button>\n  </div>\n  <p id=\"t\"></p>\n</main>\n"
        assertEquals(html.replace("Black</button>\n", "Black</button>\n    <button id=\"w\">White</button>\n"), WebCoder.blend(html, "  <div id=\"tea\">\n    <button id=\"g\">Green</button>\n    <button id=\"b\">Black</button>\n    <button id=\"w\">White</button>\n  </div>"))
        val js = "let n = 0;\nfunction draw() {\n  if (n) {\n    show(n);\n  }\n  log();\n}\nfunction save() {\n  keep(n);\n}\nstart(3);\nstart(5);\n"
        assertEquals("a line after others", js.replace("start(5);\n", "start(5);\nstart(2);\n"), WebCoder.blend(js, "start(3);\nstart(5);\nstart(2);"))
        assertEquals("one whole function", js.replace("  if (n) {\n    show(n);\n  }\n  log();\n", "  show(n || 1);\n"), WebCoder.blend(js, "function draw() {\n  show(n || 1);\n}"))
        assertNull("nothing to go by", WebCoder.blend(js, "show(8);\nshow(9);")); assertNull("lines got lost", WebCoder.blend(js, "let n = 0;\nstart(5);")); assertNull("left out", WebCoder.blend(js, "let n = 0;\n// ... rest\nstart(5);"))
        assertNull("nothing new", WebCoder.blend(js, "start(3);\nstart(5);"))
    }

    @Test fun `a change that nobody can see isn't done yet`() {
        fun look(px: String) = PageReport(shows = 20, buttons = 1, pressed = 1, names = listOf("Split"), looks = listOf("div#out.out, letters $px, #ffffff: “30.00”"))
        val check = PageCheck { root -> look(if ("#out" in File(root, "style.css").readText()) "48 px" else "18 px") }
        val shop = Shop(tmp.newFolder(), Coder("<edit path=\"style.css\">\n.out p { font-size: 48px; }\n</edit>\n<done/>", "<edit path=\"style.css\">\n#out { font-size: 48px; }\n</edit>\n<done/>"), check, mapOf("index.html" to page, "app.js" to good, "style.css" to "body { margin: 0 }\nbutton { padding: 9px }\n"))
        shop.run(shop.change); assertTrue("it sees the page", "div#out.out, letters 18 px" in shop.coder.prompts[0])
        val built = shop.run(shop.build).last() as Work.Built; assertTrue("made no difference" in shop.coder.prompts[1]); assertNull(built.fix); assertTrue("#out" in shop.file("style.css"))
    }

    @Test fun `asked for what is there already, it says so at once`() {
        val sorted = PageReport(shows = 20, buttons = 1, pressed = 1, names = listOf("Split"), order = listOf("Zebra", "Mango", "Apple"), dated = true, looks = listOf("p#out"))
        fun ask(order: List<String>): List<Work> { val shop = Shop(tmp.newFolder(), Coder("<done/>"), PageCheck { sorted.copy(order = order) }, mapOf("index.html" to page, "app.js" to good)); val job = shop.job.copy(ask = "Put the oldest ones at the top")
            return runBlocking { shop.brain.work(shop.change, job, shop.world.copy(jobs = listOf(job))).toList() } }
        assertEquals("It already does that", (ask(listOf("Zebra", "Mango", "Apple")).single() as Work.Stuck).title); assertTrue(ask(listOf("Apple", "Mango", "Zebra")).size > 1)
    }

    @Test fun `a bigger amount stays on the first screen`() {
        fun look(size: Int, high: Int) = listOf("h1, letters 28 px bold, #212529, 348 by 42 px, 20 px down: “Bill 1”", "div#pays.big, letters $size px bold, #0d6efd, 308 by $high px, 460 px down: “Each Person Pays \$1.12”")
        assertTrue(Life.pushedOut(look(32, 96), look(64, 400)).single().startsWith("div#pays.big with “Each Person Pays \$1.12” doesn't fit")); assertEquals(emptyList<String>(), Life.pushedOut(look(32, 96), look(48, 200))); assertEquals(emptyList<String>(), Life.pushedOut(look(32, 500), look(64, 800)))
    }

    @Test fun `a new button doesn't cost a box`() {
        val was = listOf("h1, letters 24 px bold, #fff, 348 by 28 px, 16 px down: “Laundry Timer”", "input#loadName, letters 20 px, #fff, 308 by 59 px, 114 px down", "input#minutes, letters 20 px, #fff, 308 by 59 px, 219 px down", "button#startBtn, letters 18 px, #fff, 308 by 50 px, 300 px down: “Start”")
        val fix = Life.goneBoxes(was, was.filter { "minutes" !in it } + "button#quickBtn, letters 18 px, #fff, 308 by 50 px, 360 px down: “Quick Wash”").single()
        assertTrue(fix, "input#minutes" in fix && "show it again" in fix); assertEquals(emptyList<String>(), Life.goneBoxes(was, was + "input#x, letters")); assertEquals(emptyList<String>(), Life.goneBoxes(emptyList(), was))
    }

    @Test fun `a plan that goes in circles is cut off and still counts`() = runBlocking {
        val start = "{\"title\":\"Bill Splitter\",\"youGet\":[\"See what each pays with the tip\"],\"screen\":\"a box: \\\"Bill\\\"\",\"does\":\"adds the tip and divides the bill\",\"example\":\"\",\"watchFor\":\"x\",\"notNow\":[\"History\", "
        val coder = object : Talker { var turns = 0; var cut = 0
            override suspend fun choose(prompt: String, letters: String) = letters.map { 1f / letters.length }
            override suspend fun say(prompt: String, most: Int, heat: Float, seed: Int) = error("not this way")
            override suspend fun until(prompt: String, most: Int, heat: Float, seed: Int, enough: (String) -> Boolean): String { turns++; var said = start; for (n in 1..90) { said += "\"By who owes $n\", "; if (enough(said)) { cut = n; break } }; return said + "\"half a" } }
        val job = Job(3, "p", "Bill", "I want an app that splits the dinner bill, with the tip")
        val made = CoderBrain(coder, tmp.newFolder(), GitHubClient({ null }), { false }, ready = { true }).plan(job, World(projects = listOf(Project("p", "Bill", "")), jobs = listOf(job)))
        assertEquals(1, coder.turns); assertTrue("${coder.cut}", coder.cut in 3..6); assertEquals("Bill Splitter", made.title); assertEquals(5, made.doc.notNow.size); assertTrue("adds the tip" in made.steps[1].instructions + made.steps[0].instructions)
    }

    @Test fun `what you asked for can't be left out of the plan`() = runBlocking {
        fun plan(get: String, not: String, does: String) = "{\"title\":\"Bill Splitter\",\"youGet\":[\"$get\"],\"notNow\":[$not],\"watchFor\":\"x\",\"screen\":\"a box for the bill\",\"does\":\"$does\",\"example\":\"\"}"
        val coder = Coder(plan("See what each person pays", "\"Tip calculation\", \"History of past splits\"", "divides the bill"), plan("See what each pays with the tip", "\"History of past splits\"", "adds the tip and divides the bill"))
        val project = Project("p", "Bill", ""); val job = Job(3, "p", "Bill", "I want an app that splits the dinner bill, with the tip")
        val made = CoderBrain(coder, tmp.newFolder(), GitHubClient({ null }), { false }, ready = { true }).plan(job, World(projects = listOf(project), jobs = listOf(job)))
        assertEquals(2, coder.prompts.size); assertTrue("Tip calculation" in coder.prompts[1] && "History" !in coder.prompts[1].substringAfter("leaves out").substringBefore("request says")); assertEquals(listOf("History of past splits"), made.doc.notNow)
    }
}

/** What only shows when time goes by. The first three are what real jobs made on December 30, 2026. */
class LifeTest {
    private fun ok(vararg m: String) = org.junit.Assert.assertEquals(emptyList<String>(), com.emilioeh.semachorus.work.Life.faults(m.toList()))
    private fun bad(part: String, vararg m: String) { val f = com.emilioeh.semachorus.work.Life.faults(m.toList()); org.junit.Assert.assertTrue("$f", f.size == 1 && part in f[0]) }

    @Test fun `minutes that go by in seconds are caught`() {
        bad("too fast", "Total Time: 0 min", "Total Time: 42 min\nTest\n12:00\nRemove", "Total Time: 42 min\nTest\n08:00\nRemove", "Total Time: 34 min\nTest\n07:00", "")
        ok("Total Time: 0 min", "Test\n12:00", "Test\n11:56", "Test\n09:55", "nothing")
        ok("0 min left", "Test\n12 min", "Test\n11 min", "Test\n9 min", "Done"); ok("Now 10:59 am", "Now 10:59 am", "Now 11:00 am", "Now 11:02 am", "Now 11:02 am")
    }
    @Test fun `a countdown that waits while the app is closed is caught`() {
        bad("while the app is closed", "03:00", "03:00", "02:56", "02:55", "02:55"); bad("while the app is closed", "03:00", "03:00", "02:56", "03:00", "03:00")
        ok("03:00", "03:00", "02:56", "00:55", "Your tea is ready"); ok("03:00", "01:10", "01:06", "00:00", "00:00"); bad("stands still", "", "03:00", "02:56", "00:56", "Ready", "00:56"); ok("", "03:00", "02:56", "00:56", "Ready", "00:52")
        ok("Prep 10 min", "Prep 10 min", "Prep 10 min", "Prep 10 min", "Prep 10 min")
    }
    @Test fun `minutes on a button are no clock`() {
        val still = "Laundry Timer\nWasher, 55 min\nDryer, 70 min"; val names = listOf("Washer, 55 min", "Dryer, 70 min"); val ask = "something that tells me how long the laundry still needs"
        assertTrue(com.emilioeh.semachorus.work.Life.unmet(ask, List(6) { still }, names).single().contains("no running time")); assertEquals(emptyList<String>(), com.emilioeh.semachorus.work.Life.unmet(ask, listOf(still, "$still\nWasher 54:59", "$still\nWasher 54:55", "$still\nWasher 52:55", "$still", "$still\nWasher 52:51"), names))
    }
    @Test fun `ready-made parts used the wrong way are caught`() {
        fun wrong(js: String) = com.emilioeh.semachorus.work.Kit.misused(js)
        assertTrue(wrong("kit.everySecond = draw;").single().contains("Call it: kit.everySecond(draw)")); assertTrue(wrong("t.textContent = kit.sayDay(item.last, today);").single().contains("2 values")); assertTrue(wrong("kit.startTimer('Tea');").single().contains("takes 2"))
        assertEquals(emptyList<String>(), wrong("kit.save('a', items.filter(i => i.id !== x)); kit.startTimer(`Tea, ${'$'}{n}`, 3); kit.due(item.last, item.every, today); kit.due(kit.addDays(a, 7)); kit.load('a', []); const now = kit.today(); if (kit.secondsLeft('a, b') === 0) x();\nkit.everySecond(() => { a(1, 2); draw(); });"))
    }
    @Test fun `a button nobody asked for is caught`() {
        fun more(ask: String, vararg now: String) = WebCoder.uninvited(ask, listOf("Add Set", "Delete"), now.toList())
        assertTrue(more("Show yesterday's total too", "Add Set", "Delete", "Add").single().contains("“Add” is new")); assertEquals(emptyList<String>(), more("Show yesterday's total too", "Add Set", "Delete"))
        for (ask in listOf("Add a button for a 30 minute quick wash", "Let me delete a plant", "make it easy to undo", "Show a box for notes")) assertEquals(ask, emptyList<String>(), more(ask, "Add Set", "Undo")); assertEquals(emptyList<String>(), WebCoder.uninvited("Make the total bigger", listOf("Done 1"), listOf("Done 2")))
    }
    @Test fun `what changes later is no const`() {
        fun fix(js: String) = com.emilioeh.semachorus.work.Kit.changeable(js)
        assertEquals("let loads = kit.load('loads', []);\ndel.onclick = () => { loads = loads.filter(l => l !== x); };", fix("const loads = kit.load('loads', []);\ndel.onclick = () => { loads = loads.filter(l => l !== x); };")); assertEquals("let n = 0;\nn++;", fix("const n = 0;\nn++;"))
        for (js in listOf("const loads = [];\nloads.push(1); if (loads == 1) a();", "const x = 1;\nobj.x = 2;", "const t = 1;\nconst f = t => t + 1;", "const id = 1;\nfunction a() { let id = 2; id = 3; }")) assertEquals(js, fix(js))
    }
    @Test fun `a clock that never moves is caught`() {
        val three = "Green tea, 3 min\n3:00\nGreen tea"; val stands = listOf("Green tea, 3 min", three, three, three, three, three); val names = listOf("Green tea, 3 min", "Black tea, 5 min")
        fun unmet(ask: String, m: List<String>, n: List<String> = names) = com.emilioeh.semachorus.work.Life.unmet(ask, m, n)
        assertTrue(unmet("a timer for my tea", stands).single().let { "never goes down" in it && "3:00" in it }); assertEquals(emptyList<String>(), unmet("a timer for my tea", stands, names + "Pause"))
        assertEquals(emptyList<String>(), unmet("a timer for my tea", listOf("", "3:00", "2:56", "0:56", "Done", "0:52"))); assertEquals(emptyList<String>(), unmet("write down when I run", stands))
    }
    @Test fun `what is gone after closing is caught`() {
        bad("is gone", "No ideas yet", "Test\nBought\n[ ]", "Test\nBought\n[ ]", "No ideas yet\n[box Test]", "No ideas yet"); bad("check mark", "", "Test\n[x]", "Test\n[x]", "Test\n[ ]", "Test\n[ ]")
        ok("", "Test\n[x]", "Test\n[x]", "Test\n[x]", "Test\n[x]"); ok("[box ]", "[box Test]\n12.00", "[box Test]\n12.00", "[box ]", "[box ]")
    }
    @Test fun `what reads back wrong is caught, and a count that is gone`() {
        bad("[object Object]", "0 pushups", "12 pushups", "12 pushups", "[object Object] pushups", "0 pushups\nYesterday: [object Object]"); bad("The next day", "0", "12", "12", "12", "NaN")
        val ask = "I want to count my pushups every day"
        org.junit.Assert.assertTrue("is gone" in com.emilioeh.semachorus.work.Life.unmet(ask, listOf("0", "12", "12", "0", "0")).single()); org.junit.Assert.assertEquals(emptyList<String>(), com.emilioeh.semachorus.work.Life.unmet(ask, listOf("0", "12", "12", "12", "0")))
        org.junit.Assert.assertEquals(emptyList<String>(), com.emilioeh.semachorus.work.Life.unmet("split the dinner bill", listOf("", "1.12", "1.12", "", "")))
    }

    @Test fun `a day that never ends is caught, only for what is counted per day`() {
        val pushups = "I want to count my pushups every day"; val same = listOf("0\nAdd Set\n12/30/2026", "1\nAdd Set\n12/30/2026", "1\nAdd Set\n12/30/2026", "1\nAdd Set\n12/30/2026", "1\nAdd Set\n12/31/2026")
        fun next(ask: String, m: List<String>) = com.emilioeh.semachorus.work.Life.sameNextDay(ask, m)
        org.junit.Assert.assertNotNull(next(pushups, same)); org.junit.Assert.assertNull(next("Make me a plant watering list", same)); org.junit.Assert.assertNull(next(pushups, same.dropLast(1) + "0\nAdd Set\nYesterday: 1\n12/31/2026"))
        org.junit.Assert.assertNull(next(pushups, List(5) { "Goal 40" }))
    }

    /** December 30, 2026: the freezer list had the oldest at the top. Asked for exactly that, the coder turned it around, and the check saw nothing. */
    @Test fun `the order you asked for is really looked at`() {
        for (t in listOf("Put the oldest ones at the top", "The oldest things", "I want to see the oldest first", "what expires first", "show me the oldest", "sort by oldest")) assertEquals(t, Life.Order.OLDEST, Life.orderAsked(listOf(t)))
        for (t in listOf("newest first please", "put the latest on top", "The last added at the top")) assertEquals(t, Life.Order.NEWEST, Life.orderAsked(listOf(t)))
        for (t in listOf("sort it alphabetically", "from A to Z")) assertEquals(t, Life.Order.LETTERS, Life.orderAsked(listOf(t)))
        for (t in listOf("I find a bag in there and have no idea how old it is", "my oldest son gets a list too", "don't put the oldest first", "put the title at the top", "show yesterday's total too")) assertNull(t, Life.orderAsked(listOf(t)))
        assertEquals("the newest words count", Life.Order.NEWEST, Life.orderAsked(listOf("newest first", "The oldest things")))
        val right = PageReport(order = listOf("Zebra", "Mango", "Apple"), dated = true); val turned = right.copy(order = listOf("Apple", "Mango", "Zebra"))
        assertNull(Life.wrongOrder(listOf("Put the oldest ones at the top"), right)); assertNull(Life.wrongOrder(listOf("Put the oldest ones at the top"), PageReport()))
        assertTrue("it has to be Zebra, Mango, Apple" in Life.wrongOrder(listOf("Put the oldest ones at the top"), turned)!!)
    }

    /** The freezer list of December 30, 2026 would have said the 31st, from six in the evening on. */
    @Test fun `today is the day on this phone`() {
        for (t in listOf("new Date().toISOString().split('T')[0]", "new Date().toISOString().slice(0, 10)", "new Date().toISOString().substring(0,10)", "new Date().toISOString().split(\"T\")[0]")) assertEquals("const today = new Date().toLocaleDateString('sv');", WebCoder.ownDay("const today = $t;"))
        for (t in listOf("item.at = new Date().toISOString();", "new Date(item.date).toISOString().slice(0, 10)", "Date.now()")) assertEquals(t, WebCoder.ownDay(t))
    }

    @Test fun `a name that is only a class becomes the id that the code looks for`() {
        val ws = Workspace(java.nio.file.Files.createTempDirectory("ids").toFile())
        ws.write("index.html", "<body><span class=\"total\">0</span><p class=\"row\"></p><p class=\"row big\"></p><script src=\"app.js\"></script></body>")
        ws.write("app.js", "const at = id => document.getElementById(id);\nat(\"total\").textContent = 3; at(\"row\").hidden = true; other.at(\"nope\");")
        assertEquals(listOf("app.js uses the id “total”, and no element has it.", "app.js uses the id “row”, and no element has it."), WebCoder.missing(ws))
        WebCoder.named(ws)
        assertTrue("<span id=\"total\" class=\"total\">" in File(ws.workDir, "index.html").readText())
        // Two things are a “row”, so nobody knows which one was meant.
        assertEquals(listOf("app.js uses the id “row”, and no element has it."), WebCoder.missing(ws))
    }
}
