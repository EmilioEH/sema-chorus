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
import com.emilioeh.semachorus.*
import com.emilioeh.semachorus.talk.*
import kotlin.math.PI
import kotlin.math.sin

/*
 * What Sema is doing, where you can see it. Emilio's notes on builds 113 and 120, December 30, 2026: something has to move
 * while Sema works, in Sema's own words, and in one place only. A tap shows all of it.
 */

/** The job that is running, and its step. */
fun Ui.running(): Job? = if (busy != Busy.WORKING) null else world.jobs.firstOrNull { j -> !j.paused && (j.phase == Phase.PLANNING || j.steps.any { it.state == StepState.WORKING }) }

/** The exact step. The panel shows it, and a screen reader hears it at the pearl. Null when nothing runs. */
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

/** What the label under the pearl says. Null when nothing runs, and as soon as the answer's first words are there. */
fun labelNow(ui: Ui, waiting: Boolean): String? {
    if (ui.world.trouble.hot) return null
    val job = ui.running()
    return when {
        ui.busy == Busy.TALKING -> if (ui.saying != null && ui.looking == null) null else Waits.label(ui.doing, ui.waking)
        job != null -> (if (job.phase == Phase.PLANNING) "Planning " else "Building ") + (ui.world.project(job.projectId)?.takeIf { !it.unnamed }?.name ?: "your app")
        waiting -> "Thinking"
        else -> null
    }
}

/** The one place that says what goes on. It fades in under the pearl, and fades out when the answer comes. */
@Composable
fun WorkLabel(says: String?, fill: Color, modifier: Modifier, open: () -> Unit) {
    var last by remember { mutableStateOf(says ?: "") }
    if (says != null) last = says
    val seen by if (moves()) animateFloatAsState(if (says != null) 1f else 0f, tween(if (says != null) 220 else 320), label = "label") else rememberUpdatedState(if (says != null) 1f else 0f)
    if (seen < .01f) return
    Row(
        modifier.graphicsLayer { alpha = seen; translationY = (seen - 1f) * 6.dp.toPx() }.clip(CircleShape).background(fill).border(1.dp, paint.line, CircleShape)
            .clickable(enabled = says != null, role = Role.Button, onClickLabel = "See what Sema does", onClick = open)
            .clearAndSetSemantics { contentDescription = "Sema is busy: $last"; liveRegion = LiveRegionMode.Polite; role = Role.Button; onClick("See what Sema does") { open(); true } }
            .padding(start = 12.dp, end = 9.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { Say(last, Type.small, paint.text, Modifier.widthIn(max = 210.dp), lines = 1); Spacer(Modifier.width(5.dp)); Icon(Mark.DOWN, null, paint.muted, 10.dp) }
}

/** Sema's bubble while there are no words of the answer yet: only the dots. What goes on stands under the pearl. */
@Composable
fun Wait(back: Color) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        Modifier.padding(end = 30.dp, top = 5.dp, bottom = 5.dp).clip(shape).background(if (back == paint.card) paint.back else paint.card).border(1.dp, paint.line, shape).padding(horizontal = 14.dp, vertical = 11.dp)
            .clearAndSetSemantics { testTag = "dots" },
        verticalAlignment = Alignment.CenterVertically,
    ) { Beads(Modifier.padding(vertical = 5.dp)) }
}

private fun seconds(ms: Long) = if (ms < 50) "" else "%.1f s".format(java.util.Locale.US, ms / 1000f)

@Composable
fun Asked(text: String) = Say("“$text”", Type.small, paint.muted, Modifier.padding(top = 6.dp, bottom = 4.dp), lines = 3)

@Composable
fun Step(did: Did, now: Boolean) {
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
fun Working(job: Job) {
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
