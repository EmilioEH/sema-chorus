package com.emilioeh.semachorus.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.emilioeh.semachorus.*

@Composable
fun ReviewPage(ui: Ui, itemId: Int, beside: Boolean) {
    val item = ui.world.item(itemId)
    val job = ui.world.job(item?.jobId)
    if (item == null || job == null) { LaunchedEffect(itemId) { ui.model.here = ui.here.copy(places = ui.here.places.filterNot { it == Place.Review(itemId) }) }; return }
    val project = ui.world.project(item.projectId)?.name ?: ""
    /** Your decision, with a few seconds to take it back. Then the next thing. */
    fun decide(says: String, action: () -> Unit) { ui.model.act(says, action); ui.model.here = ui.here.copy(places = ui.here.places.filterNot { it == Place.Review(itemId) }) }

    Column(Modifier.fillMaxSize()) {
        val sub = if (item.kind == Kind.BUILD) "$project, build ${buildName(item.build)}" + (if (item.tried && item.open) ", tried" else "") else project
        Header(ui, job.title, sub, pushed = !beside, tag = ui.world.madeUp(item))
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 14.dp)) {
            Column(Modifier.widthIn(max = 620.dp)) {
                if (!item.open) Outcome(ui, item)
                when (item.kind) {
                    Kind.BUILD -> Build(ui, item, job, ::decide)
                    Kind.PLAN -> PlanPage(ui, item, job, ::decide)
                    Kind.PICK -> Pick(ui, item, ::decide)
                    Kind.QUESTION, Kind.STUCK -> Choices(ui, item, job, ::decide)
                }
            }
        }
        if (item.kind == Kind.PLAN && item.open) {
            Thin()
            Row(Modifier.padding(horizontal = 20.dp, vertical = 6.dp).widthIn(max = 620.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Pill("Change it", { ui.words.requestFocus() }, Modifier.weight(1f), Fill.OUTLINE, big = true)
                Pill("Start", { decide("Started") { ui.director.approve(item.id) } }, Modifier.weight(1f), Fill.SOLID, big = true)
            }
        }
    }
}

@Composable
private fun Outcome(ui: Ui, item: Item) {
    Row(Modifier.fillMaxWidth().padding(bottom = 14.dp).clip(RoundedCornerShape(14.dp)).background(paint.raised).padding(start = 16.dp, end = 6.dp).heightIn(min = 50.dp), verticalAlignment = Alignment.CenterVertically) {
        Dot(Signal.READY)
        Say("${item.outcome}, ${ago(item.at, ui.now)}", Type.small, modifier = Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 8.dp))
        if (ui.director.canReopen(item.id)) Pill("Reopen", { ui.director.reopen(item.id) }, fill = Fill.PLAIN)
    }
}

/** What the app looked like before the change and after it, side by side. */
@Composable
private fun BeforeAfter(paths: List<String>) {
    val pairs = remember(paths) { paths.groupBy { java.io.File(it).name.removeSuffix(".png").replaceFirst(Regex("^(before|after)-?"), "") }.values.toList() }
    pairs.forEach { pair ->
        Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            pair.forEach { path ->
                val name = if (java.io.File(path).name.startsWith("before")) "Before" else "After"
                val picture = remember(path) { runCatching { android.graphics.BitmapFactory.decodeFile(path)?.asImageBitmap() }.getOrNull() }
                Column(Modifier.weight(1f)) {
                    if (picture != null) Image(picture, "$name the change", Modifier.fillMaxWidth().heightIn(max = 420.dp).clip(RoundedCornerShape(12.dp)).border(1.dp, paint.line, RoundedCornerShape(12.dp)), contentScale = androidx.compose.ui.layout.ContentScale.Fit)
                    else Say("This picture didn't arrive.", Type.small, paint.muted)
                    Say(name, Type.small, paint.muted, Modifier.padding(top = 5.dp))
                }
            }
        }
    }
}

@Composable
private fun Findings(item: Item) {
    Heading(if (item.realBuild) "What I checked" else "Look closely at", Modifier.padding(top = 16.dp, bottom = 6.dp))
    item.findings.forEach { f ->
        Row(Modifier.padding(vertical = 4.dp)) {
            Box(Modifier.padding(top = 7.dp)) { Dot(f.signal, 7.dp) }
            Say(f.text, modifier = Modifier.padding(start = 12.dp))
        }
    }
}

@Composable
private fun Build(ui: Ui, item: Item, job: Job, decide: (String, () -> Unit) -> Unit) {
    var dropping by remember { mutableStateOf(false) }
    var showDiff by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var keeping by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val onGitHub = item.realBuild && job.prNumber != null
    val leave = { ui.model.here = ui.here.copy(places = ui.here.places.filterNot { it == Place.Review(item.id) }) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val tryIt = { ui.model.open(Place.TryBuild(item.id)) }
    val prLink = item.prUrl ?: job.prUrl
    if (!item.realBuild) {
        ToyPicture(ui.world, item, Modifier.height(206.dp).clickable(role = Role.Button, onClickLabel = "Try it", onClick = tryIt))
    }
    if (item.pictures.isNotEmpty()) BeforeAfter(item.pictures)
    Findings(item)
    if (prLink != null) {
        Spacer(Modifier.height(6.dp))
        Pill("See it on GitHub", {
            runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(prLink))) }
        }, fill = Fill.PLAIN)
    }
    if (item.diff.isNotBlank()) {
        Spacer(Modifier.height(4.dp))
        Pill(if (showDiff) "Hide the code" else "See the code", { showDiff = !showDiff }, fill = Fill.PLAIN)
        if (showDiff) {
            Box(
                Modifier.fillMaxWidth().padding(vertical = 6.dp).clip(RoundedCornerShape(12.dp))
                    .background(paint.raised).border(1.dp, paint.line, RoundedCornerShape(12.dp))
                    .horizontalScroll(rememberScrollState()).padding(12.dp),
            ) {
                Say(
                    item.diff,
                    Type.small.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace),
                    paint.muted,
                )
            }
        }
    }
    problem?.let { Say(it, modifier = Modifier.padding(top = 10.dp)) }
    Spacer(Modifier.height(14.dp))
    // A change to an app that has to be built on GitHub first. There is nothing here to open, and that gets said.
    val opens = !item.realBuild || item.webPreviewPath != null
    if (!item.open) { if (opens) Pill("Open this build", tryIt, Modifier.fillMaxWidth(), Fill.OUTLINE, big = true); return }
    val bench = ui.model.fromBench(item)
    if (item.install != null) {
        Pill("Get this build", { runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(item.install))) }.onFailure { problem = "I couldn't open your browser." }; ui.director.tried(item.id) }, Modifier.fillMaxWidth(), if (item.tried) Fill.OUTLINE else Fill.SOLID, big = true)
        Say("It downloads from GitHub in your browser. Open the file to install it, and see if it does what you meant.", Type.small, paint.muted, Modifier.padding(top = 6.dp, bottom = 14.dp))
    } else if (!opens) Say("This app has to be put together on GitHub before it can run, so I can't open it here. The changed code and the checks are what there is to go by.", Type.small, paint.muted, Modifier.padding(bottom = 14.dp))
    val tryLabel = if (item.realBuild) "Try it" else "Install and try it"
    if (!item.tried && opens) { Pill(tryLabel, tryIt, Modifier.fillMaxWidth(), Fill.SOLID, big = true); return }
    Say(if (opens) "How did it look?" else "What do you want to do with it?", Type.row)
    Spacer(Modifier.height(6.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        val keep = {
            if (onGitHub || bench) keeping = true else decide("Kept") { ui.director.keep(item.id) }
        }
        val fix = item.fix
        if (fix != null) {
            Pill("Keep it", keep, Modifier.weight(1f), Fill.OUTLINE, big = true)
            Pill(fix, { decide("Fix started") { ui.director.fix(item.id, fix) } }, Modifier.weight(1f), Fill.SOLID, big = true)
        } else {
            Pill("Change something", { ui.words.requestFocus() }, Modifier.weight(1f), Fill.OUTLINE, big = true)
            Pill("Keep it", keep, Modifier.weight(1f), Fill.SOLID, big = true)
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        if (opens) Pill("Try it again", tryIt, fill = Fill.PLAIN) else Spacer(Modifier.width(1.dp))
        Pill("Throw it away", { dropping = true }, fill = Fill.PLAIN)
    }
    if (keeping && bench) Ask("Put it on GitHub?", "“${job.title}” goes to ${ui.world.project(item.projectId)?.name} on GitHub as a change that waits there for you. The main version stays as it is until you merge it.", { if (!busy) keeping = false }) {
        Pill(if (busy) "Talking to GitHub..." else "Keep it", { busy = true; ui.model.keepFromBench(item.id) { why -> busy = false; keeping = false; problem = why; if (why == null) leave() } }, Modifier.fillMaxWidth(), Fill.SOLID, big = true, enabled = !busy)
        Pill("Not now", { keeping = false }, Modifier.fillMaxWidth(), Fill.OUTLINE, big = true, enabled = !busy)
    }
    if (keeping && !bench) Ask("Put it in the main version?", "“${job.title}” goes into the main version of ${ui.world.project(item.projectId)?.name} on GitHub. After that, only a new change can undo it.", { if (!busy) keeping = false }) {
        Pill(if (busy) "Talking to GitHub..." else "Keep it", { busy = true; ui.model.keepOnGitHub(item.id) { why -> busy = false; keeping = false; problem = why; if (why == null) leave() } }, Modifier.fillMaxWidth(), Fill.SOLID, big = true, enabled = !busy)
        Pill("Not now", { keeping = false }, Modifier.fillMaxWidth(), Fill.OUTLINE, big = true, enabled = !busy)
    }
    if (dropping) Ask("Throw this build away?", "${ui.world.project(item.projectId)?.name} stays as it was before “${job.title}”." + if (onGitHub) " The change also goes away on GitHub, and you can't get it back." else "", { dropping = false }) {
        Pill("Throw it away", {
            dropping = false
            if (onGitHub) { ui.model.dropOnGitHub(item.id); leave() } else {
                decide("Thrown away") { ui.director.drop(item.id) }
            }
        }, Modifier.fillMaxWidth(), Fill.SOLID, big = true)
        Pill("Not now", { dropping = false }, Modifier.fillMaxWidth(), Fill.OUTLINE, big = true)
    }
}

@Composable
private fun Choices(ui: Ui, item: Item, job: Job, decide: (String, () -> Unit) -> Unit) {
    Say(item.title, Type.big.copy(fontSize = Type.big.fontSize * .85f))
    Spacer(Modifier.height(8.dp))
    if (item.body.isNotEmpty()) Say(item.body, color = paint.muted)
    if (item.kind == Kind.STUCK) {
        val log = job.steps.firstOrNull { it.id == item.stepId }?.log.orEmpty()
        if (item.open && log.isNotEmpty()) { Heading("What happened", Modifier.padding(top = 14.dp, bottom = 4.dp)); log.forEach { Say(it, Type.small) } }
    }
    Spacer(Modifier.height(14.dp))
    item.options.forEach { o ->
        val chosen = item.outcome?.endsWith(o.label) == true
        Column(
            Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(16.dp)).background(paint.card).border(1.dp, if (chosen) paint.text else paint.line, RoundedCornerShape(16.dp))
                .clickable(item.open, role = Role.Button) { decide("Answered: ${o.label}") { ui.director.decide(item.id, o.label) } }.padding(16.dp),
        ) {
            Say(o.label, Type.row, if (item.open || chosen) paint.text else paint.muted)
            Spacer(Modifier.height(2.dp))
            Say(o.detail, Type.small, paint.muted)
        }
    }
}

@Composable
private fun Pick(ui: Ui, item: Item, decide: (String, () -> Unit) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        item.options.forEachIndexed { i, o ->
            Column(Modifier.weight(1f)) {
                Box(Modifier.fillMaxWidth().height(230.dp).clip(RoundedCornerShape(16.dp)).border(1.dp, if (item.outcome?.endsWith(o.label) == true) paint.text else paint.line, RoundedCornerShape(16.dp))) { RecipeList(large = i == 1, still = true) }
                Spacer(Modifier.height(10.dp))
                Say(o.label, Type.row)
                Say(o.detail, Type.small, paint.muted)
                Spacer(Modifier.height(6.dp))
                if (item.open) Pill("Use ${o.label.lowercase()}", { decide("Answered: ${o.label}") { ui.director.decide(item.id, o.label) } }, Modifier.fillMaxWidth(), if (i == 1) Fill.SOLID else Fill.OUTLINE, big = true)
            }
        }
    }
    Spacer(Modifier.height(10.dp))
    Say(item.body, color = paint.muted)
}

@Composable
private fun PlanPage(ui: Ui, item: Item, job: Job, decide: (String, () -> Unit) -> Unit) {
    Heading("You asked")
    Say("“${job.ask}”", modifier = Modifier.padding(top = 4.dp, bottom = 16.dp))
    job.plan?.let { p ->
        Heading("What you get")
        p.youGet.forEach { Row(Modifier.padding(top = 6.dp)) { Box(Modifier.padding(top = 3.dp)) { Icon(Mark.CHECK, null, paint.muted, 15.dp) }; Say(it, modifier = Modifier.padding(start = 10.dp)) } }
    }
    Heading("Steps", Modifier.padding(top = 18.dp, bottom = 2.dp))
    job.steps.forEachIndexed { i, s ->
        Row(Modifier.padding(vertical = 5.dp)) {
            Box(Modifier.width(24.dp)) { if (s.state == StepState.DONE) Box(Modifier.padding(top = 3.dp)) { Icon(Mark.CHECK, "Done", paint.muted, 15.dp) } else Say("${i + 1}", Type.body, paint.muted) }
            Column {
                Say(s.title, color = if (s.state == StepState.DONE) paint.muted else paint.text)
                val beside = job.steps.filter { it.group == s.group && it.id != s.id }
                if (job.team && s.who != Hat.PLANNER) Say(s.who.label + (if (beside.isNotEmpty()) ", side by side with step ${job.steps.indexOf(beside[0]) + 1}" else ""), Type.small, paint.muted)
            }
        }
    }
    job.plan?.let { p ->
        Heading("Not in this version", Modifier.padding(top = 14.dp))
        p.notNow.forEach { Say(it, modifier = Modifier.padding(top = 5.dp)) }
        Heading("Watch for", Modifier.padding(top = 18.dp))
        Say(p.watchFor, modifier = Modifier.padding(top = 5.dp))
    }
}
