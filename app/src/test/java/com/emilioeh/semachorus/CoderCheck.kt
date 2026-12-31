package com.emilioeh.semachorus

import com.emilioeh.semachorus.ai.*
import com.emilioeh.semachorus.talk.*
import com.emilioeh.semachorus.work.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.TimeUnit

/** The page check on a computer: Chrome instead of the phone's own browser, with the same rules and the same presses. */
class ChromeCheck(private val pictures: File) : PageCheck {
    var opened = 0
    override suspend fun check(root: File): PageReport = withContext(Dispatchers.IO) {
        val probe = File.createTempFile("probe", ".js").apply { writeText(Page.PROBE) }; val rules = File.createTempFile("rules", ".txt").apply { writeText(Page.RULES) }
        val life = File.createTempFile("life", ".json").apply { writeText(buildJsonObject { put("clock", Page.CLOCK); put("use", Page.USE); put("order", Page.ORDER); put("looks", Page.LOOKS); put("tell", Page.TELL); put("again", Page.again(emptyList()).replace("([])", "(NAMES)")); put("watched", Life.WATCHED); put("away", Life.AWAY) }.toString()) }
        val run = ProcessBuilder("node", File("open-page.mjs").absolutePath, root.canonicalPath, probe.path, rules.path, File(pictures, "page-${++opened}").absolutePath, life.path).redirectError(ProcessBuilder.Redirect.INHERIT).start()
        val said = run.inputStream.bufferedReader().readText(); run.waitFor(2, TimeUnit.MINUTES)
        Json { ignoreUnknownKeys = true }.decodeFromString<PageReport>(said.trim().lines().last())
    }
}

/**
 * One whole job, the way you would do it, with the real models: you say what you want, Sema asks, plans, writes the
 * code, opens the app and hands it over. You keep it and ask for a change. It only runs where the models are (the "job"
 * workflow on GitHub). The words "yes" and "keep" are said by this test, everything else by the app and its models.
 */
class CoderCheck {
    private class Case(val ask: String, val answers: List<String>, val change: String)
    private val cases = mapOf(
        "bill" to Case("I want an app that splits the dinner bill with friends, with the tip", listOf("When we eat out, everybody pays the same share", "Quick, right at the table"), "Make the amount per person much bigger"),
        "plants" to Case("Make me a plant watering list, so I know which plant needs water today", listOf("I forget which one I watered", "About ten plants at home"), "Let me delete a plant"),
        "laundry" to Case("something that tells me how long the laundry still needs", listOf("The washer takes 55 minutes and the dryer 70", "I forget it in the machine"), "Add a button for a 30 minute quick wash"),
        // Never used to change anything in how the coder works.
        "tea" to Case("a timer for my tea", listOf("I make green tea and black tea, and I always let it sit too long", "3 minutes for green, 5 for black"), "Add white tea, 2 minutes"),
        "pushups" to Case("I want to count my pushups every day", listOf("I do them in sets, and lose count over the day", "Seeing today's total big"), "Show yesterday's total too"),
        // Came out of a whole conversation with Sema, in the words of that evening.
        "freezer" to Case("make me an app that helps me remember what i put in the freezer, like what it is and when i put it in", listOf("I find a bag in there and have no idea how old it is", "The oldest things"), "let me say how many bags there are, and show that number on each one"),
        "gifts" to Case("somewhere to keep gift ideas for people", listOf("I hear something in a chat and forget it", "By person"), "Let me check off a gift I already bought"),
    )
    private val out = File("job-check").apply { deleteRecursively(); mkdirs() }
    private val t0 = System.nanoTime()
    private fun log(s: String) { val line = "%6.1f min  %s".format((System.nanoTime() - t0) / 6e10, s); println(line); File(out, "job.txt").appendText(line + "\n") }

    /** Does the check see what is wrong? The first one is what a real job made: it never showed its result again. */
    @Test fun `the check sees buttons that do nothing`() {
        assumeTrue("no Chrome here", listOf("google-chrome", "node").all { p -> System.getenv("PATH").split(':').any { File(it, p).canExecute() } })
        fun open(html: String, js: String) = openIt(html, js)
        val hidden = "<input type=number id=bill><button id=go>Split Bill</button><div id=out style='display:none'></div>"
        val bad = open(hidden, "go.onclick=()=>{out.innerHTML='<b>'+bill.value/4+'</b>'}")
        assertTrue("$bad", bad.quiet == listOf("Split Bill") && bad.names == listOf("Split Bill") && bad.errors.isEmpty() && bad.unseen == listOf("out"))
        val good = open(hidden + "<button>Reset</button>", "go.onclick=()=>{out.style.display='block';out.innerHTML='<b>'+bill.value/4+'</b>'}")
        assertTrue("$good", good.quiet.isEmpty() && good.broken.isEmpty() && good.pressed == 2)
        val odd = open(hidden, "go.onclick=()=>{out.style.display='block';out.textContent=Number('x')}"); assertTrue("$odd", odd.odd == listOf("NaN") && odd.broken.isNotEmpty())
        val timer = open("<button id=go>Start</button><p id=out>03:00</p>", "let n=180;go.onclick=()=>setInterval(()=>{n--;out.textContent='02:'+(n-120)},1000)"); assertTrue("$timer", timer.quiet.isEmpty() && timer.broken.single().let { "while the app is closed" in it })
        val never = open("<button id=go>Start</button><p id=out hidden>03:00</p><p id=count>0</p>", "let n=0;go.onclick=()=>{n++;out.textContent='02:59';count.textContent=n}"); assertTrue("$never", never.unseen == listOf("out") && never.broken.isNotEmpty())
        val opens = open("<button id=go>Add</button><div id=box style='display:none'><b id=name></b><button id=no>Cancel</button></div>", "go.onclick=()=>{name2.textContent='New';box.style.display='block'};no.onclick=()=>{box.style.display='none';name2.textContent=''}".replace("name2", "document.getElementById('name')")); assertTrue("$opens", opens.unseen.isEmpty() && opens.quiet.isEmpty())
        val saves = open("<button id=go>Save</button>", "go.onclick=()=>localStorage.setItem('a',1)"); assertTrue("$saves", saves.quiet.isEmpty())
        val says = open("<button id=go>Hello</button>", "go.onclick=()=>alert('hi')"); assertTrue("$says", says.quiet.isEmpty() && says.pressed == 1)
    }

    private fun openIt(html: String, js: String): PageReport { val root = java.nio.file.Files.createTempDirectory("page").toFile(); File(root, "index.html").writeText("<!doctype html><meta name=viewport content='width=device-width'><body>$html<script src=app.js></script>"); File(root, "app.js").writeText(js); return runBlocking { ChromeCheck(root).check(root) } }

    /** The faults that real jobs handed over on December 30, 2026 as "it opens without errors", and the same apps done right. */
    @Test fun `the check notices what goes wrong over time`() {
        assumeTrue("no Chrome here", listOf("google-chrome", "node").all { p -> System.getenv("PATH").split(':').any { File(it, p).canExecute() } })
        val form = "<input id=m><input type=number id=n><button id=add>Add Load</button><div id=list></div>"
        val clock = "const f=s=>String(Math.floor(s/60)).padStart(2,'0')+':'+String(s%60).padStart(2,'0');let l=JSON.parse(localStorage.l||'[]');const save=()=>localStorage.l=JSON.stringify(l);"
        val fast = openIt(form, "let l=JSON.parse(localStorage.l||'[]');const f=m=>String(m).padStart(2,'0')+':00',draw=()=>list.innerHTML=l.map(x=>x.name+' '+f(x.left)+'<button class=r>Remove</button>').join('');add.onclick=()=>{l.push({name:m.value,left:+n.value});localStorage.l=JSON.stringify(l);draw()};setInterval(()=>{l.forEach(x=>x.left--);draw()},1000);draw()")
        assertTrue("$fast", fast.moments.size == 6 && fast.broken.any { "too fast" in it })
        val waits = openIt(form, clock + "const draw=()=>list.innerHTML=l.map(x=>x.name+' '+f(x.left)).join('');add.onclick=()=>{l.push({name:m.value,left:n.value*60});save();draw()};setInterval(()=>{l.forEach(x=>x.left--);save();draw()},1000);draw()")
        assertTrue("$waits", waits.broken.single().let { "while the app is closed" in it })
        val right = openIt(form, clock + "const draw=()=>list.innerHTML=l.map(x=>{const s=Math.max(0,Math.round((x.end-Date.now())/1000));return x.name+' '+(s?f(s):'Done')}).join('');add.onclick=()=>{l.push({name:m.value,end:Date.now()+n.value*60000});save();draw()};setInterval(draw,1000);draw()")
        assertTrue("$right", right.moments.size == 6 && right.broken.isEmpty() && "Done" in right.moments[4])
        val stops = openIt("<button id=go>Start</button><p id=t>03:00</p>", "const f=s=>String(Math.floor(s/60)).padStart(2,'0')+':'+String(s%60).padStart(2,'0');const draw=()=>{const e=+localStorage.e;if(e)t.textContent=e>Date.now()?f(Math.ceil((e-Date.now())/1000)):'Ready'};go.onclick=()=>{localStorage.e=Date.now()+180000;setInterval(draw,1000);draw()};draw()")
        assertTrue("$stops", stops.broken.single().let { "stands still" in it })
        val day = "const k=(d=>d.getFullYear()+'-'+(d.getMonth()+1)+'-'+d.getDate());"
        val never = openIt("<b id=t>0</b><button id=go>Add Set</button><p id=d></p>", "let c=+(localStorage.c||0);const draw=()=>{t.textContent=c;d.textContent=new Date().toLocaleDateString()};go.onclick=()=>{c++;localStorage.c=c;draw()};draw()")
        assertTrue("$never", Life.sameNextDay("I want to count my pushups every day", never.moments) != null && never.broken.isEmpty())
        val daily = openIt("<b id=t>0</b><button id=go>Add Set</button><p id=d></p>", day + "const c=()=>+(localStorage[k(new Date())]||0),draw=()=>{t.textContent=c();d.textContent=new Date().toLocaleDateString()};go.onclick=()=>{localStorage[k(new Date())]=c()+1;draw()};draw()")
        assertTrue("$daily", Life.sameNextDay("I want to count my pushups every day", daily.moments) == null && daily.moments[4].startsWith("0"))
        val forgets = openIt("<input id=m><button id=add>Save</button><ul id=l></ul>", "add.onclick=()=>{l.innerHTML+='<li>'+m.value}"); assertTrue("$forgets", forgets.broken.single().let { "is gone after closing" in it })
        val watered = openIt("<input id=m><button id=add>Add Plant</button><div id=l></div>", day + "let p=JSON.parse(localStorage.p||'[]');const draw=()=>{localStorage.p=JSON.stringify(p);l.innerHTML='';p.forEach(x=>{const b=document.createElement('button');b.textContent='Mark Watered';b.onclick=()=>{x.d=k(new Date());draw()};l.append(x.n+' '+x.d,b)})};add.onclick=()=>{p.push({n:m.value,d:k(new Date())});draw()};draw()")
        assertTrue("$watered", watered.quiet.isEmpty() && "Mark Watered" in watered.names)
        // Two right apps that were blamed: three teas pressed in a row, and a gift that needs a person picked first.
        val teas = openIt("<button id=a>Green</button><button id=b>White</button><p id=t></p>", "let e=0,i=0;const f=s=>Math.floor(s/60)+':'+String(s%60).padStart(2,'0');const go=m=>{e=Date.now()+m*60000;localStorage.e=e;run()},run=()=>{if(i)return;i=setInterval(()=>{const s=Math.ceil((e-Date.now())/1000);t.textContent=s>0?f(s):'Done'},1000)};a.onclick=()=>go(3);b.onclick=()=>go(2);if(localStorage.e){e=+localStorage.e;run()}")
        assertTrue("$teas", teas.moments.size == 6 && teas.broken.isEmpty())
        val gift = openIt("<input id=m><select id=who><option value=''>Pick</option><option value=Mom>Mom</option></select><button id=add>Add</button><ul id=l></ul>", "let g=JSON.parse(localStorage.g||'[]');const draw=()=>l.innerHTML=g.map(x=>'<li>'+x).join('');add.onclick=()=>{if(!m.value||!who.value)return;g.push(who.value+' '+m.value);localStorage.g=JSON.stringify(g);m.value='';who.value='';draw()};draw()")
        assertTrue("$gift", "Mom Test" in gift.moments[1] && gift.quiet.isEmpty() && Life.unmet("Keep gift ideas for people", gift.moments).isEmpty())
        // A tea timer of December 30: minutes below zero before anything runs, and a tap on "Tea is ready!" broke it.
        val below = openIt("<button id=a>Green Tea</button><div id=t></div><div id=r></div>", "let e=+localStorage.e||null;const f=s=>Math.floor(s/60)+':'+s%60;const draw=()=>{const l=Math.ceil((e-Date.now())/1000);t.textContent=e&&l<=0?'':f(l);r.textContent=e&&l<=0?'Tea is ready!':''};a.onclick=()=>{e=Date.now()+180000;localStorage.e=e;draw()};setInterval(draw,1000);draw()")
        assertTrue("$below", below.broken.any { ":-" in it && "Show no time then" in it })
        val tapped = openIt("<button id=a>Green Tea</button><div id=t></div><div id=r></div>", clock + "let e=+localStorage.e||null;const draw=()=>{const l=e?Math.ceil((e-Date.now())/1000):0;t.textContent=l>0?f(l):'';r.textContent=e&&l<=0?'Tea is ready!':''};a.onclick=()=>{e=Date.now()+180000;localStorage.e=e;draw()};r.addEventListener('click',()=>{e=null;localStorage.e=e.toString();draw()});setInterval(draw,1000);draw()")
        assertTrue("$tapped", tapped.broken.any { "toString" in it })
        val closes = openIt("<button id=a>Green Tea</button><div id=t></div><div id=r></div>", clock + "let e=+localStorage.e||null;const draw=()=>{const l=e?Math.ceil((e-Date.now())/1000):0;t.textContent=l>0?f(l):'';r.textContent=e&&l<=0?'Tea is ready!':''};a.onclick=()=>{e=Date.now()+180000;localStorage.e=e;draw()};r.addEventListener('click',()=>{e=null;localStorage.removeItem('e');draw()});setInterval(draw,1000);draw()")
        assertTrue("$closes", closes.broken.isEmpty() && closes.moments.size == 6)
        val named = openIt("<style>.out{font-size:18px;color:#fff;background:#123}</style><input id=n type=number><button id=go>Go</button><div id=res class=out></div>", "go.onclick=()=>res.textContent='Each pays '+n.value")
        assertTrue("$named", named.looks.any { it.startsWith("div#res.out, letters 18 px, #ffffff on #112233") && " px down: “Each pays 12”" in it })
        val wide = openIt("<main id=app style='width:100%;padding:24px'><button id=go>Go</button><p id=o></p></main>", "go.onclick=()=>o.textContent+=1"); assertTrue("$wide", wide.wide > 8 && "main#app" in wide.sticks)
        val cut = openIt("<main style='height:500px;overflow-y:auto'><div style='display:flex;width:700px'><input style='flex:1'><button id=go>Go</button></div><p id=o></p></main>", "go.onclick=()=>o.textContent+=1"); assertTrue("$cut", cut.wide > 8)
        val row = openIt("<div style='display:flex;overflow-x:auto;height:60px'><div style='width:700px;flex:none'><button id=go>Go</button></div></div><p id=o></p>", "go.onclick=()=>o.textContent+=1"); assertTrue("$row", row.wide <= 8)
        val pale = openIt("<style>#a{background:#fff;color:#f0f0f0}#b{background:#4a90d9;color:#fff}.x{color:#888}</style><button id=b>Go</button><p id=a>Mom</p><p class=x>later</p>", "b.onclick=()=>b.textContent+='1'")
        assertTrue("$pale", pale.pale.single().contains("“Mom” in p#a") && pale.broken.any { "Nobody can read" in it })
        val styled = openIt("<style>#a{background:#123;color:#fff}</style><button id=a>One</button><button id=b>Two</button><p id=o></p>", "a.onclick=()=>o.textContent+='1';b.onclick=()=>o.textContent+='2'"); assertTrue("$styled", styled.bare == listOf("Two"))
    }

    @Test fun job() {
        val voice = System.getenv("GEMMA"); val coder = System.getenv("CODER"); val case = cases[System.getenv("PART")]
        assumeTrue("no models here", voice != null && coder != null && case != null)
        val engine = System.getenv("ENGINE"); val talks = ComputerTalker(voice!!, engine); val codes = ComputerTalker(coder!!, engine, 16_384)
        val heard = object : Talker by codes {
            var n = 0
            override suspend fun say(prompt: String, most: Int, heat: Float, seed: Int) = noted(prompt, "") { codes.say(prompt, most, heat, seed) }
            override suspend fun until(prompt: String, most: Int, heat: Float, seed: Int, enough: (String) -> Boolean): String { var cut = false; return noted(prompt, { if (cut) ", cut off" else "" }) { codes.until(prompt, most, heat, seed) { t -> enough(t).also { if (it) cut = true } } } }
            private suspend fun noted(prompt: String, how: Any, work: suspend () -> String): String {
                val from = System.nanoTime(); val read = codes.read
                return work().also {
                    log("    [coder turn ${++n}: ${codes.read - read} read, ${it.length} letters written, ${(System.nanoTime() - from) / 1_000_000_000} s${if (how is Function0<*>) how() else how}]")
                    File(out, "turn-%02d.txt".format(n)).writeText("$prompt\n\n======== the answer ========\n\n$it")
                }
            }
        }
        val github = GitHubClient({ null })
        val folder = File(out, "work").apply { mkdirs() }
        val check = ChromeCheck(out)
        val work = CoderBrain(heard, folder, github, { false }, ready = { true }, pageCheck = { root -> check.check(root).also { log("    [opened it: $it]") } })
        runBlocking {
            val scope = CoroutineScope(coroutineContext + kotlinx.coroutines.Job())
            val d = Director(scope, GemmaBrain(talks, work, { true }, can = { Able(code = true) }), World(welcomed = true))
            var told = 0; val lines = mutableMapOf<Pair<Int, Int>, Int>()
            suspend fun until(minutes: Int, what: (World) -> Boolean) = withTimeout(minutes * 60_000L) {
                while (true) {
                    val w = d.world.value
                    w.chat.drop(told).forEach { log("${if (it.mine) "YOU " else "SEMA"}  ${it.text.replace("\n", " / ")}${if (it.chips.isEmpty()) "" else "  ${it.chips}"}") }; told = w.chat.size
                    for (j in w.jobs) for (s in j.steps) { val seen = lines[j.id to s.id] ?: 0; s.log.drop(seen).forEach { log("    ${s.title}: $it") }; lines[j.id to s.id] = s.log.size }
                    if (what(w)) break
                    delay(200)
                }
            }
            suspend fun toBuild(first: String, answers: List<String>): Item {
                var stuck = 0; val before = d.world.value.items.maxOfOrNull { it.id } ?: 0; val left = answers.toMutableList()
                d.say(first, d.world.value.projects.firstOrNull()?.id)
                while (true) {
                    until(90) { w -> w.chat.none { it.waiting } && (w.chat.last { !it.mine }.await != null || w.items.any { it.id > before && it.open } || w.jobs.any { it.paused }) }
                    val w = d.world.value; assertTrue("it stopped", w.jobs.none { it.paused })
                    val item = w.items.lastOrNull { it.id > before && it.open }
                    if (item?.kind == Kind.BUILD) return item
                    if (item?.kind == Kind.PLAN) {
                        w.job(item.jobId)!!.let { j -> log("PLAN  ${j.title}: ${j.plan}"); j.steps.forEach { log("      ${it.title} ${it.ownedPaths}: ${it.instructions}") } }
                        d.approve(item.id); until(1) { it.item(item.id)!!.outcome != null }; until(150) { x -> x.items.any { it.id > item.id && it.open } }; continue
                    }
                    if (item?.kind == Kind.STUCK) { log("STUCK ${item.title}. ${item.body}"); if (item.title == "It already does that") return item; if (++stuck > 2) error("It gave up: ${item.title}"); d.decide(item.id, item.options[0].label); until(150) { x -> x.items.any { it.id > item.id && it.open } }; continue }
                    val asked = w.chat.last { !it.mine }
                    d.say(if (asked.await == Await.BUILD) Fixed.BUILD_IT else left.removeFirstOrNull() ?: Fixed.JUST_BUILD, asked.projectId, replyTo = asked.id)
                    delay(300)
                }
            }
            try {
                val first = toBuild(case!!.ask, case.answers)
                log("BUILD ${first.sub} ${first.findings.map { it.text }}")
                File(first.webPreviewPath!!).copyRecursively(File(out, "app-first")); d.tried(first.id); d.keep(first.id)
                val second = toBuild(case.change, emptyList())
                if (second.kind == Kind.STUCK) return@runBlocking
                log("BUILD ${second.sub} ${second.findings.map { it.text }}"); File(out, "change.diff").writeText(second.diff)
                File(second.webPreviewPath!!).copyRecursively(File(out, "app-changed"))
            } finally { scope.cancel() }
        }
    }
}
