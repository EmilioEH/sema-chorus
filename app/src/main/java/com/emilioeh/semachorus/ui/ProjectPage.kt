package com.emilioeh.semachorus.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.emilioeh.semachorus.*

@Composable
fun ProjectPage(ui: Ui, place: Place.InProject) {
    val project = ui.world.project(place.id)
    if (project == null) { LaunchedEffect(place) { ui.model.open(Place.Projects) }; return }
    Column(Modifier.fillMaxSize()) {
        Header(ui, project.name, ui.world.statusLine(project.id), pushed = !ui.rail, tag = ui.world.isSample(project.id)) { Ring(ui.world.ring(project.id)); Spacer(Modifier.width(10.dp)) }
        Row(Modifier.padding(horizontal = 10.dp)) {
            Tab.entries.forEach { t ->
                val on = t == place.tab
                Column(Modifier.width(IntrinsicSize.Max).clickable(role = Role.Tab) { ui.model.open(place.copy(tab = t)) }.semantics { selected = on }.padding(horizontal = 10.dp)) {
                    Say(t.label, Type.button, if (on) paint.text else paint.muted, Modifier.padding(vertical = 14.dp))
                    Box(Modifier.fillMaxWidth().height(2.dp).background(if (on) paint.text else androidx.compose.ui.graphics.Color.Transparent))
                }
            }
        }
        Thin()
        key(place.tab) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 16.dp)) {
                when (place.tab) {
                    Tab.NOW -> Now(ui, project)
                    Tab.PLAN -> Plans(ui, project)
                    Tab.NOTES -> Notes(ui, project)
                }
            }
        }
    }
}

private val Side = Modifier.padding(horizontal = 20.dp).widthIn(max = 640.dp)

@Composable
private fun Now(ui: Ui, project: Project) {
    val world = ui.world
    val job = world.mainJob(project.id)
    val app = world.keptBuild(project)
    if (app != null) Column(Side.padding(bottom = 16.dp)) { Pill("Open ${project.name}", { ui.model.open(Place.TryBuild(app.id)) }, Modifier.fillMaxWidth(), Fill.SOLID, big = true) }
    if (job == null) { Nothing("Nothing running", "Say what ${project.name} needs, in the bar below.") {}; return }
    Live(ui, job)
    val waiting = world.waitingItems(project.id)
    if (waiting.isNotEmpty()) {
        Heading("Needs you", Modifier.padding(start = 20.dp, top = 20.dp))
        waiting.forEachIndexed { i, it -> ItemRow(ui, it, project = false); if (i < waiting.lastIndex) Thin(Modifier.padding(start = 42.dp, end = 20.dp)) }
    }
    val next = world.jobsOf(project.id).filter { it.live && it.working && it.id != job.id }
    if (next.isNotEmpty()) {
        Heading("Next in line", Modifier.padding(start = 20.dp, top = 20.dp, bottom = 2.dp))
        next.forEach { Say(it.title, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) }
    }
    val done = world.doneItems(project.id)
    if (done.isNotEmpty()) { Heading("Done", Modifier.padding(start = 20.dp, top = 20.dp)); done.take(6).forEach { DoneRow(ui, it) } }
}

/** What is going on, at a glance. One agent is one line. A team's line splits where they work side by side. */
@Composable
private fun Live(ui: Ui, job: Job) {
    val now = job.steps.filter { it.state == StepState.WORKING }
    Card(Side) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Say(job.title, Type.row, modifier = Modifier.weight(1f), lines = 1)
            if (job.team) Say("Team", Type.small, paint.muted)
        }
        Spacer(Modifier.height(10.dp))
        if (job.steps.isNotEmpty()) Strand(ui.world, job)
        else Say(ui.world.stopped(job) ?: if (job.phase == Phase.ASKING) "Sema asked you something in the chat." else "Reading your words and writing the plan.", Type.small, paint.muted)
        if (now.isNotEmpty()) Spacer(Modifier.height(8.dp))
        now.forEach { s ->
            Row(Modifier.padding(top = 6.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
                Box(Modifier.padding(top = 6.dp)) { Dot(Signal.WORKING) }
                Column(Modifier.padding(start = 12.dp)) {
                    Say(if (job.team) "${s.who.label}: ${s.title.replaceFirstChar { it.lowercase() }}" else s.title)
                    Say(s.log.lastOrNull() ?: "Starting", Type.small, paint.muted)
                }
            }
        }
        if (job.steps.isNotEmpty()) ui.world.stopped(job)?.let { Say(it, Type.small, paint.muted, Modifier.padding(top = 8.dp)) }
        if (job.waitsFor != null) { Pill("Open Settings", { ui.model.open(Place.Options) }, Modifier.fillMaxWidth().padding(top = 12.dp), Fill.OUTLINE, big = true); return@Card }
        if (ui.world.waitsBehind(job) != null) return@Card
        val runs = job.phase == Phase.PLANNING || job.phase == Phase.WORKING && job.working
        if (runs) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Say(when { ui.world.trouble.stops -> "Paused by the phone"; job.paused -> "Paused by you"; now.isEmpty() && ui.world.othersTurn(job) -> "Waiting its turn"; now.isEmpty() && ui.busy == Busy.TALKING -> "Answering you first"; else -> "" }, Type.small, paint.muted, Modifier.weight(1f))
            if (!ui.world.trouble.stops) Pill(if (job.paused) "Continue" else "Pause", { ui.director.pause(job.id, !job.paused) })
        }
    }
}

@Composable
fun Strand(world: World, job: Job) {
    val groups = job.steps.groupBy { it.group }.toSortedMap().values.toList()
    val split = groups.any { it.size > 1 }
    val signals = job.steps.associate { it.id to world.signalOf(it, job) }
    val colors = Signal.entries.associateWith { it.color() }
    val beat = pulse(Signal.WORKING in signals.values)
    val measure = rememberTextMeasurer()
    val ink = paint.text; val muted = paint.muted; val track = Signal.NONE.color()
    val told = job.steps.joinToString(", ") { "${it.short}: ${signals.getValue(it.id).spoken}" }
    Canvas(Modifier.fillMaxWidth().height(if (split) 108.dp else 46.dp).semantics { contentDescription = told }) {
        val gap = size.width / groups.size
        val mid = if (split) size.height * .48f else 14.dp.toPx()
        val lane = 26.dp.toPx()
        fun at(g: Int, lane2: Int) = Offset(gap * (g + .5f), if (groups[g].size > 1) mid + (if (lane2 == 0) -lane else lane) else mid)
        val w = 2.2.dp.toPx()
        for (g in 1 until groups.size) groups[g].forEachIndexed { b, to ->
            groups[g - 1].forEachIndexed { a, _ ->
                val p = at(g - 1, a); val q = at(g, b)
                val s = signals.getValue(to.id)
                val half = (q.x - p.x) / 2
                val path = Path().apply { moveTo(p.x, p.y); cubicTo(p.x + half, p.y, q.x - half, q.y, q.x, q.y) }
                drawPath(path, if (s == Signal.NONE) track else colors.getValue(s).copy(alpha = if (s == Signal.WORKING) beat else 1f),
                    style = Stroke(w, cap = StrokeCap.Round, pathEffect = if (s == Signal.WORKING) PathEffect.dashPathEffect(floatArrayOf(w * 2.4f, w * 2.8f)) else null))
            }
        }
        groups.forEachIndexed { g, steps -> steps.forEachIndexed { b, s ->
            val c = at(g, b); val sig = signals.getValue(s.id)
            if (sig == Signal.NONE) { drawCircle(track, 5.dp.toPx(), c); } else drawCircle(colors.getValue(sig).copy(alpha = if (sig == Signal.WORKING) beat else 1f), 5.dp.toPx(), c)
            val label = measure.measure(s.short, Type.small.copy(color = if (sig == Signal.WORKING || sig == Signal.DECIDE || sig == Signal.PROBLEM) ink else muted), overflow = TextOverflow.Ellipsis, maxLines = 1, constraints = Constraints(maxWidth = (gap - 4.dp.toPx()).toInt().coerceAtLeast(1)))
            val above = steps.size > 1 && b == 0
            drawText(label, topLeft = Offset(c.x - label.size.width / 2, if (above) c.y - 9.dp.toPx() - label.size.height else c.y + 9.dp.toPx()))
        } }
    }
}

@Composable
private fun Plans(ui: Ui, project: Project) {
    val jobs = ui.world.jobsOf(project.id).filter { it.steps.isNotEmpty() }
    if (jobs.isEmpty()) { Nothing("No plan yet", "Say what you want. Sema writes the plan, and you read it before anything starts.") {}; return }
    val main = ui.world.mainJob(project.id)
    jobs.sortedWith(compareBy({ it.id != main?.id }, { !it.live }, { -it.id })).forEach { job ->
        var open by remember(job.id) { mutableStateOf(job.live) }
        Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { open = !open }.heightIn(min = 52.dp).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Say(job.title, Type.row)
                Say(if (job.phase == Phase.DROPPED) "Thrown away" else "${job.steps.count { it.state == StepState.DONE }} of ${job.steps.size} done", Type.small, paint.muted)
            }
            Icon(if (open) Mark.CLOSE else Mark.DOWN, if (open) "Hide the steps" else "Show the steps", paint.muted, 14.dp)
        }
        if (open) job.steps.forEachIndexed { i, s -> StepRow(ui, job, s, i) }
        Spacer(Modifier.height(8.dp)); Thin(Modifier.padding(horizontal = 20.dp)); Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun StepRow(ui: Ui, job: Job, step: Step, i: Int) {
    var open by remember(job.id, step.id) { mutableStateOf(false) }
    val word = when (step.state) {
        StepState.DONE -> "Done"; StepState.WORKING -> "Working"; StepState.WAITING -> "Needs you"; StepState.STUCK -> "Stuck"; StepState.SKIPPED -> "Left out"; StepState.QUEUED -> ""
    }
    Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Show more") { open = !open }.padding(horizontal = 20.dp, vertical = 11.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Box(Modifier.padding(top = 2.dp)) { StepMark(step) }
            Say(step.title, Type.body, if (step.state == StepState.SKIPPED) paint.faint else paint.text, Modifier.weight(1f).padding(horizontal = 12.dp))
            Say(word, Type.small, paint.muted, Modifier.padding(top = 2.dp))
        }
        if (open) Column(Modifier.padding(start = 29.dp, top = 6.dp)) {
            if (job.team) Say(step.who.label, Type.small, paint.muted)
            step.log.forEach { Say(it, Type.small, paint.muted) }
            if (step.log.isEmpty()) Say(when (step.state) { StepState.QUEUED -> "Not started yet."; StepState.SKIPPED -> "Sema goes past this step."; StepState.WORKING -> "Starting."; else -> "No notes for this step." }, Type.small, paint.muted)
            val item = ui.world.waitingItems(job.projectId).firstOrNull { it.jobId == job.id && it.stepId == step.id }
            when {
                item != null -> Pill(item.button, { ui.model.review(item.id) })
                step.state == StepState.QUEUED -> Pill("Leave this out", { ui.model.act("Step left out") { ui.director.skip(job.id, step.id, true) } }, fill = Fill.OUTLINE)
                step.state == StepState.SKIPPED && job.phase in listOf(Phase.WORKING, Phase.PLAN_READY) -> Pill("Put it back", { ui.director.skip(job.id, step.id, false) }, fill = Fill.OUTLINE)
            }
        }
    }
}

@Composable
private fun StepMark(step: Step) {
    val color = when (step.state) { StepState.DONE -> Sage; StepState.WORKING -> Lilac; StepState.WAITING -> Ochre; StepState.STUCK -> Brick; else -> paint.edge }
    Box(Modifier.size(17.dp).alpha(pulse(step.state == StepState.WORKING)).border(1.6.dp, color, CircleShape), contentAlignment = Alignment.Center) {
        when (step.state) {
            StepState.DONE -> Icon(Mark.CHECK, null, color, 10.dp)
            StepState.WORKING, StepState.WAITING, StepState.STUCK -> Box(Modifier.size(7.dp).clip(CircleShape).background(color))
            else -> {}
        }
    }
}

@Composable
private fun Notes(ui: Ui, project: Project) {
    val key = "note${project.id}"
    Column(Side) {
        Say("Things Sema keeps in mind for ${project.name}. You both can write here.", Type.small, paint.muted)
        Spacer(Modifier.height(12.dp))
        project.notes.forEach { n ->
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(14.dp)).background(paint.card).border(1.dp, paint.line, RoundedCornerShape(14.dp)).padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(vertical = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) { Say(n.who, Type.small, paint.muted); if (n.problem) { Spacer(Modifier.width(8.dp)); Dot(Signal.PROBLEM, 7.dp) } }
                    Say(n.text)
                }
                IconButton(Mark.CLOSE, "Remove this note", { ui.model.act("Note removed") { ui.director.removeNote(project.id, n.id) } }, color = paint.faint)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            BoxedField(ui.model.draft(key), { ui.model.type(key, it) }, "Add a note", Modifier.weight(1f))
            Pill("Add", { ui.director.note(project.id, ui.model.draft(key)); ui.model.type(key, "") }, Modifier.padding(start = 10.dp), enabled = ui.model.draft(key).isNotBlank())
        }
    }
}
