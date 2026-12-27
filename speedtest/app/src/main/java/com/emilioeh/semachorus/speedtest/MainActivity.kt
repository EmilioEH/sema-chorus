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
import android.graphics.Typeface
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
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
import java.io.File
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("speedtest", Context.MODE_PRIVATE) }
    private val downloads by lazy { getSystemService(DownloadManager::class.java) }
    private val engine by lazy { Engine(applicationContext) }

    private lateinit var status: TextView
    private lateinit var bar: ProgressBar
    private lateinit var actions: LinearLayout
    private lateinit var output: LinearLayout
    private lateinit var picker: RadioGroup
    private lateinit var scroll: ScrollView

    @Volatile private var running = false
    private var results: Results? = null
    private var model = MODELS[0]

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        model = MODELS.firstOrNull { it.id == prefs.getString("model", null) } ?: MODELS[0]
        val page = column().apply { setPadding(dp(20), dp(20), dp(20), dp(40)) }
        page.addView(label("Sema Speed Test", 28f, bold = true))
        page.addView(label("How fast can this phone run Sema, and on which chip?", 16f, dim = true))
        page.addView(label("1. Pick a model", 20f, bold = true, top = 28))
        picker = RadioGroup(this)
        for (m in MODELS) picker.addView(RadioButton(this).apply {
            id = View.generateViewId()
            text = "${m.title}\n${m.note}"
            textSize = 16f
            minHeight = dp(56)
            isChecked = m == model
            setOnClickListener { model = m; prefs.edit().putString("model", m.id).apply(); refresh() }
        })
        page.addView(picker)
        page.addView(label("2. Get it and run the test", 20f, bold = true, top = 28))
        status = label("", 16f)
        bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 1000 }
        actions = column()
        page.addView(status); page.addView(bar); page.addView(actions)
        output = column()
        page.addView(output)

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
    override fun onDestroy() { super.onDestroy(); main.removeCallbacksAndMessages(null); if (isFinishing) engine.cancel() }

    // ---------- the model file ----------

    private fun fileOf(m: Model) = File(getExternalFilesDir(null), m.file)
    private fun ready(m: Model) = fileOf(m).length() == m.bytes

    /** (state, bytes so far, reason) of the running download, or null. */
    private fun download(m: Model): Triple<Int, Long, Int>? {
        val id = prefs.getLong("download-${m.id}", -1).takeIf { it >= 0 } ?: return null
        downloads.query(DownloadManager.Query().setFilterById(id)).use { c ->
            if (!c.moveToFirst()) return null
            return Triple(c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)),
                c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)),
                c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON)))
        }
    }

    private fun startDownload(m: Model) {
        stopDownload(m)
        fileOf(m).delete()
        val space = getExternalFilesDir(null)!!.usableSpace
        if (space < m.bytes + 1_000_000_000) { say("There isn't enough free space. It needs ${gb(m.bytes + 1_000_000_000)}, and ${gb(space)} is free."); return }
        val id = downloads.enqueue(DownloadManager.Request(android.net.Uri.parse(m.url))
            .setTitle(m.title).setAllowedOverMetered(false)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
            .setDestinationInExternalFilesDir(this, null, m.file))
        prefs.edit().putLong("download-${m.id}", id).apply()
        refresh()
    }

    private fun stopDownload(m: Model) {
        prefs.getLong("download-${m.id}", -1).takeIf { it >= 0 }?.let { downloads.remove(it) }
        prefs.edit().remove("download-${m.id}").apply()
    }

    // ---------- the screen ----------

    private fun refresh() {
        main.removeCallbacksAndMessages("tick")
        for (i in 0 until picker.childCount) picker.getChildAt(i).isEnabled = !running
        if (running) return
        actions.removeAllViews()
        val m = model
        val d = if (ready(m)) null else download(m)
        when {
            ready(m) -> {
                bar.visibility = View.GONE
                say("Ready. The test takes about 10 minutes. Close other apps, unplug the phone and keep this screen open.")
                button("Run the test") { run(m, heat = false) }
                button("Run it with 10 more minutes of steady work") { run(m, heat = true) }
                button("Delete this model") { stopDownload(m); fileOf(m).delete(); refresh() }
            }
            d != null && d.first != DownloadManager.STATUS_FAILED && d.first != DownloadManager.STATUS_SUCCESSFUL -> {
                bar.visibility = View.VISIBLE
                bar.progress = (d.second * 1000 / m.bytes).toInt()
                say(if (d.first == DownloadManager.STATUS_PAUSED) "Waiting for Wi-Fi. ${gb(d.second)} of ${gb(m.bytes)} so far."
                    else "Downloading: ${gb(d.second)} of ${gb(m.bytes)}. You can leave this screen.")
                button("Stop the download") { stopDownload(m); refresh() }
                main.postDelayed({ refresh() }, "tick", 1000)
            }
            else -> {
                bar.visibility = View.GONE
                say(when {
                    d?.first == DownloadManager.STATUS_FAILED -> "The download stopped (reason ${d.third}). Please try again."
                    d?.first == DownloadManager.STATUS_SUCCESSFUL -> "The file came out the wrong size. Please download it again."
                    else -> "The model downloads once, over Wi-Fi. It stays on your phone until you delete it or this app."
                })
                button("Download ${gb(m.bytes)}") { startDownload(m) }
            }
        }
    }

    private fun show(r: Results) {
        output.removeAllViews()
        output.addView(label("3. Results", 20f, bold = true, top = 28))
        for ((title, text) in plainLines(r)) {
            output.addView(label(title, 14f, dim = true, top = 14))
            output.addView(label(text, 18f))
        }
        if (r.problems.isNotEmpty()) {
            output.addView(label("Didn't finish", 14f, dim = true, top = 14))
            output.addView(label(r.problems.keys.joinToString("\n"), 18f))
        }
        if (!running) {
            val text = shareText(r, "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}", BuildConfig.ENGINE)
            output.addView(Button(this).apply { this.text = "Copy the results"; setOnClickListener {
                getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Sema Speed Test", text)) } })
            output.addView(Button(this).apply { this.text = "Share the results"; setOnClickListener {
                startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null)) } })
        }
    }

    // ---------- the test ----------

    private fun freeMb(): Int = ActivityManager.MemoryInfo().also { getSystemService(ActivityManager::class.java).getMemoryInfo(it) }.let { (it.availMem / 1_048_576).toInt() }
    private fun batteryHeat(): Double? = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        ?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1)?.takeIf { it > 0 }?.let { it / 10.0 }
    private fun warmth(): Int = getSystemService(PowerManager::class.java).currentThermalStatus

    private fun run(m: Model, heat: Boolean) {
        running = true
        engine.reset()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        output.removeAllViews()
        actions.removeAllViews()
        refresh()
        var stop = false
        button("Stop") { stop = true; say("Stopping."); thread { engine.cancel() } }
        bar.visibility = View.VISIBLE
        thread {
            val prompt = File(cacheDir, "prompt.txt").apply { writeText(factPrompt()) }
            var r = Results(m.title, batteryStart = batteryHeat())
            val steps = mutableListOf(LOOK)
            var names = emptyMap<Chip, String>()
            var i = 0
            while (i < steps.size && !stop) {
                val step = steps[i]
                if (warmth() >= PowerManager.THERMAL_STATUS_SEVERE) {
                    ui { say("The phone is hot. Waiting for it to cool down.") }
                    while (!stop && warmth() >= PowerManager.THERMAL_STATUS_MODERATE) Thread.sleep(3000)
                    if (stop) break
                }
                ui { bar.progress = i * 1000 / maxOf(11, steps.size); say(if (i == 0) step.title else "${step.title} ($i of ${steps.size - 1})") }
                val before = freeMb()
                var lowest = before
                var warmest = r.warmest
                val e = engine.run(step) { lowest = minOf(lowest, freeMb()); warmest = maxOf(warmest, warmth()) }
                if (stop) break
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
                    Step.Kind.ANSWER -> if (e.ok) r.copy(answers = r.answers + (chip!! to answerIsRight(e.out))) else r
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
                val now = r
                ui { show(now) }
                i++
                if (i < steps.size) Thread.sleep(4000) // a short rest between steps
            }
            val last = r
            ui {
                running = false
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                results = last
                refresh()
                show(last)
                if (!stop) say("Done. Your results are below.")
                scroll.post { scroll.smoothScrollTo(0, output.top) }
            }
        }
    }

    // ---------- small helpers ----------

    private fun ui(block: () -> Unit) = main.post { if (!isDestroyed) block() }
    private fun say(text: String) { status.text = text }
    private fun gb(bytes: Long) = "%.1f GB".format(java.util.Locale.US, bytes / 1e9)
    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun button(text: String, click: () -> Unit) = actions.addView(Button(this).apply {
        this.text = text; isAllCaps = false; textSize = 16f; minHeight = dp(52); setOnClickListener { click() } })
    private fun label(text: String, size: Float, bold: Boolean = false, dim: Boolean = false, top: Int = 6) = TextView(this).apply {
        this.text = text; textSize = size; if (bold) typeface = Typeface.DEFAULT_BOLD; if (dim) alpha = 0.7f; setPadding(0, dp(top), 0, dp(4)) }
}
