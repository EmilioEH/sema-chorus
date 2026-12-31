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

/** One button at a time: download Spark, start the test, share the result. Built with -Pspark. */
class SparkActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private val engine by lazy { Engine(applicationContext) }
    private val server by lazy { TalkerHolder(applicationContext) }
    private val spark = if (BuildConfig.EMULATOR) PRACTICE else SPARK
    private val qwen = MODELS.first { it.id == "9b-q4_0" }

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
            main.postDelayed({ refresh() }, "tick", 1000)
            if (actions.tag == d) return
            clear(); actions.tag = d
            button("Pause") { d.alive = false; val c = d.conn; thread { runCatching { c?.disconnect() } }; load = null; window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); refresh() }
            return
        }
        clear(); bar.visibility = View.GONE; bar.isIndeterminate = false
        val result = runCatching { JSONObject(saved.readText()) }.getOrNull()
        when {
            result != null -> {
                say("Share the result", before + "Tap Share and pick Claude, or copy it and paste it into your chat.")
                button("Share") { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, result.getString("share")), null)) }
                link("Copy it instead") { getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("Sema Spark Test", result.getString("share"))) }
                val lines = result.getJSONArray("lines")
                for (i in 0 until lines.length()) { output.addView(label(lines.getJSONArray(i).getString(0), 14f, dim = true, top = 14)); output.addView(label(lines.getJSONArray(i).getString(1), 18f)) }
                link("Run it again") { saved.delete(); note = ""; refresh() }
                if (fileOf(qwen).exists()) return
                val part = partOf(qwen).exists()
                link(if (part) "Go on with the second model" else "Add the second model, Qwen (${gb(qwen.bytes)}), and time how long the two take to change places") { download(qwen) }
            }
            fileOf(spark).exists() -> {
                say("Start the test", before + "Spark answers the same question about Cudo that it got in my tests. That takes about 10 minutes.\n\nClose your other apps first, Sema Chorus too. Then leave this screen open. If the phone gets too hot, the test stops by itself.")
                button("Start the test") { start() }
            }
            else -> {
                val part = partOf(spark).exists()
                say("Get the model", before + "Spark is the model that writes code. It's ${gb(spark.bytes)}." + if (metered()) "\n\nYou're on mobile data right now. Wi-Fi is better for this." else "")
                button(if (part) "Go on downloading" else "Download ${gb(spark.bytes)}") { download(spark) }
            }
        }
    }

    // ---------- the test ----------

    private fun memory() = ActivityManager.MemoryInfo().also { getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
    private fun freeMb() = (memory().availMem / 1_048_576).toInt()
    private fun battery(): Double? = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1)?.takeIf { it > 0 }?.let { it / 10.0 }
    private fun warmth() = getSystemService(PowerManager::class.java).currentThermalStatus

    /** Every second while something runs. Ends the test when the phone gets too hot. */
    private fun watch() {
        r = r.copy(lowestFreeMb = minOf(if (r.lowestFreeMb == 0) Int.MAX_VALUE else r.lowestFreeMb, freeMb()), warmest = maxOf(r.warmest, warmth()), batteryEnd = battery())
        if (!hot && tooHot(warmth(), battery())) { hot = true; halt() }
    }

    private fun halt() { val c = line; thread { runCatching { c?.disconnect() }; server.cancel(); engine.cancel() } }
    private val over get() = stop || hot

    private fun part(n: Int, title: String): Boolean {
        val since = SystemClock.elapsedRealtime()
        while (!over && warmth() >= VERY_HOT_PHONE && !BuildConfig.EMULATOR) { // too warm to go on right away
            if (SystemClock.elapsedRealtime() - since > 300_000) { hot = true; break }
            ui { say("Taking a break", "The phone is warm. The test goes on by itself when it has cooled down.") }
            Thread.sleep(2000); watch()
        }
        r = r.copy(waited = r.waited + ((SystemClock.elapsedRealtime() - since) / 1000).toInt())
        if (over) return false
        keep()
        ui { if (!over) { bar.progress = n * 1000 / PARTS; say("Testing, part $n of $PARTS", "$title.\n\nLeave this screen open.") } }
        return true
    }

    private fun keep() {
        val phone = "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}, app ${BuildConfig.VERSION_NAME}" + if (left) ", left the app during the test" else ""
        saved.writeText(JSONObject().put("share", sparkShare(r, phone, BuildConfig.ENGINE)).put("lines", org.json.JSONArray(sparkLines(r).map { org.json.JSONArray(listOf(it.first, it.second)) })).toString())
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

    private fun change(chip: Chip, seed: Int, question: JSONObject) {
        val began = SystemClock.elapsedRealtime()
        val reply = answer(withSeed(question.getJSONObject("write"), seed), 900)
        if (over) return
        val why = reply.exceptionOrNull()?.let { "it broke off: ${it.message}" } ?: whyUnusable(reply.getOrThrow().said, question.getJSONObject("files"))
        r = r.copy(changes = r.changes + Change(chip, seed, (SystemClock.elapsedRealtime() - began) / 1000.0, reply.getOrNull(), why, battery(), warmth()))
    }

    private fun start() {
        testing = true; stop = false; hot = false; left = false; note = ""
        engine.reset(); server.reset(); saved.delete(); going.writeText("")
        r = SparkResults(totalMb = (memory().totalMem / 1_048_576).toInt(), freeAtStartMb = freeMb(), batteryStart = battery())
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        clear(); bar.visibility = View.VISIBLE; bar.isIndeterminate = false; bar.progress = 0
        button("Stop") { stop = true; clear(); say("Stopping", "One moment."); halt() }
        thread {
            runCatching(::run).onFailure { problem("The app", it.toString()) }
            runCatching { server.stop() }
            if (hot) r = r.copy(ended = "The phone got too hot, so the test stopped by itself. Let it cool down.")
            else if (stop) r = r.copy(ended = "You stopped it.")
            keep(); going.delete(); testing = false
            ui { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); refresh() }
        }
    }

    private fun run() {
        val question = JSONObject(assets.open("question.json").bufferedReader().readText())
        if (!part(1, "Looking for the chips")) return
        val look = engine.run(LOOK, ::watch)
        val names = parseDevices(look.out)
        r = r.copy(found = names.keys)
        if (Chip.AI !in names) problem("AI chip", chipLog(look))
        sparkBench(fileOf(spark).path, names).forEachIndexed { i, step ->
            if (!part(2 + i, step.title)) return
            val e = engine.run(step, ::watch)
            if (over) return
            r = r.copy(readings = r.readings + parseBench(e.out, step))
            if (!e.ok) problem(step.title, whyFailed(e))
        }
        if (Chip.AI in names) {
            if (!part(6, "Waking Spark on the AI chip")) return
            if (ready(spark, Chip.AI, names, "Spark wakes up")) for (seed in 1..3) {
                if (!part(6 + seed, "Spark writes a real change to Cudo, $seed of 3")) return
                change(Chip.AI, seed, question)
            }
        }
        if (over) return
        if (r.changes.none { it.problem == null }) { // the processor can do it too, only slower
            if (!part(10, "The same on the processor")) return
            if (ready(spark, Chip.PROCESSOR, names, "Spark wakes up on the processor")) change(Chip.PROCESSOR, 1, question)
        }
        if (over || !fileOf(qwen).exists() || Chip.AI !in names) return
        if (!part(11, "Qwen takes over")) return
        if (ready(qwen, Chip.AI, names, "Qwen takes over")) {
            val began = SystemClock.elapsedRealtime()
            val p = answer(withSeed(question.getJSONObject("point"), 1), 600)
            p.onSuccess { r = r.copy(pointed = "${if (pointedRight(it.said, question.getJSONArray("right_ways"))) "right" else "wrong"}, ${(SystemClock.elapsedRealtime() - began) / 1000} s, read ${it.read} at ${it.readSpeed.toInt()}, wrote ${it.wrote} at ${"%.1f".format(java.util.Locale.US, it.writeSpeed)}: ${it.said.take(200)}") }
                .onFailure { if (!over) problem("Qwen points", it.message ?: "$it") }
        }
        if (!part(12, "Spark takes over again")) return
        ready(spark, Chip.AI, names, "Spark takes over again")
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

    private companion object { const val PARTS = 12 }
}
