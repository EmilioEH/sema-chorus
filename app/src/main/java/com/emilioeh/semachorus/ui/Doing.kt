package com.emilioeh.semachorus.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.emilioeh.semachorus.*
import com.emilioeh.semachorus.talk.*
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.sin

/*
 * What Sema is doing, where you can see it. Emilio's two notes on build 113, December 30, 2026: something has to move
 * while Sema works, in Sema's own words, and under the pearl stands the exact step. A tap shows all of it.
 */

/** The job that is running, and its step. */
private fun Ui.running(): Job? = if (busy != Busy.WORKING) null else world.jobs.firstOrNull { j -> !j.paused && (j.phase == Phase.PLANNING || j.steps.any { it.state == StepState.WORKING }) }

/** The exact step, for the line under the pearl. Null when nothing runs. */
fun doingNow(ui: Ui): String? {
    if (ui.world.trouble.hot) return null
    val job = ui.running()
    return when {
        ui.busy == Busy.TALKING && ui.waking -> Did(What.WAKE).says(true)
        ui.busy == Busy.TALKING -> (ui.doing.lastOrNull() ?: Did(What.READ)).says(true)
        job == null -> null
        job.phase == Phase.PLANNING -> "Planning “${job.title}”"
        else -> job.steps.first { it.state == StepState.WORKING }.let { s -> s.log.lastOrNull() ?: s.title }
    }
}

/** Steps can be over in a blink. Each one that shows stays long enough to be read, and then the newest comes. */
@Composable
fun steady(text: String?): String? {
    var shown by remember { mutableStateOf(text) }
    val newest by rememberUpdatedState(text)
    LaunchedEffect(Unit) { snapshotFlow { newest }.collect { shown = it; if (it != null) delay(650) } }
    return if (text == null) null else shown ?: text
}

/** Three beads that hop one after the other: Sema is busy. They stand still when animations are off. */
@Composable
fun Beads(modifier: Modifier = Modifier) {
    val at = if (moves()) rememberInfiniteTransition(label = "beads").animateFloat(0f, 1f, infiniteRepeatable(tween(1300, easing = LinearEasing)), label = "beads") else null
    val colors = listOf(Color(0xFFE79F31), Color(0xFFE15733), Color(0xFFA596C4))
    Row(modifier.clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        colors.forEachIndexed { i, c ->
            Box(Modifier.size(7.dp).graphicsLayer {
                val t = ((at?.value ?: 0f) - i * .14f).mod(1f); val up = if (at != null && t < .4f) sin(t / .4f * PI.toFloat()) else 0f
                translationY = -up * 5.dp.toPx(); alpha = if (at == null) 1f else .55f + .45f * up
            }.clip(CircleShape).background(c))
        }
    }
}

/** Sema's bubble while there are no words of the answer yet. */
@Composable
fun Wait(line: String, back: Color) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        Modifier.padding(end = 30.dp, top = 5.dp, bottom = 5.dp).clip(shape).background(if (back == paint.card) paint.back else paint.card).border(1.dp, paint.line, shape).padding(horizontal = 14.dp, vertical = 11.dp)
            .clearAndSetSemantics { contentDescription = "Sema is busy: $line"; liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
    ) { Beads(); Spacer(Modifier.width(11.dp)); Say(line, color = paint.muted, modifier = Modifier.weight(1f, fill = false)) }
}

/** The last answer that has something to show. */
fun lastShown(all: List<Msg>) = all.lastOrNull { !it.mine && (it.did.isNotEmpty() || it.took != null) }

private fun seconds(ms: Long) = if (ms < 50) "" else "%.1f s".format(java.util.Locale.US, ms / 1000f)

/** Everything Sema did for one answer, or is doing right now when [msg] is null. */
@Composable
fun Behind(ui: Ui, all: List<Msg>, msg: Msg?, close: () -> Unit) {
    val job = if (msg == null) ui.running() else null
    val live = msg == null && ui.busy == Busy.TALKING
    val about = msg ?: if (live || job != null) null else lastShown(all)
    Dialog(close) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 16.dp).widthIn(max = 520.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(paint.card).border(1.dp, paint.line, RoundedCornerShape(22.dp))) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(start = 22.dp, end = 22.dp, top = 22.dp)) {
                Say(if (job != null) "What I'm working on" else if (live) "What I'm doing" else "How I got there", Type.title, modifier = Modifier.semantics { heading() })
                when {
                    job != null -> Working(job)
                    live -> { asked(all, Int.MAX_VALUE)?.let { Asked(it) }; ui.doing.ifEmpty { listOf(Did(if (ui.waking) What.WAKE else What.READ)) }.let { d -> d.forEachIndexed { i, x -> Step(x, i == d.lastIndex) } } }
                    about == null -> Say("Nothing yet. When I answer you, everything I do for it shows up here.", color = paint.muted, modifier = Modifier.padding(top = 8.dp))
                    else -> {
                        asked(all, about.id)?.let { Asked(it) }
                        about.did.forEach { Step(it, false) }
                        about.took?.let { Say(it, Type.small, paint.faint, Modifier.padding(top = 14.dp)) }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
            Pill("Close", close, Modifier.fillMaxWidth().padding(horizontal = 22.dp).padding(bottom = 10.dp), Fill.OUTLINE, big = true)
        }
    }
}

private fun asked(all: List<Msg>, before: Int) = all.lastOrNull { it.mine && it.id < before }?.text

@Composable
private fun Asked(text: String) = Say("“$text”", Type.small, paint.muted, Modifier.padding(top = 6.dp, bottom = 4.dp), lines = 3)

@Composable
private fun Step(did: Did, now: Boolean) {
    val ctx = LocalContext.current
    Row(Modifier.fillMaxWidth().padding(top = 13.dp)) {
        Box(Modifier.height(20.dp), contentAlignment = Alignment.Center) { Dot(if (now) Signal.WORKING else Signal.READY, 7.dp, Modifier.clearAndSetSemantics {}) }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Row(Modifier.fillMaxWidth()) {
                Say(did.says(now), Type.row, modifier = Modifier.weight(1f))
                seconds(did.ms).takeIf { it.isNotEmpty() && !now }?.let { Say(it, Type.small, paint.faint, Modifier.padding(start = 10.dp, top = 1.dp)) }
            }
            did.end?.let { Say(it, Type.small, paint.muted, Modifier.padding(top = 2.dp)) }
            did.thought?.let { t ->
                Column(Modifier.padding(top = 7.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(paint.back).padding(horizontal = 12.dp, vertical = 9.dp)) {
                    Say("What I almost said", Type.small, paint.faint); Say(t, Type.small, paint.muted, Modifier.padding(top = 2.dp))
                }
            }
            did.pages.distinctBy { Lookup.site(it.address) }.take(4).forEach { p ->
                Say(Lookup.site(p.address), Type.small, paint.text, Modifier.clickable(role = Role.Button, onClickLabel = "Open the page") { runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(p.address))) } }.padding(vertical = 7.dp))
            }
        }
    }
}

/** A job can take half an hour. This is all of it, down to the last file. */
@Composable
private fun Working(job: Job) {
    Say(job.title, Type.small, paint.muted, Modifier.padding(top = 6.dp, bottom = 4.dp))
    if (job.phase == Phase.PLANNING) {
        Row(Modifier.padding(top = 13.dp)) { Box(Modifier.height(20.dp), contentAlignment = Alignment.Center) { Dot(Signal.WORKING, 7.dp, Modifier.clearAndSetSemantics {}) }; Say("Writing the plan", Type.row, modifier = Modifier.padding(start = 12.dp)) }
        return
    }
    job.steps.forEach { s ->
        Row(Modifier.fillMaxWidth().padding(top = 13.dp)) {
            Box(Modifier.height(20.dp), contentAlignment = Alignment.Center) { Dot(when (s.state) { StepState.WORKING -> Signal.WORKING; StepState.DONE -> Signal.READY; else -> Signal.NONE }, 7.dp, Modifier.clearAndSetSemantics {}) }
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Say(s.title, Type.row, if (s.state == StepState.QUEUED) paint.muted else paint.text)
                s.log.forEach { Say(it, Type.small, paint.muted, Modifier.padding(top = 2.dp)) }
                if (s.state == StepState.QUEUED) Say("Comes next", Type.small, paint.faint, Modifier.padding(top = 2.dp))
            }
        }
    }
}
