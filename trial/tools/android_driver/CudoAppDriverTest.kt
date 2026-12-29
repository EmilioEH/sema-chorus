package com.emilioeh.cudo

import android.content.Intent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.emilioeh.cudo.data.BoardStore
import com.emilioeh.cudo.model.Item
import com.emilioeh.cudo.model.ItemKind
import com.emilioeh.cudo.model.Palette
import com.emilioeh.cudo.ui.MainActivity
import org.json.JSONObject
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.Socket

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w416dp-h657dp-xxhdpi")
class SemaAppDriverTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val foldedQual = "w416dp-h657dp-xxhdpi"
    private val openQual = "w711dp-h942dp-xxhdpi"
    private var mode = "folded"
    private var screenW = 416
    private var screenH = 657
    private var scenario: ActivityScenario<MainActivity>? = null
    private var lastNodes: List<SemanticsNode> = emptyList()

    private fun seedSampleBoard() {
        val store = BoardStore(File(app.filesDir, "boards"))
        if (store.list().isNotEmpty()) return
        val b1 = Item("b1", ItemKind.Box, -100f, 0f, 90f, 70f, filled = true, color = Palette.BLUE)
        val b2 = Item("b2", ItemKind.Box, 40f, 0f, 90f, 70f, filled = true, color = Palette.PURPLE)
        // Set group via reflection only on commits where Item.group exists.
        runCatching {
            val gf = Item::class.java.getDeclaredField("group")
            gf.isAccessible = true
            gf.set(b1, "g1")
            gf.set(b2, "g1")
        }
        val items = listOf(
            Item("f1", ItemKind.Frame, 0f, -40f, 320f, 220f, title = "Frame 1"),
            b1,
            b2,
            Item("s1", ItemKind.Sticky, -40f, 130f, 120f, 100f, color = Palette.YELLOW, text = "Sample note"),
            Item("t1", ItemKind.Text, 120f, 130f, 180f, 36f, fontSize = 22f, text = "Hello Cudo"),
        )
        val board = store.create().copy(name = "Sample Board", items = items)
        store.save(board)
    }

    private fun launch() {
        scenario?.close()
        scenario = ActivityScenario.launch(Intent(app, MainActivity::class.java))
        compose.waitForIdle()
    }

    private fun labelOf(n: SemanticsNode): String {
        val text = n.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }.orEmpty()
        val desc = n.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ").orEmpty()
        val edit = n.config.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()
        return listOf(text, desc, edit).filter { it.isNotBlank() }.joinToString(" ").trim()
    }

    private fun dumpScreen(): String {
        compose.waitForIdle()
        val density = app.resources.displayMetrics.density.coerceAtLeast(1f)
        val raw = compose.onAllNodes(
            SemanticsMatcher("interesting") { n ->
                n.boundsInRoot.width > 0f && n.boundsInRoot.height > 0f && (
                    n.config.contains(SemanticsActions.OnClick) ||
                        n.config.contains(SemanticsActions.SetText) ||
                        n.config.contains(SemanticsProperties.Text) ||
                        n.config.contains(SemanticsProperties.ContentDescription)
                )
            },
            useUnmergedTree = false,
        ).fetchSemanticsNodes()
            .sortedWith(compareBy({ it.boundsInRoot.top.toInt() / 8 }, { it.boundsInRoot.left.toInt() }))
            .take(80)
        lastNodes = raw
        val sb = StringBuilder("Screen ($mode, ${screenW}x${screenH}dp):\n")
        for ((i, n) in raw.withIndex()) {
            val isInput = n.config.contains(SemanticsActions.SetText)
            val isClick = n.config.contains(SemanticsActions.OnClick)
            val role = n.config.getOrNull(SemanticsProperties.Role)
            val kind = when {
                isInput -> "input"
                role == Role.Button || isClick -> "button"
                else -> "text"
            }
            val text = n.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }.orEmpty().replace("\n", " ").take(80)
            val desc = n.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ").orEmpty().replace("\n", " ").take(80)
            val edit = n.config.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty().replace("\n", " ").take(80)
            val flags = mutableListOf<String>()
            if (n.config.getOrNull(SemanticsProperties.Selected) == true) flags += "selected"
            if (n.config.contains(SemanticsProperties.Disabled)) flags += "disabled"
            val parts = mutableListOf("#${i + 1} [$kind]")
            if (isInput) {
                if (text.isNotEmpty()) parts += "label=\"$text\""
                parts += "value=\"$edit\""
            } else {
                if (text.isNotEmpty()) parts += "\"$text\""
                if (desc.isNotEmpty() && desc != text) parts += "desc=\"$desc\""
            }
            if (flags.isNotEmpty()) parts += flags.joinToString(",")
            val b = n.boundsInRoot
            val x = (b.left / density).toInt()
            val y = (b.top / density).toInt()
            val w = ((b.right - b.left) / density).toInt()
            val h = ((b.bottom - b.top) / density).toInt()
            parts += "(${x},${y} ${w}x${h})"
            val line = parts.joinToString(" ") + "\n"
            if (sb.length + line.length > 4000) {
                sb.append("... (more items omitted)\n")
                break
            }
            sb.append(line)
        }
        return sb.toString().trimEnd()
    }

    private fun resolveIndex(target: String, wantInput: Boolean = false): Int {
        val m = Regex("""^#(\d+)$""").find(target.trim())
        if (m != null) {
            val idx = m.groupValues[1].toInt() - 1
            if (idx in lastNodes.indices) return idx
        }
        if (wantInput) {
            val hit = lastNodes.indexOfFirst { it.config.contains(SemanticsActions.SetText) && labelOf(it).contains(target, ignoreCase = true) }
            if (hit >= 0) return hit
            val anyInput = lastNodes.indexOfFirst { it.config.contains(SemanticsActions.SetText) }
            if (anyInput >= 0) return anyInput
        }
        if (target.isNotBlank()) {
            val exactClick = lastNodes.indexOfFirst { it.config.contains(SemanticsActions.OnClick) && !it.config.contains(SemanticsActions.SetText) && labelOf(it).equals(target, ignoreCase = true) }
            if (exactClick >= 0) return exactClick
            val exactAny = lastNodes.indexOfFirst { labelOf(it).equals(target, ignoreCase = true) }
            if (exactAny >= 0) return exactAny
            val subClick = lastNodes.indexOfFirst { it.config.contains(SemanticsActions.OnClick) && !it.config.contains(SemanticsActions.SetText) && labelOf(it).contains(target, ignoreCase = true) }
            if (subClick >= 0) return subClick
            val hit = lastNodes.indexOfFirst { labelOf(it).contains(target, ignoreCase = true) }
            if (hit >= 0) return hit
        }
        throw IllegalArgumentException("Target '$target' not found on screen")
    }

    private fun interactionFor(idx: Int) =
        lastNodes[idx].id.let { targetId ->
            compose.onNode(SemanticsMatcher("id=$targetId") { it.id == targetId }, useUnmergedTree = false)
        }

    private fun handle(cmd: JSONObject): Pair<Boolean, String> {
        val act = cmd.optString("action").lowercase()
        val density = app.resources.displayMetrics.density.coerceAtLeast(1f)
        return when (act) {
            "open" -> true to "App opened."
            "tap" -> {
                val target = cmd.optString("target")
                val idx = resolveIndex(target)
                interactionFor(idx).performClick()
                compose.waitForIdle()
                true to "Tapped $target."
            }
            "type" -> {
                val target = cmd.optString("target")
                val text = cmd.optString("text")
                val idx = resolveIndex(target, wantInput = true)
                val node = interactionFor(idx)
                try {
                    node.performTextReplacement(text)
                } catch (_: Throwable) {
                    node.performTextInput(text)
                }
                compose.waitForIdle()
                true to "Typed \"$text\" into $target."
            }
            "drag" -> {
                if (cmd.has("target") && cmd.optString("target").isNotBlank()) {
                    val idx = resolveIndex(cmd.optString("target"))
                    val b = lastNodes[idx].boundsInRoot
                    val cx = (b.left + b.right) / 2f
                    val cy = (b.top + b.bottom) / 2f
                    val dx = cmd.optDouble("dx", 100.0).toFloat() * density
                    val dy = cmd.optDouble("dy", 0.0).toFloat() * density
                    compose.onRoot().performTouchInput { swipe(Offset(cx, cy), Offset(cx + dx, cy + dy), durationMillis = 300) }
                } else {
                    val x1 = cmd.optDouble("x1", 100.0).toFloat() * density
                    val y1 = cmd.optDouble("y1", 300.0).toFloat() * density
                    val x2 = cmd.optDouble("x2", 260.0).toFloat() * density
                    val y2 = cmd.optDouble("y2", 300.0).toFloat() * density
                    compose.onRoot().performTouchInput { swipe(Offset(x1, y1), Offset(x2, y2), durationMillis = 300) }
                }
                compose.waitForIdle()
                true to "Dragged."
            }
            "scroll" -> {
                val dir = cmd.optString("direction", "down").lowercase()
                val scrolls = compose.onAllNodes(SemanticsMatcher("scrollable") { it.config.contains(SemanticsActions.ScrollBy) }).fetchSemanticsNodes()
                val target = if (scrolls.isNotEmpty()) {
                    val id = scrolls[0].id
                    compose.onNode(SemanticsMatcher("id=$id") { it.id == id })
                } else {
                    compose.onRoot()
                }
                target.performTouchInput {
                    when (dir) {
                        "up" -> swipeDown()
                        "left" -> swipeRight()
                        "right" -> swipeLeft()
                        else -> swipeUp()
                    }
                }
                compose.waitForIdle()
                true to "Scrolled $dir."
            }
            "back" -> {
                scenario?.onActivity { it.onBackPressedDispatcher.onBackPressed() }
                compose.waitForIdle()
                true to "Pressed back."
            }
            "reopen" -> {
                launch()
                true to "Closed and reopened app."
            }
            "fold" -> {
                RuntimeEnvironment.setQualifiers(foldedQual)
                mode = "folded"; screenW = 416; screenH = 657
                launch()
                true to "Switched to folded screen."
            }
            "unfold" -> {
                RuntimeEnvironment.setQualifiers(openQual)
                mode = "open"; screenW = 711; screenH = 942
                launch()
                true to "Switched to open screen."
            }
            else -> false to "Unknown action: $act"
        }
    }

    @Test fun runDriver() {
        val port = System.getProperty("sema.driver.port")?.toIntOrNull()
            ?: error("Missing -Dsema.driver.port")
        Socket("127.0.0.1", port).use { sock ->
            val reader = BufferedReader(InputStreamReader(sock.getInputStream(), Charsets.UTF_8))
            val writer = BufferedWriter(OutputStreamWriter(sock.getOutputStream(), Charsets.UTF_8))
            fun send(ok: Boolean, note: String) {
                val obj = JSONObject()
                    .put("ok", ok)
                    .put("mode", mode)
                    .put("screen", dumpScreen())
                    .put("note", note)
                writer.write(obj.toString())
                writer.newLine()
                writer.flush()
            }
            try {
                seedSampleBoard()
                launch()
                send(true, "App opened.")
                while (true) {
                    val line = reader.readLine() ?: break
                    val cmd = JSONObject(line)
                    if (cmd.optString("action").lowercase() == "quit") break
                    try {
                        val (ok, note) = handle(cmd)
                        send(ok, note)
                    } catch (t: Throwable) {
                        val msg = (t.message ?: t.javaClass.simpleName).take(200)
                        send(false, "Action failed: $msg")
                    }
                }
            } finally {
                scenario?.close()
            }
        }
    }
}
