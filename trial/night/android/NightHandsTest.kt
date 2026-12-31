package com.emilioeh.cudo

import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.emilioeh.cudo.data.BoardStore
import com.emilioeh.cudo.model.Item
import com.emilioeh.cudo.model.ItemKind
import com.emilioeh.cudo.model.Palette
import com.emilioeh.cudo.ui.MainActivity
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Hands and eyes for a model: opens the app fresh, does a list of steps like a finger would, and writes down what shows. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w416dp-h657dp-xxhdpi")
class NightHandsTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val density get() = app.resources.displayMetrics.density.coerceAtLeast(1f)
    private var folded = true
    private var scenario: ActivityScenario<MainActivity>? = null

    /** When the wish is about the app's own AI, a stand-in answers for it: at once, always different, always in the asked form. */
    private val withAi = System.getProperty("night.ai") == "true"
    private var asked = 0
    private var patient = false

    private val askers = java.util.Collections.synchronizedSet(LinkedHashSet<String>())

    private fun answer(prompt: String): String {
        Throwable().stackTrace.filter { it.className.startsWith("com.emilioeh.cudo.") && "Night" !in it.className && it.lineNumber > 0 }
            .forEach { askers += it.className.substringBefore('$').substringBeforeLast('.').replace('.', '/') + "/" + it.fileName + ":" + it.lineNumber }
        val names = listOf("Garden plans", "Trip notes", "Team goals", "Budget ideas", "Launch steps", "Kitchen list", "Reading corner", "Summer photos", "Paint colors",
            "Movie night", "Moving day", "School week", "Bird walk", "Tool shed", "Music mix", "Tea party", "Camp gear", "Bike routes")
        val n = asked++
        val pick = List(3) { names[(n * 3 + it) % names.size] }
        val count = Regex("exactly (\\d+) strings").find(prompt)?.groupValues?.get(1)?.toIntOrNull()
        return when {
            "\"groups\"" in prompt -> """{"groups":[{"name":"${pick[0]}","notes":[1]},{"name":"${pick[1]}","notes":[2,3]}]}"""
            "\"themes\"" in prompt -> """{"themes":["${pick[0]}"],"decided":["${pick[1]}"],"next":["${pick[2]}"]}"""
            count != null -> JSONArray(List(count) { names[(n * 3 + it) % names.size] }).toString()
            else -> """{"names":["${pick.joinToString("\",\"")}"]}"""
        }
    }

    private fun standIn() {
        if (!withAi) return
        runCatching {
            val engine = Class.forName("com.emilioeh.cudo.helper.HelperEngine")
            val stand = java.lang.reflect.Proxy.newProxyInstance(engine.classLoader, arrayOf(engine)) { _, m, args ->
                when (m.name) {
                    "ask" -> answer(args[0] as String)
                    "chat" -> {
                        val said = ArrayList<String>()
                        @Suppress("UNCHECKED_CAST")
                        (args[1] as List<Any>).forEach { t -> said += answer(if (t is String) t else (t as (List<String>) -> String)(said)) }
                        said
                    }
                    "hashCode" -> 7
                    "equals" -> false
                    "toString" -> "stand-in"
                    else -> null
                }
            }
            val helper = Class.forName("com.emilioeh.cudo.helper.Helper")
            helper.getMethod("setEngineOverride", engine).invoke(helper.getField("INSTANCE").get(null), stand)
        }.onFailure { println("no stand-in: $it") }
    }

    private fun seed() {
        val b1 = Item("b1", ItemKind.Box, -90f, -30f, 90f, 70f, filled = true, color = Palette.BLUE)
        val b2 = Item("b2", ItemKind.Box, 30f, -30f, 90f, 70f, filled = true, color = Palette.PURPLE)
        runCatching {
            val group = Item::class.java.getDeclaredField("group")
            group.isAccessible = true
            group.set(b1, "g1")
            group.set(b2, "g1")
        }
        val store = BoardStore(File(app.filesDir, "boards"))
        store.save(
            store.create().copy(
                name = "Sample Board",
                items = listOf(
                    Item("f1", ItemKind.Frame, 0f, -170f, 240f, 150f, title = "Frame 1"),
                    b1,
                    b2,
                    Item("s1", ItemKind.Sticky, -80f, 90f, 120f, 100f, color = Palette.YELLOW, text = "Sample note"),
                    Item("t1", ItemKind.Text, 90f, 90f, 150f, 36f, fontSize = 22f, text = "Hello Cudo board"),
                    Item("p1", ItemKind.Photo, 30f, 180f, 90f, 60f, src = "sample.jpg", title = if (withAi) "Beach day" else ""),
                ) + if (withAi) {
                    listOf(
                        Item("s2", ItemKind.Sticky, -50f, -165f, 70f, 70f, color = Palette.YELLOW, text = "Buy seeds"),
                        Item("s3", ItemKind.Sticky, 50f, -165f, 70f, 70f, color = Palette.YELLOW, text = "Dig the beds"),
                    )
                } else {
                    emptyList()
                },
            ),
        )
    }

    private fun launch() {
        scenario?.close()
        scenario = ActivityScenario.launch(Intent(app, MainActivity::class.java))
        settle()
    }

    private fun settle() {
        // The clock is moved by hand: a blinking cursor or an endless animation would keep the app "busy" forever.
        repeat(12) { compose.mainClock.advanceTimeBy(80) }
        // Saving happens on other threads, and screens slide in and out: wait until what shows stays the same.
        var last = ""
        var same = 0
        for (i in 0 until 40) {
            Thread.sleep(50)
            org.robolectric.shadows.ShadowLooper.idleMainLooper(32, java.util.concurrent.TimeUnit.MILLISECONDS)
            compose.mainClock.advanceTimeBy(96)
            val now = nodes().joinToString("|") { "${it.words()} ${it.boundsInRoot}" }
            same = if (now == last && now.isNotEmpty()) same + 1 else 0
            last = now
            if (same >= 3) break
        }
        // An app's AI often waits until the board has been still for some seconds.
        if (withAi && patient) repeat(6) {
            compose.mainClock.advanceTimeBy(1008)
            Thread.sleep(30)
            org.robolectric.shadows.ShadowLooper.idleMainLooper(32, java.util.concurrent.TimeUnit.MILLISECONDS)
        }
        // Many apps save a moment after the last touch: let that moment pass.
        org.robolectric.shadows.ShadowLooper.idleMainLooper(1500, java.util.concurrent.TimeUnit.MILLISECONDS)
        compose.mainClock.advanceTimeBy(1504)
        Thread.sleep(120)
        org.robolectric.shadows.ShadowLooper.idleMainLooper(32, java.util.concurrent.TimeUnit.MILLISECONDS)
        compose.mainClock.advanceTimeBy(32)
    }

    private fun SemanticsNode.words(): Triple<String, String, String> {
        fun clean(s: String) = s.replace("\n", " ").take(90)
        return Triple(
            clean(config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }.orEmpty()),
            clean(config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ").orEmpty()),
            clean(config.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()),
        )
    }

    private val shows = SemanticsMatcher("shows something") { n ->
        n.boundsInRoot.width > 0f && n.boundsInRoot.height > 0f && (
            n.config.contains(SemanticsActions.OnClick) || n.config.contains(SemanticsActions.SetText) ||
                n.config.contains(SemanticsProperties.Text) || n.config.contains(SemanticsProperties.ContentDescription)
            )
    }

    /** Every open window of the app: the screen itself first, then menus and dialogs. Read directly, because asking the
     *  test tools waits until the app stands still, and a dialog with a text field never does here. */
    private fun roots(): List<RootForTest> {
        val out = mutableListOf<RootForTest>()
        fun walk(v: View) {
            if (v is RootForTest) out += v
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        WindowInspector.getGlobalWindowViews().forEach { if (it.isAttachedToWindow) walk(it) }
        return out
    }

    private fun nodes(root: RootForTest) = runCatching { root.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true).filter(shows::matches) }.getOrDefault(emptyList())

    private fun nodes(): List<SemanticsNode> = roots().flatMap(::nodes)

    private fun extra(): Set<Int> = roots().drop(1).flatMap(::nodes).map { it.id }.toSet()

    private fun screen(): JSONArray {
        val out = JSONArray()
        val over = extra()
        nodes().sortedWith(compareBy({ it.boundsInRoot.top.toInt() / 8 }, { it.boundsInRoot.left.toInt() })).take(90).forEach { n ->
            val (text, desc, edit) = n.words()
            val b = n.boundsInRoot
            out.put(
                JSONObject()
                    .put(
                        "kind",
                        when {
                            n.config.contains(SemanticsActions.SetText) -> "input"
                            n.config.contains(SemanticsActions.OnClick) || n.config.getOrNull(SemanticsProperties.Role) == Role.Button -> "button"
                            else -> "text"
                        },
                    )
                    .put("over", n.id in over)
                    .put("text", text).put("desc", desc).put("value", edit)
                    .put("selected", n.config.getOrNull(SemanticsProperties.Selected) == true)
                    .put("disabled", n.config.contains(SemanticsProperties.Disabled))
                    .put("x", (b.left / density).toInt()).put("y", (b.top / density).toInt())
                    .put("w", (b.width / density).toInt()).put("h", (b.height / density).toInt()),
            )
        }
        return out
    }

    /** Small text files the app keeps, by name: what it would still know after a restart. */
    private fun saved(): JSONObject {
        val out = JSONObject()
        val root = File(app.applicationInfo.dataDir)
        root.walkTopDown().filter { it.isFile && it.length() in 1..60_000 && it.extension in listOf("json", "xml", "txt") }
            .sortedBy { it.path }.take(30).forEach { out.put(it.relativeTo(root).path, it.readText()) }
        return out
    }

    private fun find(target: String, input: Boolean): SemanticsNode {
        val all = nodes()
        val word = Regex("(?<!\\w)" + Regex.escape(target) + "(?!\\w)", RegexOption.IGNORE_CASE)  // "Fold map" is not in "Unfold map"
        fun has(n: SemanticsNode, test: (String) -> Boolean) = n.words().toList().any { it.isNotBlank() && test(it) }
        val able = all.filter { it.config.contains(if (input) SemanticsActions.SetText else SemanticsActions.OnClick) }
        return able.firstOrNull { has(it) { w -> w.equals(target, true) } }
            ?: able.firstOrNull { has(it) { w -> word.containsMatchIn(w) } }
            ?: all.firstOrNull { has(it) { w -> w.equals(target, true) } }
            ?: all.firstOrNull { has(it) { w -> word.containsMatchIn(w) } }
            ?: (if (input) able.singleOrNull() else null)
            ?: error("nothing on the screen is called \"$target\"")
    }

    /** Where a thing on the board is, by its id, title or text. A frame is taken by its edge, because things lie on it. */
    /** The middle of the open board, in dp. A panel beside it can take a part of the screen. */
    private fun middle(): Offset {
        val b = nodes().firstOrNull { it.words().second == "Board" }?.boundsInRoot
        return if (b != null && b.width > 100 * density && b.height > 100 * density) Offset(b.center.x / density, b.center.y / density)
        else Offset(if (folded) 208f else 355.5f, if (folded) 328.5f else 471f)
    }

    private fun thing(target: String, from: String): Offset? {
        val file = File(app.filesDir, "boards").walkTopDown().firstOrNull { it.name == "board.json" } ?: return null
        val board = JSONObject(file.readText())
        val cam = board.optJSONObject("camera") ?: JSONObject()
        val zoom = cam.optDouble("zoom", 1.0)
        val items = board.getJSONArray("items").let { a -> (0 until a.length()).map(a::getJSONObject) }
        val words = target.lowercase().split(Regex("[^a-z0-9]+")).toSet()
        fun named(i: JSONObject) = listOf(i.optString("title"), i.optString("text")).filter { it.isNotBlank() }
        val item = items.firstOrNull { it.optString("id").lowercase() in words } ?: items.firstOrNull { i -> named(i).any { it.equals(target, true) } }
            ?: items.firstOrNull { i -> named(i).any { target.contains(it, true) || it.contains(target, true) } } ?: return null
        if (nodes().none { it.words().second == "Board" }) error("no board is open now. Open it first: tap its name")
        val middle = middle()
        val x = (item.optDouble("x", 0.0) - cam.optDouble("centerX", 0.0)) * zoom + middle.x
        val y = (item.optDouble("y", 0.0) - cam.optDouble("centerY", 0.0)) * zoom + middle.y
        val w2 = item.optDouble("w", 0.0) * zoom / 2
        val h2 = item.optDouble("h", 0.0) * zoom / 2
        if (from.isBlank() && item.optString("kind") == "Frame") return Offset((x - w2 + 3).toFloat() * density, y.toFloat() * density)
        return Offset((x + side(from, "left", "right") * w2).toFloat() * density, (y + side(from, "top", "bottom") * h2).toFloat() * density)
    }

    private fun side(from: String, low: String, high: String) = if (from.contains(low)) -1.0 else if (from.contains(high)) 1.0 else 0.0

    /** A button or word on the screen first, and else a thing on the board. With "from", that edge or corner of it. */
    private fun place(s: JSONObject): Any {
        val target = s.optString("target")
        val from = s.optString("from").lowercase()
        if (target.isBlank()) return s.at("x", "y")
        val exact = target.lowercase().split(Regex("[^a-z0-9]+")).any { it.matches(Regex("[a-z][0-9]{1,2}")) }
        val n = (if (exact) thing(target, from) else null) ?: runCatching { find(target, false) }.getOrElse { thing(target, from) ?: throw it }
        if (n !is SemanticsNode || from.isBlank()) return n
        val b = n.boundsInRoot
        return Offset(b.center.x + (side(from, "left", "right") * b.width / 2).toFloat(), b.center.y + (side(from, "top", "bottom") * b.height / 2).toFloat())
    }

    private fun on(n: SemanticsNode) = compose.onNode(SemanticsMatcher("that one") { it.id == n.id })

    /** A finger on a button. In a window that never stands still, the button's own action does the same. */
    private fun press(n: SemanticsNode) {
        val still = extra().isEmpty()
        val action = n.config.getOrNull(SemanticsActions.OnClick)?.action
        if (n.config.contains(SemanticsProperties.Disabled)) error("that button is disabled")
        if (still || action == null) quietly { on(n).performClick() } else action.invoke()
    }

    /** The finger is down and up again before the waiting starts, so running out of patience there is not a failure. */
    private fun quietly(what: () -> Unit) {
        try {
            what()
        } catch (t: Throwable) {
            if (!t.javaClass.simpleName.contains("NotIdle")) throw t
        }
    }

    /** A touch somewhere on the screen. With a menu or window on top, a touch beside it only closes that. */
    private fun touch(what: androidx.compose.ui.test.TouchInjectionScope.() -> Unit) {
        if (extra().isNotEmpty()) scenario?.onActivity { it.onBackPressedDispatcher.onBackPressed() } else quietly { compose.onRoot().performTouchInput(what) }
    }

    private fun JSONObject.at(x: String, y: String) = Offset(getDouble(x).toFloat() * density, getDouble(y).toFloat() * density)

    private fun act(s: JSONObject) {
        val target = s.optString("target")
        when (val what = s.optString("do").lowercase()) {
            "look", "wait" -> compose.mainClock.advanceTimeBy(1000)
            "tap" -> when (val p = place(s)) {
                is Offset -> touch { click(p) }
                else -> press(p as SemanticsNode)
            }
            "double_tap" -> when (val p = place(s)) {
                is Offset -> touch { doubleClick(p) }
                else -> on(p as SemanticsNode).performTouchInput { doubleClick() }
            }
            "long_press" -> when (val p = place(s)) {
                is Offset -> touch { longClick(p) }
                else -> on(p as SemanticsNode).performTouchInput { longClick() }
            }
            "type" -> {
                val field = find(target, true)
                val done = field.config.getOrNull(SemanticsActions.SetText)?.action?.invoke(AnnotatedString(s.optString("text"))) ?: false
                if (!done) on(field).performTextReplacement(s.optString("text"))
                // A box outside a window has no Save button: the keyboard's own Done key ends the writing.
                if (field.id !in extra() && field.config.getOrNull(SemanticsProperties.ImeAction) == ImeAction.Done) {
                    settle()
                    nodes().firstOrNull { it.id == field.id }?.config?.getOrNull(SemanticsActions.OnImeAction)?.action?.invoke()
                }
            }
            "drag" -> {
                if (s.optDouble("dx", 0.0) == 0.0 && s.optDouble("dy", 0.0) == 0.0) error("a drag needs dx or dy: how far to go")
                val from = place(s).let { p -> if (p is Offset) p else (p as SemanticsNode).boundsInRoot.center }
                val to = from + Offset(s.optDouble("dx", 0.0).toFloat() * density, s.optDouble("dy", 0.0).toFloat() * density)
                touch { swipe(from, to, durationMillis = 400) }
            }
            "scroll" -> {
                val lists = compose.onAllNodes(SemanticsMatcher("scrolls") { it.config.contains(SemanticsActions.ScrollBy) }).fetchSemanticsNodes()
                (if (lists.isEmpty()) compose.onRoot() else on(lists.first())).performTouchInput {
                    when (s.optString("direction").lowercase()) {
                        "up" -> swipeDown()
                        "left" -> swipeRight()
                        "right" -> swipeLeft()
                        else -> swipeUp()
                    }
                }
            }
            "back" -> scenario?.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            "reopen" -> launch()
            "fold", "unfold" -> {
                val onBoard = nodes().any { it.words().second == "Board" }
                folded = what == "fold"
                RuntimeEnvironment.setQualifiers(if (folded) "w416dp-h657dp-xxhdpi" else "w711dp-h942dp-xxhdpi")
                launch()
                if (onBoard) on(find("Sample Board", false)).performClick()
            }
            else -> error("there is no step called \"$what\"")
        }
        settle()
    }

    /** The screen as it is drawn, one dot per dp, packed small. For what has no words, like lines around a picked thing. */
    private fun picture(wide: Int, high: Int): String = runCatching {
        val sharp = System.getProperty("night.sharp")?.toIntOrNull() ?: 1  // more dots per dp, for pictures that he looks at
        val w = wide * sharp
        val h = high * sharp
        val bitmap = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        scenario!!.onActivity { a ->
            val canvas = android.graphics.Canvas(bitmap)
            canvas.scale(sharp / density, sharp / density)
            a.window.decorView.draw(canvas)
        }
        val px = IntArray(w * h).also { bitmap.getPixels(it, 0, w, 0, 0, w, h) }
        val raw = ByteArray(px.size * 3)
        px.forEachIndexed { i, p -> raw[i * 3] = (p shr 16).toByte(); raw[i * 3 + 1] = (p shr 8).toByte(); raw[i * 3 + 2] = p.toByte() }
        val packed = java.io.ByteArrayOutputStream().also { out -> java.util.zip.DeflaterOutputStream(out).use { it.write(raw) } }
        java.util.Base64.getEncoder().encodeToString(packed.toByteArray())
    }.getOrDefault("")

    /** Words that don't fit in their place: broken in the middle, or partly outside of it. */
    private fun cut(): JSONArray {
        val out = JSONArray()
        roots().forEach { root ->
            runCatching { root.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false) }.getOrDefault(emptyList()).forEach { n ->
                runCatching {
                    val get = n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action
                    val found = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
                    if (get != null && !n.config.contains(SemanticsActions.SetText) && get(found) && found.isNotEmpty()) {
                        val l = found[0]
                        val text = l.layoutInput.text.text
                        val b = n.boundsInRoot
                        val at = n.positionInRoot
                        val seen = mutableListOf<String>()
                        var broken = false
                        for (i in 0 until l.lineCount) {
                            val from = l.getLineStart(i)
                            val to = l.getLineEnd(i, visibleEnd = true)
                            if (l.isLineEllipsized(i)) return@runCatching
                            if (i < l.lineCount - 1 && to > from && to < text.length && text[to - 1].isLetter() && text[to].isLetter()) broken = true
                            val middle = at.y + (l.getLineTop(i) + l.getLineBottom(i)) / 2
                            if (middle < b.top || middle > b.bottom) continue
                            var end = to
                            while (end > from && at.x + l.getHorizontalPosition(end, true) > b.right + 2 * density) end--
                            seen += text.substring(from, end).trim()
                        }
                        val whole = text.filter { !it.isWhitespace() }
                        val all = seen.joinToString("").filter { !it.isWhitespace() }
                        if (all.isNotEmpty() && (broken || all != whole)) out.put(JSONObject().put("text", text.take(60)).put("seen", seen.joinToString(" / ").take(60)))
                    }
                }
            }
        }
        return out
    }

    /** Which lines of the app's own code ran since the last look. Only when that was asked for. */
    private fun ran(): JSONObject? = if (System.getProperty("night.classes") == null) null else runCatching {
        Class.forName("com.emilioeh.cudo.NightTrace").getMethod("take").invoke(null) as JSONObject
    }.getOrElse { JSONObject().put("error", (it.cause ?: it).toString()) }

    private fun shot(note: String, ok: Boolean) = JSONObject().put("ok", ok).put("note", note)
        .put("width", if (folded) 416 else 711).put("height", if (folded) 657 else 942)
        .put("middle", JSONArray(listOf(middle().x.toDouble(), middle().y.toDouble())))
        .put("screen", screen()).put("cut", cut()).put("saved", saved())
        .put("picture", if (folded) picture(416, 657) else picture(711, 942))
        .put("asked", JSONArray(askers.toList().also { askers.clear() }))
        .put("ran", ran())  // last, because taking the picture is what draws

    @Test fun play() {
        compose.mainClock.autoAdvance = false
        runCatching {
            Class.forName("androidx.test.espresso.IdlingPolicies").getMethod("setMasterPolicyTimeout", Long::class.javaPrimitiveType, java.util.concurrent.TimeUnit::class.java)
                .invoke(null, 8L, java.util.concurrent.TimeUnit.SECONDS)
        }
        val scripts = JSONArray(File(System.getProperty("night.in")!!).readText())
        val out = JSONArray()
        for (i in 0 until scripts.length()) {
            File(app.applicationInfo.dataDir).walkBottomUp().filter { it.isFile }.forEach { it.delete() }
            app.getSharedPreferences("cudo_prefs", 0).edit().clear().commit()
            folded = true
            RuntimeEnvironment.setQualifiers("w416dp-h657dp-xxhdpi")
            val seen = JSONArray()
            try {
                asked = 0
                patient = false
                standIn()
                seed()
                launch()
                // A slow computer can need several looks until the list of boards is there, now and then a second start.
                fun listed() = nodes().any { it.words().toList().any { w -> w == "Sample Board" } }
                for (n in 0 until 24) if (!listed()) {
                    if (n == 12) launch() else settle()
                }
                on(find("Sample Board", false)).performClick()
                patient = true
                settle()
                seen.put(shot("The app is open on Sample Board.", true))
                val steps = scripts.getJSONArray(i)
                for (k in 0 until steps.length()) {
                    val s = steps.getJSONObject(k)
                    patient = k == steps.length() - 1 || s.optString("do") == "wait"
                    val wrong = runCatching { act(s) }.exceptionOrNull()
                    seen.put(if (wrong == null) shot("", true) else shot((wrong.message ?: wrong.javaClass.simpleName).take(220), false))
                    if (wrong != null) break
                }
            } catch (t: Throwable) {
                seen.put(JSONObject().put("ok", false).put("crash", true).put("note", "The app crashed: " + (t.toString()).take(500)))
            } finally {
                runCatching { scenario?.close() }
                scenario = null
            }
            out.put(seen)
            File(System.getProperty("night.out")!!).writeText(out.toString())
        }
    }
}
