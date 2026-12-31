package com.emilioeh.semachorus.speedtest

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Paint
import android.graphics.Typeface
import android.net.ConnectivityManager
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

/** One button at a time: download Qwen, start the test, share the result. Built with -Pspark. */
class SparkActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private val engine by lazy { Engine(applicationContext) }
    private val server by lazy { TalkerHolder(applicationContext) }
    private val spark = SPARK
    private val qwen = if (BuildConfig.EMULATOR) PRACTICE else MODELS.first { it.id == "9b-q4_0" }

    private lateinit var headline: TextView
    private lateinit var status: TextView
    private lateinit var bar: ProgressBar
    private lateinit var actions: LinearLayout
    private lateinit var output: LinearLayout

    private class Load(val model: Model) { @Volatile var alive = true; @Volatile var bytes = 0L; @Volatile var net = Net.WAITING_TO_START; @Volatile var conn: HttpURLConnection? = null; val pace = Pace() }
    @Volatile private var load: Load? = null
    @Volatile private var testing = false
    @Volatile private var stop = false
    @Volatile private var hot = false
    @Volatile private var line: HttpURLConnection? = null
    private var note = ""
    private var left = false
    @Volatile private var r = SparkResults()

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val page = column().apply { setPadding(dp(20), dp(20), dp(20), dp(40)) }
        page.addView(label("Sema Spark Test", 28f, bold = true))
        headline = label("", 22f, bold = true, top = 18)
        status = label("", 17f)
        bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 1000; setPadding(0, dp(12), 0, dp(4)) }
        actions = column(); output = column()
        for (v in listOf(headline, status, bar, actions, output)) page.addView(v)
        val wide = LinearLayout(this).apply { gravity = Gravity.CENTER_HORIZONTAL }
        wide.addView(page, LinearLayout.LayoutParams(minOf(resources.displayMetrics.widthPixels, dp(640)), -2))
        val scroll = ScrollView(this).apply { addView(wide); clipToPadding = false }
        scroll.setOnApplyWindowInsetsListener { v, insets ->
            val i = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            v.setPadding(i.left, i.top, i.right, i.bottom); insets
        }
        scroll.addOnLayoutChangeListener { v, l, _, rr, _, ol, _, or, _ ->
            if (rr - l != or - ol) v.post { page.layoutParams = (page.layoutParams as LinearLayout.LayoutParams).apply { width = minOf(rr - l - v.paddingLeft - v.paddingRight, dp(640)) } }
        }
        setContentView(scroll)
        val night = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val bars = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.insetsController?.setSystemBarsAppearance(if (night) 0 else bars, bars)
        if (going.exists()) { going.delete(); note = "The last test was cut off because the app was closed. This is what it had by then." }
        refresh()
    }

    override fun onStop() { super.onStop(); if (testing) left = true }
    override fun onDestroy() {
        super.onDestroy(); main.removeCallbacksAndMessages(null)
        if (isFinishing) { load?.let { it.alive = false; val c = it.conn; thread { runCatching { c?.disconnect() } } }; stop = true; thread { server.cancel(); engine.cancel() } }
    }

    private val going by lazy { File(filesDir, "going") }
    private val saved by lazy { File(filesDir, "result.json") }
    private fun fileOf(m: Model) = File(getExternalFilesDir(null), "checked-${m.file}")
    private fun partOf(m: Model) = File(getExternalFilesDir(null), "${m.file}.part")

    // ---------- the download ----------

    private fun metered() = getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered

    private fun download(m: Model) {
        val have = partOf(m).let { if (it.exists()) it.length() else 0L }
        val free = getExternalFilesDir(null)!!.usableSpace
        if (free < m.bytes - have + 1_000_000_000) { note = "There isn't enough space. It needs ${gb(m.bytes - have + 1_000_000_000)}, and ${gb(free)} is free."; refresh(); return }
        val job = Load(m).also { load = it; it.bytes = have }
        note = ""
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        refresh()
        thread {
            val end = directDownload(m.url, partOf(m), m.bytes, { job.alive }, { b, n -> job.bytes = b; job.net = n }, { job.conn = it })
            if (!job.alive) return@thread
            val why = when {
                end is DirectResult.Failed -> "The download broke off. What's there is kept. Tap the button to go on."
                sha256(partOf(m)) == m.sha256 && partOf(m).renameTo(fileOf(m)) -> ""
                else -> { partOf(m).delete(); "The file arrived damaged, so it has to be downloaded again." }
            }
            ui { if (load === job) { load = null; note = why; if (!testing) window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); refresh() } }
        }
    }

    // ---------- the screen ----------

    private fun refresh() {
        main.removeCallbacksAndMessages("tick")
        if (testing) return
        val before = if (note.isEmpty()) "" else "$note\n\n"
        load?.let { d ->
            val done = d.bytes >= d.model.bytes
            say("Downloading ${d.model.title}", if (done) "Checking that it arrived whole." else
                downloadText(ModelState.Downloading(d.bytes, d.net), d.model.bytes, d.pace.secondsLeft(SystemClock.elapsedRealtime(), d.bytes, d.model.bytes)) + "\n\nLeave this screen open until it's finished.")
            bar.visibility = View.VISIBLE; bar.isIndeterminate = done; bar.progress = (d.bytes * 1000 / d.model.bytes).toInt()
            main.postDelayed({ refresh() }, "tick", 2000)
            if (actions.tag == d) return
            clear(); actions.tag = d
            button("Pause") { d.alive = false; val c = d.conn; thread { runCatching { c?.disconnect() } }; load = null; window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); refresh() }
            return
        }
        clear(); bar.visibility = View.GONE; bar.isIndeterminate = false
        val result = runCatching { JSONObject(saved.readText()) }.getOrNull()?.takeIf { it.optString("version") == BuildConfig.VERSION_NAME } // one from an older test says nothing about this one
        when {
            result != null -> {
                say("Share the result", before + "Tap Share and pick Claude, or copy it and paste it into your chat.")
                button("Share") { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, result.getString("share")), null)) }
                link("Copy it instead") { getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("Sema Spark Test", result.getString("share"))) }
                val lines = result.getJSONArray("lines")
                for (i in 0 until lines.length()) { output.addView(label(lines.getJSONArray(i).getString(0), 14f, dim = true, top = 14)); output.addView(label(lines.getJSONArray(i).getString(1), 18f)) }
                link("Run it again") { saved.delete(); note = ""; refresh() }
                if (!fileOf(qwen).exists()) link(if (partOf(qwen).exists()) "Go on downloading Qwen" else "Download Qwen, ${gb(qwen.bytes)}") { download(qwen) }
            }
            fileOf(qwen).exists() -> {
                say("Ready to test", before + "Qwen gets every question of one whole change to Cudo, the map pill" + (if (fileOf(spark).exists()) ", and then Spark gets the same ones" else "") +
                    ". There are breaks in between so the phone can cool, so it can take half an hour.\n\nClose your other apps first, Sema Chorus too, and don't charge the phone meanwhile. Then leave this screen open. If the phone gets too hot, the test stops by itself.")
                button("Start the test") { start() }
            }
            else -> {
                val part = partOf(qwen).exists()
                say("Get Qwen", before + "Qwen is the model that built the map pill in my tests. It's ${gb(qwen.bytes)}. If you have it in Sema Chorus already, this app still needs its own copy, because Android keeps the files of apps apart." +
                    if (metered()) "\n\nYou're on mobile data right now. Wi-Fi is better for this." else "")
                button(if (part) "Go on downloading" else "Download ${gb(qwen.bytes)}") { download(qwen) }
                if (fileOf(spark).exists()) link("Test only Spark for now, it's here already") { start() }
            }
        }
    }

    // ---------- the test ----------

    private fun memory() = ActivityManager.MemoryInfo().also { getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
    private fun freeMb() = (memory().availMem / 1_048_576).toInt()
    private fun battery(): Double? = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1)?.takeIf { it > 0 }?.let { it / 10.0 }
    private fun warmth() = getSystemService(PowerManager::class.java).currentThermalStatus

    /** How close the phone is to very hot in ten seconds, 1.0 is there. Null when it doesn't say. */
    private fun room(): Float? = runCatching { getSystemService(PowerManager::class.java).getThermalHeadroom(10) }.getOrNull()?.takeIf { !it.isNaN() }

    @Volatile private var veryHot = false // since the last break
    @Volatile private var holds = "" // the model that is loaded

    /** Every second while something runs. Ends the test when the phone gets too hot. */
    private fun watch() {
        val w = warmth()
        if (w >= VERY_HOT_PHONE) veryHot = true
        if (holds.isNotEmpty()) r = r.copy(lowestFreeMb = r.lowestFreeMb + (holds to minOf(r.lowestFreeMb[holds] ?: Int.MAX_VALUE, freeMb())))
        r = r.copy(warmest = maxOf(r.warmest, w), batteryEnd = battery())
        if (!hot && tooHot(w, battery())) { hot = true; halt() }
    }

    private fun halt() { val c = line; thread { runCatching { c?.disconnect() }; server.cancel(); engine.cancel() } }
    private val over get() = stop || hot

    /** The time in which GitHub builds the app, and longer when the phone has to cool down. Returns the seconds on top, or null when the test is over. */
    private fun rest(least: Long): Int? {
        val since = SystemClock.elapsedRealtime(); fun gone() = SystemClock.elapsedRealtime() - since
        while (!over && !BuildConfig.EMULATOR && (gone() < least || !mayGoOn(warmth(), veryHot))) {
            if (gone() > 900_000) { r = r.copy(ended = "The phone didn't cool down within 15 minutes."); stop = true; break }
            ui { if (!over) say("Taking a break", if (gone() < least) "In a real change, GitHub builds the app now and the phone rests. The test goes on by itself." else "The phone is warm. The test goes on by itself when it has cooled down.") }
            Thread.sleep(1000); watch()
        }
        veryHot = false
        return if (over) null else ((gone() - least) / 1000).toInt().coerceAtLeast(0)
    }

    private fun tell(n: Int, of: Int, title: String) { keep(); ui { if (!over) { bar.progress = n * 1000 / of; say("Testing, part ${n + 1} of $of", "$title.\n\nLeave this screen open.") } } }

    private fun keep() {
        val phone = "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}, app ${BuildConfig.VERSION_NAME}" + if (left) ", left the app during the test" else ""
        saved.writeText(JSONObject().put("version", BuildConfig.VERSION_NAME).put("share", sparkShare(r, phone, BuildConfig.ENGINE)).put("lines", org.json.JSONArray(sparkLines(r).map { org.json.JSONArray(listOf(it.first, it.second)) })).toString())
    }

    private fun problem(what: String, why: String) { r = r.copy(problems = r.problems + (what to why.take(300))) }

    /** Loads a model into the server. True when it is there. */
    private fun ready(m: Model, chip: Chip, names: Map<Chip, String>, what: String): Boolean = when (val s = server.startServer(serverStep(fileOf(m).path, what, chip, names.getValue(chip)), PORT, ::watch)) {
        is TalkerStart.Loaded -> { r = r.copy(turns = r.turns + Turn(what, s.seconds)); true }
        is TalkerStart.Failed -> { problem(what, s.why); false }
        TalkerStart.Cancelled -> false
    }

    /** Asks the server and keeps an eye on heat and memory meanwhile. */
    private fun answer(body: String, seconds: Int): Result<Reply> {
        val got = AtomicReference<Result<Reply>?>(null)
        thread { got.set(runCatching { readReply(ask(body, seconds, { line = it })) }) }
        while (got.get() == null) { Thread.sleep(1000); watch() }
        line = null
        return got.get()!!
    }

    private fun start() {
        testing = true; stop = false; hot = false; left = false; veryHot = false; holds = ""; note = ""
        engine.reset(); server.reset(); saved.delete(); going.writeText("")
        r = SparkResults(totalMb = (memory().totalMem / 1_048_576).toInt(), freeAtStartMb = freeMb(), batteryStart = battery())
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        clear(); bar.visibility = View.VISIBLE; bar.isIndeterminate = false; bar.progress = 0
        button("Stop") { stop = true; clear(); say("Stopping", "One moment."); halt() }
        thread {
            runCatching(::run).onFailure { problem("The app", it.toString()) }
            runCatching { server.stop() }
            if (hot) r = r.copy(ended = "The phone got too hot, so the test stopped by itself. Let it cool down.")
            else if (stop && r.ended.isEmpty()) r = r.copy(ended = "You stopped it.")
            keep(); going.delete(); testing = false
            ui { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); refresh() }
        }
    }

    private fun run() {
        val questions = JSONObject(assets.open("question.json").bufferedReader().readText()).getJSONArray("questions").let { q -> (0 until q.length()).map { q.getJSONObject(it) } }
        // Spark never has to find reasons, that is always Qwen's part.
        val work = listOf(Triple(qwen, "Qwen", "qwen"), Triple(spark, "Spark", "spark")).filter { fileOf(it.first).exists() }.map { it to questions.filter { q -> it.third == "qwen" || !q.optBoolean("json") } }
        val all = work.sumOf { it.second.size } + 1; var n = 0
        r = r.copy(asked = work.associate { (m, q) -> m.second to q.size })
        tell(0, all, "Looking for the AI chip")
        val look = engine.run(LOOK, ::watch)
        val names = parseDevices(look.out)
        if (Chip.AI !in names) { problem("AI chip", chipLog(look)); return }
        for ((m, mine) in work) {
            rest(0) ?: return
            tell(n, all, "Waking ${m.second}"); holds = m.second
            if (!ready(m.first, Chip.AI, names, "${m.second} wakes up")) { if (over) return; n += mine.size; continue }
            for ((i, q) in mine.withIndex()) {
                val rested = rest(if (i == 0) 0 else 30_000) ?: return
                tell(++n, all, "${m.second} works on the map pill, question ${i + 1} of ${mine.size}")
                val before = warmth(); val room = room(); val began = SystemClock.elapsedRealtime()
                val reply = answer(bodyFor(q, m.third), 900)
                if (over) return
                val why = reply.exceptionOrNull()?.let { "it broke off: ${it.message}" } ?: whyUnusable(reply.getOrThrow().said, q)
                r = r.copy(answers = r.answers + Worked(m.second, q.getString("name"), (SystemClock.elapsedRealtime() - began) / 1000.0, reply.getOrNull(), why, rested, before, warmth(), battery(), room))
                keep()
            }
        }
    }

    // ---------- small helpers ----------

    private fun ui(block: () -> Unit) = main.post { if (!isDestroyed) block() }
    private fun say(title: String, text: String) { headline.text = title; status.text = text }
    private fun clear() { actions.tag = null; actions.removeAllViews(); output.removeAllViews() }
    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun button(text: String, click: () -> Unit) = Button(this).apply {
        this.text = text; isAllCaps = false; textSize = 17f; minHeight = dp(56); setOnClickListener { click() }
        actions.addView(this, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) }) }
    private fun link(text: String, click: () -> Unit) = TextView(this).apply {
        this.text = text; textSize = 16f; minHeight = dp(48); gravity = Gravity.CENTER_VERTICAL
        paintFlags = paintFlags or Paint.UNDERLINE_TEXT_FLAG; isClickable = true; setOnClickListener { click() }
        output.addView(this, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) }) }
    private fun label(text: String, size: Float, bold: Boolean = false, dim: Boolean = false, top: Int = 6) = TextView(this).apply {
        this.text = text; textSize = size; if (bold) typeface = Typeface.DEFAULT_BOLD; if (dim) alpha = 0.7f; setPadding(0, dp(top), 0, dp(4)) }
}
