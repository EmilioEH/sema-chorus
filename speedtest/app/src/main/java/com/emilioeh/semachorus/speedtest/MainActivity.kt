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
    private val talkerHolder by lazy { TalkerHolder(applicationContext) }

    private lateinit var infoLine: TextView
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
    private var pairPickerOpen = false
    private var embedPairOpen = false
    private var selectedCoderId: String? = null
    private var selectedTalkerId: String? = null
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
        infoLine = label("", 14f, dim = true, top = 8)
        headline = label("", 22f, bold = true, top = 22)
        status = label("", 17f)
        bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 1000; setPadding(0, dp(12), 0, dp(4)) }
        actions = column(); output = column(); more = column()
        for (v in listOf(infoLine, headline, status, bar, actions, output, more)) page.addView(v)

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
    override fun onDestroy() { super.onDestroy(); main.removeCallbacksAndMessages(null); if (isFinishing) { cancelDirect(); talkerHolder.cancel(); engine.cancel() } }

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

    private fun updateInfoLine() {
        val parts = mutableListOf("Model: ${model.title}")
        batteryHeat()?.let { parts += "Battery %.0f °C".format(java.util.Locale.US, it) }
        parts += "Free memory %.1f GB".format(java.util.Locale.US, freeMb() / 1024.0)
        infoLine.text = parts.joinToString(" · ")
        infoLine.visibility = View.VISIBLE
    }

    /** One thing to do at a time: get the model, run the test, send the results. */
    private fun refresh() {
        main.removeCallbacksAndMessages("tick")
        if (running) return
        updateInfoLine()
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
        val downloadedCoders = models.filter { it.role == Role.CODER && fileOf(it).exists() }
        val downloadedTalkers = models.filter { it.role == Role.TALKER && fileOf(it).exists() }
        when (state) {
            ModelState.Missing -> {
                say("Step 1 of 3: get the AI model", before + "The test needs a ${gb(m.bytes)} file. Wi-Fi is best, or you can use mobile data (5G / LTE).")
                button(actions, "Download ${gb(m.bytes)} (Wi-Fi)") { startDownload(m) }
                link(more, "Use mobile data (5G / LTE) instead (${gb(m.bytes)})") { startMobileDownload(m) }
                embedPairPicker()
                if (downloadedCoders.isNotEmpty() && downloadedTalkers.isNotEmpty()) {
                    pairPicker(downloadedCoders, downloadedTalkers)
                }
                modelPicker()
            }
            is ModelState.Broken -> {
                say("The download didn't work", before + state.why)
                button(actions, "Download it again (Wi-Fi)") { startDownload(m) }
                link(more, "Use mobile data (5G / LTE) instead (${gb(m.bytes)})") { startMobileDownload(m) }
                embedPairPicker()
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
                    if (m.role == Role.EMBEDDER) {
                        val gemma = models.firstOrNull { it.id == "gemma4-e2b-q4_0" }
                        if (gemma != null && fileOf(gemma).exists()) {
                            say("Embedding model ready", before + "EmbeddingGemma 2 searches your notes rather than answering chat questions. Both models are on this phone and ready to test together.")
                            button(actions, "Run Gemma 4 E2B + EmbeddingGemma 2 test") { measureGemmaEmbedPair(gemma, m) }
                        } else {
                            say("Embedding model ready", before + "EmbeddingGemma 2 searches your notes rather than answering chat questions. Download Gemma 4 E2B below to test both models in memory together.")
                            embedPairOpen = true
                            embedPairPicker(showClosedLink = false)
                        }
                        link(more, "Delete the model from this phone") { remove(m); note = ""; refresh() }
                        modelPicker()
                    } else {
                        say("Step 2 of 3: run the test", before + "The model is on your phone. The test checks answers, speed, memory, and heat on every chip it can reach.\n\nFirst close other apps. Then leave this screen open until it's finished.")
                        button(actions, "Run the test") { runModelTest(m) }
                        link(more, "Run the answer test only (all AI settings)") { checkAnswers(m) }
                        embedPairPicker()
                        pairPicker(downloadedCoders, downloadedTalkers)
                        link(more, "Run the 10-minute steady heat test") { measureSpeed(m, heat = true) }
                        link(more, "Delete the model from this phone") { remove(m); note = ""; refresh() }
                        modelPicker()
                    }
                } else showEnd(m, last, downloadedCoders, downloadedTalkers)
            }
        }
    }

    private fun showEnd(m: Model, last: Saved, coders: List<Model>, talkers: List<Model>) {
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
        if (m.role != Role.EMBEDDER) link(more, "Run the test again") { runModelTest(m) }
        embedPairPicker()
        pairPicker(coders, talkers)
        if (m.role != Role.EMBEDDER) {
            link(more, "Run the answer test only (all AI settings)") { checkAnswers(m) }
            link(more, "Run the 10-minute steady heat test") { measureSpeed(m, heat = true) }
        }
        link(more, "Delete the model from this phone") { remove(m); note = ""; refresh() }
        modelPicker()
    }

    /** Most people never need this, so it stays closed until it is tapped. */
    private fun modelPicker() {
        if (!pickerOpen) { link(more, "Use a different model") { pickerOpen = true; refresh() }; return }
        val group = RadioGroup(this)
        for (m in models) group.addView(RadioButton(this).apply {
            id = View.generateViewId()
            val onPhone = if (fileOf(m).exists()) " (on phone)" else ""
            text = "${m.title}$onPhone\n${m.note}"
            textSize = 16f
            minHeight = dp(56)
            isChecked = m == model
            setOnClickListener { if (direct?.net == Net.FAILED) cancelDirect(); model = m; note = ""; saved.delete(); pickerOpen = false; prefs.edit().putString("model", m.id).apply(); refresh() }
        })
        more.addView(group)
    }

    /** Lets Emilio keep one talking model resident while benchmarking a coder on the AI chip. */
    private fun pairPicker(coders: List<Model>, talkers: List<Model>) {
        if (!pairPickerOpen) {
            link(more, "Test a pair: coder + talking model") { pairPickerOpen = true; refresh() }
            return
        }
        more.addView(label("Pair test (two models in memory)", 18f, bold = true, top = 16))
        if (coders.isEmpty() || talkers.isEmpty()) {
            val missing = buildList {
                if (coders.isEmpty()) add("a coder model")
                if (talkers.isEmpty()) add("a talking model (LFM3 1.7B or Gemma 4 E2B)")
            }.joinToString(" and ")
            more.addView(label("Download $missing first using \"Use a different model\" below.", 15f, dim = true))
            link(more, "Close pair test") { pairPickerOpen = false; refresh() }
            return
        }
        val coder = coders.firstOrNull { it.id == selectedCoderId } ?: coders.first().also { selectedCoderId = it.id }
        val talker = talkers.firstOrNull { it.id == selectedTalkerId } ?: talkers.first().also { selectedTalkerId = it.id }
        more.addView(label("Coder", 14f, dim = true, top = 8))
        val cg = RadioGroup(this)
        for (c in coders) cg.addView(RadioButton(this).apply {
            id = View.generateViewId()
            text = c.title
            textSize = 16f
            minHeight = dp(48)
            isChecked = c.id == coder.id
            setOnClickListener { selectedCoderId = c.id }
        })
        more.addView(cg)
        more.addView(label("Talking model", 14f, dim = true, top = 8))
        val tg = RadioGroup(this)
        for (t in talkers) tg.addView(RadioButton(this).apply {
            id = View.generateViewId()
            text = t.title
            textSize = 16f
            minHeight = dp(48)
            isChecked = t.id == talker.id
            setOnClickListener { selectedTalkerId = t.id }
        })
        more.addView(tg)
        button(more, "Run the pair test") {
            val c = coders.firstOrNull { it.id == selectedCoderId } ?: coder
            val t = talkers.firstOrNull { it.id == selectedTalkerId } ?: talker
            measurePair(c, t)
        }
        link(more, "Close pair test") { pairPickerOpen = false; refresh() }
    }

    /** Dedicated memory check: Gemma 4 E2B (talking) + EmbeddingGemma 2 (note search) loaded together. */
    private fun embedPairPicker(showClosedLink: Boolean = true) {
        if (!embedPairOpen) {
            if (showClosedLink) link(more, "Test memory: Gemma 4 E2B + EmbeddingGemma 2") { embedPairOpen = true; refresh() }
            return
        }
        val gemma = models.firstOrNull { it.id == "gemma4-e2b-q4_0" } ?: return
        val embedder = models.firstOrNull { it.id == "embeddinggemma-2-q8_0" } ?: return
        val gemmaReady = fileOf(gemma).exists()
        val embedReady = fileOf(embedder).exists()
        more.addView(label("Memory check: Gemma 4 E2B + EmbeddingGemma 2", 18f, bold = true, top = 16))
        more.addView(label(
            "Gemma 4 E2B (${gb(gemma.bytes)}): ${if (gemmaReady) "ready on phone" else "not downloaded"}\n" +
                "EmbeddingGemma 2 (${gb(embedder.bytes)}): ${if (embedReady) "ready on phone" else "not downloaded"}",
            15f, dim = true,
        ))
        if (!gemmaReady) {
            link(more, "Download ${gemma.title} (${gb(gemma.bytes)}, Wi-Fi)") {
                saved.delete(); embedPairOpen = true; model = gemma; prefs.edit().putString("model", gemma.id).apply(); startDownload(gemma)
            }
            link(more, "Download ${gemma.title} over mobile data") {
                saved.delete(); embedPairOpen = true; model = gemma; prefs.edit().putString("model", gemma.id).apply(); startMobileDownload(gemma)
            }
        }
        if (!embedReady) {
            link(more, "Download ${embedder.title} (${gb(embedder.bytes)}, Wi-Fi)") {
                saved.delete(); embedPairOpen = true; model = embedder; prefs.edit().putString("model", embedder.id).apply(); startDownload(embedder)
            }
            link(more, "Download ${embedder.title} over mobile data") {
                saved.delete(); embedPairOpen = true; model = embedder; prefs.edit().putString("model", embedder.id).apply(); startMobileDownload(embedder)
            }
        }
        if (gemmaReady && embedReady) {
            button(more, "Run Gemma 4 E2B + EmbeddingGemma 2 test") {
                measureGemmaEmbedPair(gemma, embedder)
            }
        }
        if (showClosedLink) link(more, "Close memory check") { embedPairOpen = false; refresh() }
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

    private fun memInfo(): ActivityManager.MemoryInfo = ActivityManager.MemoryInfo().also { getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
    private fun freeMb(): Int = (memInfo().availMem / 1_048_576).toInt()
    private fun totalRamMb(): Int = (memInfo().totalMem / 1_048_576).toInt()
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
        talkerHolder.reset()
        main.removeCallbacksAndMessages("tick")
        infoLine.visibility = View.GONE
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        for (v in listOf(actions, output, more)) v.removeAllViews()
        actions.tag = null
        scroll.scrollTo(0, 0)
        prefs.edit().putBoolean("testing", true).apply()
        button(actions, "Stop the test") {
            stop = true
            say("Stopping the test", "One moment.")
            actions.removeAllViews()
            thread { talkerHolder.cancel(); engine.cancel() }
        }
        bar.visibility = View.VISIBLE
        bar.progress = 0
        thread {
            val broke = runCatching(work).exceptionOrNull()
            runCatching { talkerHolder.stop() }
            if (stop) note = STOPPED
            else if (broke != null) note = "Something went wrong in the app: $broke. Please share this in your Sema chat."
            prefs.edit().remove("testing").apply()
            running = false
            ui {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                refresh()
                scroll.scrollTo(0, 0)
            }
        }
    }

    private fun coolDownIfHot() {
        if (BuildConfig.EMULATOR) return
        val hot = warmth() >= PowerManager.THERMAL_STATUS_SEVERE || (batteryHeat()?.let { it >= 39.0 } == true)
        if (!hot) return
        ui { if (!stop) say("Step 2 of 3: letting the phone cool down", "The phone is warm, so the test is taking a break. It carries on by itself.") }
        while (!stop && (warmth() >= PowerManager.THERMAL_STATUS_MODERATE || (batteryHeat()?.let { it > 35.5 } == true))) {
            Thread.sleep(3000)
        }
    }

    /** Runs one step and shows it. Null means the person stopped the test. */
    private fun perform(step: Step, part: Int, parts: Int, everySecond: () -> Unit = {}): Ended? {
        coolDownIfHot()
        if (stop) return null
        ui { if (!stop) {
            bar.progress = (part * 1000 / maxOf(1, parts)).coerceIn(0, 1000)
            say("Step 2 of 3: testing", (if (part == 0) "${step.title}." else "Part $part of $parts. ${step.title}.") +
                "\n\nLeave this screen open. It tells you when it's finished.")
        } }
        val e = engine.run(step, everySecond)
        return if (stop) null else e
    }

    private fun loadQuestions(): Pair<AnswerTest, Boolean> {
        val built = assets.open("answers.json").bufferedReader().readText()
        val online = if (BuildConfig.EMULATOR) null else newerQuestions()
        return parseAnswerTest(online ?: built) to (online != null)
    }

    /** All-in-one Step 1 model test: answers (AI chip + CPU), speeds (4K, 16K, write, parallel), fallback, RAM, and heat. */
    private fun runModelTest(m: Model) = start {
        val (test, _) = loadQuestions()
        val prompt = File(cacheDir, "prompt.txt").apply { writeText(factPrompt()) }
        for (q in test.questions) {
            File(cacheDir, "question-${q.id}.txt").writeText(formatPromptForChat(q.prompt, m.chat))
        }
        var r = ModelTestResults(m.title, m.role, totalRamMb(), batteryStart = batteryHeat())
        val look = perform(LOOK, 0, 1) ?: return@start
        val names = parseDevices(look.out)
        val missingAi = if (Chip.AI in names) emptyMap() else mapOf("AI chip not found" to chipLog(look))
        r = r.copy(found = names.keys, problems = r.problems + missingAi)
        val ansPlan = modelAnswerPlan(test.questions, fileOf(m).path, { File(cacheDir, "question-${it.id}.txt").path }, names)
        val spdPlan = modelSpeedPlan(fileOf(m).path, m.bytes, prompt.path, names)
        val totalParts = ansPlan.size + spdPlan.size
        val rest = if (BuildConfig.EMULATOR) 4000L else 2000L

        ansPlan.forEachIndexed { idx, (setting, question, step) ->
            Thread.sleep(rest)
            val before = freeMb()
            var lowest = before
            var warmest = r.warmest
            val began = SystemClock.elapsedRealtime()
            val e = perform(step, idx + 1, totalParts) { lowest = minOf(lowest, freeMb()); warmest = maxOf(warmest, warmth()) } ?: return@start
            val (read, write) = engineSpeeds(e.err)
            val ans = Answer(setting, question, e.out, (SystemClock.elapsedRealtime() - began) / 1000.0, if (e.ok) null else whyFailed(e), read, write)
            val chip = step.chip
            r = r.copy(
                answers = r.answers + ans,
                warmest = warmest,
                batteryEnd = batteryHeat(),
                memoryMb = if (chip != null) r.memoryMb + (chip to maxOf(r.memoryMb[chip] ?: 0, before - lowest)) else r.memoryMb,
                lowestFreeMb = if (chip != null) r.lowestFreeMb + (chip to minOf(r.lowestFreeMb[chip] ?: Int.MAX_VALUE, lowest)) else r.lowestFreeMb,
                problems = if (e.ok) r.problems else r.problems + (step.title to whyFailed(e)),
            )
        }

        spdPlan.forEachIndexed { idx, step ->
            Thread.sleep(rest)
            val before = freeMb()
            var lowest = before
            var warmest = r.warmest
            val e = perform(step, ansPlan.size + idx + 1, totalParts) { lowest = minOf(lowest, freeMb()); warmest = maxOf(warmest, warmth()) } ?: return@start
            val chip = step.chip
            r = r.copy(
                warmest = warmest,
                batteryEnd = batteryHeat(),
                memoryMb = if (chip != null) r.memoryMb + (chip to maxOf(r.memoryMb[chip] ?: 0, before - lowest)) else r.memoryMb,
                lowestFreeMb = if (chip != null) r.lowestFreeMb + (chip to minOf(r.lowestFreeMb[chip] ?: Int.MAX_VALUE, lowest)) else r.lowestFreeMb,
            )
            r = when (step.kind) {
                Step.Kind.READ, Step.Kind.WRITE -> r.copy(readings = r.readings + parseBench(e.out, step))
                Step.Kind.TOGETHER -> r.copy(together = parseTogether(e.out + "\n" + e.err))
                Step.Kind.ANSWER -> if (step.chip == Chip.GRAPHICS && e.ok) r.copy(gpuAnswer = e.out.trim()) else r
                else -> r
            }
            if (!e.ok) r = r.copy(problems = r.problems + (step.title to whyFailed(e)))
        }

        save(modelTestEnding(r, leftTheApp), modelTestLines(r), modelTestShare(r, phone(), BuildConfig.ENGINE, test.version))
    }

    /** Tests a coder + talking model pair: coder alone, talker in RAM (CPU) + coder on AI chip, and both on AI chip. */
    private fun measurePair(coder: Model, talker: Model) = start {
        try {
            val prompt = File(cacheDir, "prompt.txt").apply { writeText(factPrompt()) }
            var r = PairResults(coder.title, talker.title, totalRamMb(), batteryStart = batteryHeat())
            val look = perform(LOOK, 0, 1) ?: return@start
            val names = parseDevices(look.out)
            val aiName = names[Chip.AI]
            if (aiName == null) {
                r = r.copy(problems = mapOf("AI chip not found" to chipLog(look)), batteryEnd = batteryHeat())
                save(pairEnding(r, leftTheApp), pairLines(r), pairShare(r, phone(), BuildConfig.ENGINE))
                return@start
            }
            val coderPath = fileOf(coder).path
            val talkerPath = fileOf(talker).path
            val baseSteps = pairCoderSteps(coderPath, prompt.path, aiName, "base", includeAnswer = false)
            val pairCpuSteps = pairCoderSteps(coderPath, prompt.path, aiName, "cpu-pair", includeAnswer = true)
            val pairAiSteps = pairCoderSteps(coderPath, prompt.path, aiName, "ai-pair", includeAnswer = true)
            val totalParts = baseSteps.size + 1 + pairCpuSteps.size + 1 + pairAiSteps.size
            var part = 0

            // Baseline: coder alone
            val baseBefore = freeMb()
            var baseLowest = baseBefore
            var warmest = r.warmest
            val baseReadings = mutableListOf<Reading>()
            val problems = mutableMapOf<String, String>()
            for (step in baseSteps) {
                Thread.sleep(2000)
                val e = perform(step, ++part, totalParts) { baseLowest = minOf(baseLowest, freeMb()); warmest = maxOf(warmest, warmth()) } ?: return@start
                if (step.kind == Step.Kind.READ || step.kind == Step.Kind.WRITE) baseReadings += parseBench(e.out, step)
                if (!e.ok) problems[step.title] = whyFailed(e)
            }
            r = r.copy(
                baselineReadings = baseReadings,
                baselineRamMb = (baseBefore - baseLowest).coerceAtLeast(0),
                baselineFreeMb = baseLowest,
                warmest = warmest,
                batteryEnd = batteryHeat(),
                problems = problems,
            )

            // Pair cases
            val cases = mutableListOf<PairCase>()
            val configs = listOf(
                Triple("Talker in RAM (processor) + Coder on AI chip", Chip.PROCESSOR, "none" to pairCpuSteps),
                Triple("Both on AI chip", Chip.AI, aiName to pairAiSteps),
            )
            for ((label, talkerChip, devAndSteps) in configs) {
                coolDownIfHot()
                if (stop) return@start
                val (devName, coderSteps) = devAndSteps
                val partLoad = ++part
                ui { if (!stop) {
                    bar.progress = (partLoad * 1000 / maxOf(1, totalParts)).coerceIn(0, 1000)
                    say("Step 2 of 3: testing", "Part $partLoad of $totalParts. Loading ${talker.title} ($label).")
                } }
                val beforeAll = freeMb()
                var lowest = beforeAll
                val hold = talkerHolder.start(talkerHoldStep(talkerPath, talkerChip, devName)) {
                    lowest = minOf(lowest, freeMb())
                    warmest = maxOf(warmest, warmth())
                }
                when (hold) {
                    TalkerStart.Cancelled -> return@start
                    is TalkerStart.Failed -> {
                        cases += PairCase(label, talkerChip, talkerLoaded = false, problem = hold.why)
                        part += coderSteps.size
                    }
                    is TalkerStart.Loaded -> {
                        val talkerRam = (beforeAll - freeMb()).coerceAtLeast(0)
                        var survived = talkerHolder.isAlive()
                        val caseReadings = mutableListOf<Reading>()
                        var caseAnswer: String? = null
                        var caseProblem: String? = null
                        for (step in coderSteps) {
                            Thread.sleep(1500)
                            if (!talkerHolder.isAlive()) survived = false
                            val e = perform(step, ++part, totalParts) {
                                lowest = minOf(lowest, freeMb())
                                warmest = maxOf(warmest, warmth())
                            } ?: return@start
                            if (!talkerHolder.isAlive()) survived = false
                            when (step.kind) {
                                Step.Kind.READ, Step.Kind.WRITE -> caseReadings += parseBench(e.out, step)
                                Step.Kind.ANSWER -> if (e.ok) caseAnswer = e.out.trim()
                                else -> {}
                            }
                            if (!e.ok && caseProblem == null) caseProblem = whyFailed(e)
                        }
                        cases += PairCase(
                            label = label,
                            talkerChip = talkerChip,
                            talkerLoaded = true,
                            talkerLoadSeconds = hold.seconds,
                            talkerRamMb = talkerRam,
                            talkerSurvived = survived,
                            combinedRamMb = (beforeAll - lowest).coerceAtLeast(0),
                            lowestFreeMb = lowest,
                            readings = caseReadings,
                            passwordAnswer = caseAnswer,
                            problem = caseProblem,
                        )
                        talkerHolder.stop()
                        Thread.sleep(3000)
                    }
                }
                r = r.copy(cases = cases.toList(), warmest = warmest, batteryEnd = batteryHeat())
            }
            save(pairEnding(r, leftTheApp), pairLines(r), pairShare(r, phone(), BuildConfig.ENGINE))
        } finally {
            talkerHolder.stop()
        }
    }

    /** Tests Gemma 4 E2B (talking) + EmbeddingGemma 2 (llama-server --embeddings) loaded simultaneously. */
    private fun measureGemmaEmbedPair(gemma: Model, embedder: Model) = start {
        try {
            val prompt = File(cacheDir, "prompt.txt").apply { writeText(factPrompt()) }
            var r = PairResults(
                coder = gemma.title,
                talker = embedder.title,
                totalRamMb = totalRamMb(),
                batteryStart = batteryHeat(),
                primaryRoleLabel = "Talking",
                secondaryRoleLabel = "Embedding",
            )
            val look = perform(LOOK, 0, 1) ?: return@start
            val names = parseDevices(look.out)
            val aiName = names[Chip.AI]
            if (aiName == null) {
                r = r.copy(problems = mapOf("AI chip not found" to chipLog(look)), batteryEnd = batteryHeat())
                save(pairEnding(r, leftTheApp), pairLines(r), pairShare(r, phone(), BuildConfig.ENGINE))
                return@start
            }
            val gemmaPath = fileOf(gemma).path
            val embedPath = fileOf(embedder).path
            val baseSteps = pairCoderSteps(gemmaPath, prompt.path, aiName, "base", includeAnswer = false)
            val cpuSteps = pairCoderSteps(gemmaPath, prompt.path, aiName, "emb-cpu", includeAnswer = true)
            val aiSteps = pairCoderSteps(gemmaPath, prompt.path, aiName, "emb-ai", includeAnswer = true)
            val totalParts = baseSteps.size + 1 + cpuSteps.size + 1 + aiSteps.size
            var part = 0

            // Baseline: Gemma 4 E2B alone on AI chip
            val baseBefore = freeMb()
            var baseLowest = baseBefore
            var warmest = r.warmest
            val baseReadings = mutableListOf<Reading>()
            val problems = mutableMapOf<String, String>()
            for (step in baseSteps) {
                Thread.sleep(2000)
                val e = perform(step, ++part, totalParts) { baseLowest = minOf(baseLowest, freeMb()); warmest = maxOf(warmest, warmth()) } ?: return@start
                if (step.kind == Step.Kind.READ || step.kind == Step.Kind.WRITE) baseReadings += parseBench(e.out, step)
                if (!e.ok) problems[step.title] = whyFailed(e)
            }
            r = r.copy(
                baselineReadings = baseReadings,
                baselineRamMb = (baseBefore - baseLowest).coerceAtLeast(0),
                baselineFreeMb = baseLowest,
                warmest = warmest,
                batteryEnd = batteryHeat(),
                problems = problems,
            )

            val cases = mutableListOf<PairCase>()
            val configs = listOf(
                Triple("EmbeddingGemma 2 on processor + Gemma 4 E2B on AI chip", Chip.PROCESSOR, "none" to cpuSteps),
                Triple("EmbeddingGemma 2 on AI chip + Gemma 4 E2B on AI chip", Chip.AI, aiName to aiSteps),
            )
            for ((label, embChip, devAndSteps) in configs) {
                coolDownIfHot()
                if (stop) return@start
                val (devName, gemmaSteps) = devAndSteps
                val partLoad = ++part
                val port = runCatching { java.net.ServerSocket(0).use { it.localPort } }.getOrDefault(18091)
                ui { if (!stop) {
                    bar.progress = (partLoad * 1000 / maxOf(1, totalParts)).coerceIn(0, 1000)
                    say("Step 2 of 3: testing", "Part $partLoad of $totalParts. Loading ${embedder.title} ($label).")
                } }
                val beforeAll = freeMb()
                var lowest = beforeAll
                val hold = talkerHolder.startServer(embedderHoldStep(embedPath, embChip, devName, port), port) {
                    lowest = minOf(lowest, freeMb())
                    warmest = maxOf(warmest, warmth())
                }
                when (hold) {
                    TalkerStart.Cancelled -> return@start
                    is TalkerStart.Failed -> {
                        cases += PairCase(label, embChip, talkerLoaded = false, problem = hold.why)
                        part += gemmaSteps.size
                    }
                    is TalkerStart.Loaded -> {
                        val embRam = (beforeAll - freeMb()).coerceAtLeast(0)
                        val probeBefore = probeEmbedding(port)
                        lowest = minOf(lowest, freeMb())
                        var survived = talkerHolder.isAlive()
                        val caseReadings = mutableListOf<Reading>()
                        var caseAnswer: String? = null
                        var caseProblem: String? = if (probeBefore == null) "Embedding check failed before Gemma ran" else null
                        for (step in gemmaSteps) {
                            Thread.sleep(1500)
                            if (!talkerHolder.isAlive()) survived = false
                            val e = perform(step, ++part, totalParts) {
                                lowest = minOf(lowest, freeMb())
                                warmest = maxOf(warmest, warmth())
                            } ?: return@start
                            if (!talkerHolder.isAlive()) survived = false
                            when (step.kind) {
                                Step.Kind.READ, Step.Kind.WRITE -> caseReadings += parseBench(e.out, step)
                                Step.Kind.ANSWER -> if (e.ok) caseAnswer = e.out.trim()
                                else -> {}
                            }
                            if (!e.ok && caseProblem == null) caseProblem = whyFailed(e)
                        }
                        val probeAfter = if (survived) probeEmbedding(port) else null
                        if (survived && probeAfter == null && caseProblem == null) {
                            caseProblem = "Embedding check failed after Gemma ran"
                        }
                        cases += PairCase(
                            label = label,
                            talkerChip = embChip,
                            talkerLoaded = true,
                            talkerLoadSeconds = hold.seconds,
                            talkerRamMb = embRam,
                            talkerSurvived = survived && probeBefore != null && probeAfter != null,
                            combinedRamMb = (beforeAll - lowest).coerceAtLeast(0),
                            lowestFreeMb = lowest,
                            readings = caseReadings,
                            passwordAnswer = caseAnswer,
                            problem = caseProblem,
                            embedDims = probeAfter?.first ?: probeBefore?.first,
                            embedMsBefore = probeBefore?.second,
                            embedMsAfter = probeAfter?.second,
                        )
                        talkerHolder.stop()
                        Thread.sleep(3000)
                    }
                }
                r = r.copy(cases = cases.toList(), warmest = warmest, batteryEnd = batteryHeat())
            }
            save(pairEnding(r, leftTheApp), pairLines(r), pairShare(r, phone(), BuildConfig.ENGINE))
        } finally {
            talkerHolder.stop()
        }
    }

    private fun checkAnswers(m: Model) = start {
        val (test, isOnline) = loadQuestions()
        val look = perform(LOOK, 0, 1) ?: return@start
        val names = parseDevices(look.out)
        val plan = answerPlan(test, fileOf(m).path, { File(cacheDir, "question-${it.id}.txt").path }, names)
        for (q in test.questions) File(cacheDir, "question-${q.id}.txt").writeText(formatPromptForChat(q.prompt, m.chat))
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
        val about = "${phone()}, ${m.title}, engine ${BuildConfig.ENGINE}, questions ${test.version}${if (!isOnline) " (built in)" else ""}" +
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
