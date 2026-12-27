package com.emilioeh.semachorus.speedtest

import android.app.Activity
import android.app.ActivityManager
import android.app.DownloadManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Paint
import android.graphics.Typeface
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
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import kotlin.concurrent.thread

private const val DOWNLOADING = "downloading"

class MainActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("speedtest", Context.MODE_PRIVATE) }
    private val downloads by lazy { getSystemService(DownloadManager::class.java) }
    private val engine by lazy { Engine(applicationContext) }

    private lateinit var headline: TextView
    private lateinit var status: TextView
    private lateinit var bar: ProgressBar
    private lateinit var actions: LinearLayout
    private lateinit var output: LinearLayout
    private lateinit var more: LinearLayout
    private lateinit var scroll: ScrollView

    @Volatile private var running = false
    @Volatile private var checking = false
    @Volatile private var leftTheApp = false
    private var pace = Pace()
    private var note = "" // what happened just before, like a stopped test
    private var pickerOpen = false
    @Volatile private var stop = false
    private class DirectJob(
        val modelId: String,
        @Volatile var alive: Boolean = true,
        @Volatile var net: Net = Net.WAITING_TO_START,
        @Volatile var bytes: Long = 0L,
        @Volatile var reason: Int = 0,
        @Volatile var conn: HttpURLConnection? = null,
    )
    @Volatile private var direct: DirectJob? = null
    private val models = if (BuildConfig.EMULATOR) listOf(PRACTICE) + MODELS else MODELS
    private var model = models[0]

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        model = models.firstOrNull { it.id == prefs.getString("model", null) } ?: models[0]
        if (prefs.getBoolean("testing", false)) {
            prefs.edit().remove("testing").apply()
            note = "The last test was cut off because the app was closed. Nothing is broken. Run it again and leave the screen open."
        }
        val page = column().apply { setPadding(dp(20), dp(20), dp(20), dp(40)) }
        page.addView(label("Sema Test", 28f, bold = true))
        page.addView(label("Finds out which of this phone's chips Sema can use, and how well.", 16f, dim = true))
        headline = label("", 22f, bold = true, top = 28)
        status = label("", 17f)
        bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 1000; setPadding(0, dp(12), 0, dp(4)) }
        actions = column(); output = column(); more = column()
        for (v in listOf(headline, status, bar, actions, output, more)) page.addView(v)

        val wide = LinearLayout(this).apply { gravity = Gravity.CENTER_HORIZONTAL }
        wide.addView(page, LinearLayout.LayoutParams(minOf(resources.displayMetrics.widthPixels, dp(640)), -2))
        scroll = ScrollView(this).apply { addView(wide); clipToPadding = false }
        scroll.setOnApplyWindowInsetsListener { v, insets ->
            val i = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            v.setPadding(i.left, i.top, i.right, i.bottom); insets
        }
        // Folding and unfolding changes the width, so follow it.
        scroll.addOnLayoutChangeListener { v, l, _, r, _, ol, _, or, _ ->
            if (r - l != or - ol) v.post {
                page.layoutParams = (page.layoutParams as LinearLayout.LayoutParams).apply { width = minOf(r - l - v.paddingLeft - v.paddingRight, dp(640)) }
            }
        }
        setContentView(scroll)
        // Dark clock and battery icons on a light page.
        val night = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val bars = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.insetsController?.setSystemBarsAppearance(if (night) 0 else bars, bars)
        refresh()
    }

    override fun onResume() { super.onResume(); refresh() }
    override fun onStop() { super.onStop(); if (running) leftTheApp = true }
    override fun onDestroy() { super.onDestroy(); main.removeCallbacksAndMessages(null); if (isFinishing) { cancelDirect(); engine.cancel() } }

    // ---------- the model file ----------

    /** The real name is only given to a file that arrived whole and was checked. See Download.kt. */
    private fun fileOf(m: Model) = File(getExternalFilesDir(null), "checked-${m.file}")
    private fun partOf(m: Model) = File(getExternalFilesDir(null), "${m.file}.part")

    private fun stateOf(m: Model): ModelState {
        if (fileOf(m).exists()) return ModelState.Ready
        val bad = prefs.getBoolean("bad-${m.id}", false)
        val d = direct?.takeIf { it.modelId == m.id }
        if (d != null) return modelState(false, d.net, d.bytes, bad, d.reason)
        val id = prefs.getLong("download-${m.id}", -1).takeIf { it >= 0 } ?: return modelState(false, null, 0, bad)
        downloads.query(DownloadManager.Query().setFilterById(id)).use { c ->
            if (!c.moveToFirst()) return modelState(false, Net.GONE, 0, bad)
            fun int(name: String) = c.getInt(c.getColumnIndexOrThrow(name))
            val reason = int(DownloadManager.COLUMN_REASON)
            val net = when (int(DownloadManager.COLUMN_STATUS)) {
                DownloadManager.STATUS_SUCCESSFUL -> Net.SUCCEEDED
                DownloadManager.STATUS_FAILED -> Net.FAILED
                DownloadManager.STATUS_RUNNING -> Net.RUNNING
                DownloadManager.STATUS_PAUSED -> if (reason == DownloadManager.PAUSED_WAITING_TO_RETRY) Net.RETRYING else Net.WAITING_FOR_WIFI
                else -> Net.WAITING_TO_START
            }
            val bytes = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)).coerceAtLeast(0)
            return modelState(false, net, bytes, bad, reason)
        }
    }

    private fun startDownload(m: Model) {
        remove(m)
        val space = getExternalFilesDir(null)!!.usableSpace
        if (space < m.bytes + 1_000_000_000) {
            note = "There isn't enough free space. It needs ${gb(m.bytes + 1_000_000_000)}, and ${gb(space)} is free. Free some up, then tap Download again."
            refresh(); return
        }
        val id = downloads.enqueue(DownloadManager.Request(android.net.Uri.parse(m.url))
            .setTitle("Sema Test: the AI model").setAllowedOverMetered(BuildConfig.EMULATOR)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
            .setDestinationInExternalFilesDir(this, null, partOf(m).name))
        prefs.edit().putLong("download-${m.id}", id).apply()
        pace = Pace(); note = ""
        refresh()
    }

    private fun cancelDirect() {
        val job = direct ?: return
        job.alive = false
        direct = null
        val c = job.conn
        job.conn = null
        if (c != null) thread { runCatching { c.disconnect() } }
        if (!running) window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun startMobileDownload(m: Model) {
        remove(m)
        val space = getExternalFilesDir(null)!!.usableSpace
        if (space < m.bytes + 1_000_000_000) {
            note = "There isn't enough free space. It needs ${gb(m.bytes + 1_000_000_000)}, and ${gb(space)} is free. Free some up, then tap Download again."
            refresh(); return
        }
        val job = DirectJob(m.id)
        direct = job
        pace = Pace(); note = ""
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        refresh()
        thread {
            val res = directDownload(
                url = m.url,
                part = partOf(m),
                totalBytes = m.bytes,
                alive = { job.alive },
                onState = { bytes, net ->
                    job.bytes = bytes
                    job.net = net
                },
                onOpen = { c -> job.conn = c },
            )
            if (!job.alive) return@thread
            when (res) {
                DirectResult.Done -> job.net = Net.SUCCEEDED
                is DirectResult.Failed -> { job.reason = res.code; job.net = Net.FAILED }
                DirectResult.Cancelled -> return@thread
            }
            ui {
                if (direct === job) {
                    if (!running) window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    refresh()
                }
            }
        }
    }

    /** Forgets the download and deletes the file, finished or not. */
    private fun remove(m: Model) {
        if (direct?.modelId == m.id) cancelDirect()
        prefs.getLong("download-${m.id}", -1).takeIf { it >= 0 }?.let { downloads.remove(it) }
        prefs.edit().remove("download-${m.id}").remove("bad-${m.id}").apply()
        partOf(m).delete(); fileOf(m).delete()
    }

    private fun check(m: Model) {
        if (checking) return
        checking = true
        thread {
            val part = partOf(m)
            val good = runCatching { part.length() == m.bytes && sha256(part) == m.sha256 && part.renameTo(fileOf(m)) }.getOrDefault(false)
            main.post {
                checking = false
                if (good) { if (direct?.modelId == m.id) direct = null }
                else { remove(m); prefs.edit().putBoolean("bad-${m.id}", true).apply() }
                if (!isDestroyed) refresh()
            }
        }
    }

    // ---------- the screen ----------

    /** One thing to do at a time: get the model, run the test, send the results. */
    private fun refresh() {
        main.removeCallbacksAndMessages("tick")
        if (running) return
        val m = model
        val state = stateOf(m)
        val isMobile = direct?.modelId == m.id && direct?.net != Net.FAILED
        val offerMobile = state is ModelState.Downloading && !isMobile &&
            (state.net == Net.WAITING_TO_START || state.net == Net.WAITING_FOR_WIFI)
        val downloadingTag = "$DOWNLOADING-$offerMobile"
        if (state is ModelState.Downloading) {
            // Only the words and the bar change while it downloads. A button that is replaced can miss a tap.
            val footer = when {
                isMobile -> "\n\nDownloading over mobile data. Keep this screen open until it finishes."
                offerMobile && state.net == Net.WAITING_TO_START -> "\n\nWaiting for Wi-Fi. Connect to Wi-Fi, or tap below to use mobile data instead."
                else -> "\n\nThere's nothing to do yet. The test button shows up here when the download is finished."
            }
            say("Step 1 of 3: downloading", downloadText(state, m.bytes, pace.secondsLeft(SystemClock.elapsedRealtime(), state.bytes, m.bytes)) + footer)
            bar.progress = (state.bytes * 1000 / m.bytes).toInt()
            main.postDelayed({ refresh() }, "tick", 2000)
            if (actions.tag == downloadingTag) return
        }
        actions.tag = if (state is ModelState.Downloading) downloadingTag else null
        actions.removeAllViews(); output.removeAllViews(); more.removeAllViews()
        bar.visibility = View.GONE
        bar.isIndeterminate = false
        val before = if (note.isEmpty()) "" else "$note\n\n"
        when (state) {
            ModelState.Missing -> {
                say("Step 1 of 3: get the AI model", before + "The test needs a ${gb(m.bytes)} file. Wi-Fi is best, or you can use mobile data (5G / LTE).")
                button(actions, "Download ${gb(m.bytes)} (Wi-Fi)") { startDownload(m) }
                link(more, "Use mobile data (5G / LTE) instead (${gb(m.bytes)})") { startMobileDownload(m) }
                modelPicker()
            }
            is ModelState.Broken -> {
                say("The download didn't work", before + state.why)
                button(actions, "Download it again (Wi-Fi)") { startDownload(m) }
                link(more, "Use mobile data (5G / LTE) instead (${gb(m.bytes)})") { startMobileDownload(m) }
                modelPicker()
            }
            is ModelState.Downloading -> {
                bar.visibility = View.VISIBLE
                if (offerMobile) button(actions, "Download over mobile data (5G / LTE)") { startMobileDownload(m) }
                button(actions, "Cancel the download") { remove(m); note = "You cancelled the download."; refresh() }
            }
            ModelState.Checking -> {
                say("Step 1 of 3: checking the file", "The download is finished. Making sure it arrived whole. This takes a few seconds.")
                bar.visibility = View.VISIBLE
                bar.isIndeterminate = true
                check(m)
            }
            ModelState.Ready -> {
                val last = lastResults()
                if (last == null) {
                    say("Step 2 of 3: run the test", before + "The model is on your phone. The test asks each chip the same questions and compares the answers. It takes about 5 minutes.\n\nFirst close other apps. Then leave this screen open until it's finished.")
                    button(actions, "Run the test") { checkAnswers(m) }
                    link(more, "Run the speed test again (about 10 minutes)") { measureSpeed(m, heat = false) }
                    link(more, "Delete the model") { remove(m); note = ""; refresh() }
                } else showEnd(m, last)
            }
        }
    }

    private fun showEnd(m: Model, last: Saved) {
        say("Step 3 of 3: send the results", "${last.headline}. ${last.next}")
        val copy = button(actions, "Copy the results") {}
        copy.setOnClickListener {
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Sema Test", last.share))
            copy.text = "Copied. Now paste it into your Sema chat"
        }
        button(actions, "Share them another way") {
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, last.share), null))
        }
        output.addView(label("Results", 20f, bold = true, top = 28))
        for ((title, text) in last.lines) {
            output.addView(label(title, 14f, dim = true, top = 14))
            output.addView(label(text, 18f))
        }
        more.addView(label("More", 20f, bold = true, top = 28))
        link(more, "Run the answer test again") { checkAnswers(m) }
        link(more, "Run the speed test (about 10 minutes)") { measureSpeed(m, heat = false) }
        link(more, "Run the speed test with 10 more minutes of steady work") { measureSpeed(m, heat = true) }
        link(more, "Delete the model from this phone") { remove(m); note = ""; refresh() }
        modelPicker()
    }

    /** Most people never need this, so it stays closed until it is tapped. */
    private fun modelPicker() {
        if (!pickerOpen) { link(more, "Use a different model") { pickerOpen = true; refresh() }; return }
        val group = RadioGroup(this)
        for (m in models) group.addView(RadioButton(this).apply {
            id = View.generateViewId()
            text = "${m.title}\n${m.note}"
            textSize = 16f
            minHeight = dp(56)
            isChecked = m == model
            setOnClickListener { if (direct?.net == Net.FAILED) cancelDirect(); model = m; note = ""; saved.delete(); pickerOpen = false; prefs.edit().putString("model", m.id).apply(); refresh() }
        })
        more.addView(group)
    }

    // ---------- the last results, kept so that closing the app doesn't lose them ----------

    private class Saved(val headline: String, val next: String, val share: String, val lines: List<Pair<String, String>>)
    private val saved by lazy { File(filesDir, "last-results.json") }

    private fun save(ending: Pair<String, String>, lines: List<Pair<String, String>>, share: String) {
        saved.writeText(JSONObject().put("headline", ending.first).put("next", ending.second).put("share", share)
            .put("lines", JSONArray(lines.map { JSONArray(listOf(it.first, it.second)) })).toString())
    }

    private fun phone() = "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}, app ${BuildConfig.VERSION_NAME}" +
        if (leftTheApp) ", left the app during the test" else ""

    private fun lastResults(): Saved? = runCatching {
        val j = JSONObject(saved.readText())
        val lines = j.getJSONArray("lines")
        Saved(j.getString("headline"), j.getString("next"), j.getString("share"),
            (0 until lines.length()).map { lines.getJSONArray(it).getString(0) to lines.getJSONArray(it).getString(1) })
    }.getOrNull()

    // ---------- the test ----------

    private fun freeMb(): Int = ActivityManager.MemoryInfo().also { getSystemService(ActivityManager::class.java).getMemoryInfo(it) }.let { (it.availMem / 1_048_576).toInt() }
    private fun batteryHeat(): Double? = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        ?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1)?.takeIf { it > 0 }?.let { it / 10.0 }
    private fun warmth(): Int = getSystemService(PowerManager::class.java).currentThermalStatus

    /** Shows only the progress while `work` runs, then whatever it saved. */
    private fun start(work: () -> Unit) {
        running = true
        leftTheApp = false
        stop = false
        note = ""
        saved.delete()
        engine.reset()
        main.removeCallbacksAndMessages("tick")
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        for (v in listOf(actions, output, more)) v.removeAllViews()
        actions.tag = null
        scroll.scrollTo(0, 0)
        prefs.edit().putBoolean("testing", true).apply()
        button(actions, "Stop the test") { stop = true; say("Stopping the test", "One moment."); actions.removeAllViews(); thread { engine.cancel() } }
        bar.visibility = View.VISIBLE
        bar.progress = 0
        thread {
            val broke = runCatching(work).exceptionOrNull()
            if (stop) note = STOPPED
            else if (broke != null) note = "Something went wrong in the app: $broke. Please tell Claude in your Sema chat."
            prefs.edit().remove("testing").apply()
            running = false
            ui {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                refresh()
                scroll.scrollTo(0, 0)
            }
        }
    }

    /** Runs one step and shows it. Null means the person stopped the test. */
    private fun perform(step: Step, part: Int, parts: Int, everySecond: () -> Unit = {}): Ended? {
        if (warmth() >= PowerManager.THERMAL_STATUS_SEVERE) {
            ui { if (!stop) say("Step 2 of 3: letting the phone cool down", "The phone is hot, so the test is taking a break. It carries on by itself.") }
            while (!stop && warmth() >= PowerManager.THERMAL_STATUS_MODERATE) Thread.sleep(3000)
        }
        if (stop) return null
        ui { if (!stop) {
            bar.progress = part * 1000 / maxOf(11, parts + 1)
            say("Step 2 of 3: testing", (if (part == 0) "${step.title}." else "Part $part of $parts. ${step.title}.") +
                "\n\nLeave this screen open. It tells you when it's finished.")
        } }
        val e = engine.run(step, everySecond)
        return if (stop) null else e
    }

    private fun checkAnswers(m: Model) = start {
        val built = assets.open("answers.json").bufferedReader().readText()
        val online = if (BuildConfig.EMULATOR) null else newerQuestions()
        val test = parseAnswerTest(online ?: built)
        val look = perform(LOOK, 0, 1) ?: return@start
        val names = parseDevices(look.out)
        val plan = answerPlan(test, fileOf(m).path, { File(cacheDir, "question-${it.id}.txt").path }, names)
        for (q in test.questions) File(cacheDir, "question-${q.id}.txt").writeText(q.prompt)
        val all = mutableListOf<Answer>()
        // A short rest lets the chip give its memory back. On the emulator every step fails at once, so go slower there.
        val rest = if (BuildConfig.EMULATOR) 5000L else 1500L
        plan.forEachIndexed { i, (setting, question, step) ->
            Thread.sleep(rest)
            val began = SystemClock.elapsedRealtime()
            val e = perform(step, i + 1, plan.size) ?: return@start
            val (read, write) = engineSpeeds(e.err)
            all += Answer(setting, question, e.out, (SystemClock.elapsedRealtime() - began) / 1000.0, if (e.ok) null else whyFailed(e), read, write)
        }
        val about = "${phone()}, ${m.title}, engine ${BuildConfig.ENGINE}, questions ${test.version}${if (online == null) " (built in)" else ""}" +
            if (Chip.AI in names) "" else "\nAI chip not found: ${chipLog(look)}"
        save(answerEnding(all, leftTheApp), answerLines(all, names.keys), answerShare(all, names.keys, about))
    }

    /** The question list in the repo, if it can be read and holds only what it may. */
    private fun newerQuestions(): String? = runCatching {
        val c = java.net.URI("https://raw.githubusercontent.com/EmilioEH/sema-chorus/main/speedtest/answers/answers.json").toURL().openConnection()
        c.connectTimeout = 6000; c.readTimeout = 6000
        c.getInputStream().bufferedReader().use { it.readText() }.also { parseAnswerTest(it) }
    }.getOrNull()

    private fun measureSpeed(m: Model, heat: Boolean) = start {
        val prompt = File(cacheDir, "prompt.txt").apply { writeText(factPrompt()) }
        var r = Results(m.title, batteryStart = batteryHeat())
        val steps = mutableListOf(LOOK)
        var names = emptyMap<Chip, String>()
        var i = 0
        while (i < steps.size) {
            val step = steps[i]
            val before = freeMb()
            var lowest = before
            var warmest = r.warmest
            val e = perform(step, i, steps.size - 1) { lowest = minOf(lowest, freeMb()); warmest = maxOf(warmest, warmth()) } ?: return@start
            r = r.copy(warmest = warmest, batteryEnd = batteryHeat())
            val chip = step.chip
            if (chip != null) r = r.copy(memoryMb = r.memoryMb + (chip to maxOf(r.memoryMb[chip] ?: 0, before - lowest)))
            // A step that was cut short still counts for the lines it wrote.
            r = when (step.kind) {
                Step.Kind.DEVICES -> {
                    names = parseDevices(e.out)
                    steps += quickPlan(fileOf(m).path, prompt.path, names)
                    val missing = if (Chip.AI in names) emptyMap() else mapOf("AI chip not found" to chipLog(e))
                    r.copy(found = names.keys, problems = r.problems + missing)
                }
                Step.Kind.READ, Step.Kind.WRITE -> r.copy(readings = r.readings + parseBench(e.out, step))
                Step.Kind.ANSWER -> if (e.ok) r.copy(answers = r.answers + (chip!! to e.out.trim())) else r
                Step.Kind.TOGETHER -> r.copy(together = parseTogether(e.out + "\n" + e.err))
                Step.Kind.HEAT -> r.copy(heat = parseBench(e.out, step).map { it.speed })
            }
            // The list tool ends its process by itself, and the steady work runs until its time is up.
            val expected = (step.kind == Step.Kind.HEAT && e.timedOut) || (step.kind == Step.Kind.DEVICES && "Available devices" in e.out)
            if (!e.ok && !expected) r = r.copy(problems = r.problems + (step.title to whyFailed(e)))
            if (heat && i == steps.lastIndex && step.kind != Step.Kind.HEAT) {
                val best = listOf(Chip.AI, Chip.GRAPHICS).firstOrNull { r.read(it, 512) != null }
                if (best != null) steps += heatStep(fileOf(m).path, best, names.getValue(best))
            }
            i++
            if (i < steps.size) Thread.sleep(4000) // a short rest between steps
        }
        val lines = plainLines(r) + if (r.problems.isEmpty()) emptyList() else listOf("Didn't work" to r.problems.keys.joinToString("\n"))
        save(ending(r, leftTheApp), lines, shareText(r, phone(), BuildConfig.ENGINE))
    }

    // ---------- small helpers ----------

    private fun ui(block: () -> Unit) = main.post { if (!isDestroyed) block() }
    private fun say(title: String, text: String) { headline.text = title; status.text = text }
    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun button(where: LinearLayout, text: String, click: () -> Unit) = Button(this).apply {
        this.text = text; isAllCaps = false; textSize = 17f; minHeight = dp(56); setOnClickListener { click() }
        where.addView(this, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) }) }
    private fun link(where: LinearLayout, text: String, click: () -> Unit) = TextView(this).apply {
        this.text = text; textSize = 16f; minHeight = dp(48); gravity = Gravity.CENTER_VERTICAL
        paintFlags = paintFlags or Paint.UNDERLINE_TEXT_FLAG; isClickable = true; setOnClickListener { click() }
        where.addView(this, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) }) }
    private fun label(text: String, size: Float, bold: Boolean = false, dim: Boolean = false, top: Int = 6) = TextView(this).apply {
        this.text = text; textSize = size; if (bold) typeface = Typeface.DEFAULT_BOLD; if (dim) alpha = 0.7f; setPadding(0, dp(top), 0, dp(4)) }
}
