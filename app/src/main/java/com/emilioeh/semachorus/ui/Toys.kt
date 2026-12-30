package com.emilioeh.semachorus.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.emilioeh.semachorus.*

/*
 * Small pretend apps, so there is something to look at and touch when you try a build.
 * They show the very problem the review talks about, and the next build shows it fixed.
 */

private val Ink = Color(0xFFF2F3F5)
private val Soft = Color(0xFF9A9DA6)
private val Night = Color(0xFF08090A)
private val Row1 = Color(0xFF17191D)

private val Item.fine get() = findings.none { it.problem }

@Composable
fun ToyPicture(world: World, item: Item, modifier: Modifier) {
    Box(modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Night).border(1.dp, paint.line, RoundedCornerShape(16.dp)).semantics { contentDescription = "Picture of the build" }) {
        Box(Modifier.fillMaxSize().clearAndSetSemantics { }) { Toy(world, item, still = true) }
    }
}

@Composable
private fun Toy(world: World, item: Item, still: Boolean) {
    val job = world.job(item.jobId) ?: return
    when (job.look) {
        Look.HABIT_CHART -> HabitChart(item.fine, still)
        Look.HABIT_SETTINGS -> HabitSettings(job.answers.lastOrNull { it.contains("tabs") || it.contains("one") } != "Keep 3 tabs", still)
        Look.RECIPE_ICONS -> RecipeList(job.answers.lastOrNull { it == "Small" || it == "Large" } != "Small", still)
        Look.LIST -> ListToy(world.project(item.projectId)?.name ?: "", item.fine, still)
    }
}

@Composable
private fun Tappable(on: Boolean, onClick: () -> Unit, content: @Composable (Modifier) -> Unit) = content(if (on) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)

@Composable
private fun HabitChart(fixed: Boolean, still: Boolean) {
    var filter by rememberSaveable { mutableIntStateOf(0) }
    val days = listOf(listOf(.45f, .62f, .38f, .8f, .7f, .92f, 1f), listOf(.9f, .7f, .5f, .85f, .4f, .3f, .6f), listOf(.2f, .5f, .45f, .6f, .75f, .8f, .55f))[filter]
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row { Say("Streak", Type.row, Ink, Modifier.weight(1f)); Say("${listOf(12, 5, 3)[filter]} days", Type.small, Soft) }
        if (!still) Row(Modifier.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Walk", "Read", "Water").forEachIndexed { i, t ->
                Box(Modifier.heightIn(min = 48.dp).clickable(role = Role.Tab) { filter = i }, contentAlignment = Alignment.Center) {
                    Box(Modifier.clip(RoundedCornerShape(16.dp)).background(if (i == filter) Color(0xFF2A2D34) else Color.Transparent).border(1.dp, Color(0xFF2A2D34), RoundedCornerShape(16.dp)).padding(horizontal = 14.dp, vertical = 7.dp)) { Say(t, Type.small, Ink) }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.weight(1f).heightIn(max = 320.dp), horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.Bottom) {
            days.forEachIndexed { i, v ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) { Box(Modifier.fillMaxWidth().fillMaxHeight(v).clip(RoundedCornerShape(5.dp)).background(if (fixed) Color(0xFF7FB08A) else Color(0xFF23332A))) }
                    Spacer(Modifier.height(5.dp)); Say("MTWTFSS"[i].toString(), Type.small, Soft)
                }
            }
        }
    }
}

@Composable
private fun HabitSettings(merged: Boolean, still: Boolean) {
    val all = listOf("Remind me each evening", "Start the week on Monday", "Show streaks", "Dark mode")
    val tabs = listOf(listOf(0), listOf(1, 2), listOf(3))
    var on by rememberSaveable { mutableStateOf(listOf(true, true, true, false)) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Say("Settings", Type.row, Ink, Modifier.padding(bottom = 8.dp))
        if (!merged) Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) { listOf("Alerts", "Week", "Look").forEachIndexed { i, t -> Tappable(!still, { tab = i }) { m -> Say(t, Type.small, if (tab == i) Ink else Soft, m.heightIn(min = 40.dp).padding(vertical = 10.dp)) } } }
        (if (merged) all.indices.toList() else tabs[tab]).forEach { i ->
            Tappable(!still, { on = on.toMutableList().also { it[i] = !it[i] } }) { m ->
                Row(m.fillMaxWidth().heightIn(min = if (still) 34.dp else 52.dp), verticalAlignment = Alignment.CenterVertically) {
                    Say(all[i], Type.small, Ink, Modifier.weight(1f))
                    Box(Modifier.size(38.dp, 22.dp).clip(CircleShape).background(if (on[i]) Color(0xFF7FB08A) else Color(0xFF34373F)).padding(3.dp), contentAlignment = if (on[i]) Alignment.CenterEnd else Alignment.CenterStart) { Box(Modifier.size(16.dp).clip(CircleShape).background(Ink)) }
                }
            }
        }
    }
}

@Composable
fun RecipeList(large: Boolean, still: Boolean) {
    val size = if (large) 40.dp else 26.dp
    var open by rememberSaveable { mutableIntStateOf(-1) }
    Column(Modifier.fillMaxSize().background(Night).padding(horizontal = 14.dp, vertical = 12.dp)) {
        listOf("Lemon pasta" to "20 min", "Black beans" to "1 hour", "Flatbread" to "35 min", "Corn soup" to "30 min", "Roast squash" to "50 min").take(if (large) 4 else 5).forEachIndexed { i, (name, time) ->
            Tappable(!still, { open = if (open == i) -1 else i }) { m ->
                Row(m.fillMaxWidth().padding(vertical = if (large) 5.dp else 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(size).clip(CircleShape).background(listOf(Color(0xFFCDB35B), Color(0xFF5B4B57), Color(0xFFB98D62), Color(0xFFD6A13F), Color(0xFFB8622F))[i]))
                    Spacer(Modifier.width(12.dp))
                    Column { Say(name, Type.small, Ink, lines = 1); if (large || open == i) Say(if (open == i) "$time. Open the steps." else time, Type.small.copy(fontSize = Type.small.fontSize * .88f), Soft, lines = 1) }
                }
            }
        }
    }
}

@Composable
private fun ListToy(name: String, fixed: Boolean, still: Boolean) {
    var rows by rememberSaveable { mutableStateOf(listOf("Short one", "A much longer name that has to fit on the cover screen too", "Another one")) }
    var done by rememberSaveable { mutableStateOf(listOf<Int>()) }
    var adding by rememberSaveable { mutableStateOf("") }
    Column((if (still) Modifier.fillMaxSize() else Modifier.fillMaxSize().verticalScroll(rememberScrollState())).padding(16.dp)) {
        Say(name, Type.row, Ink, Modifier.padding(bottom = 10.dp))
        rows.forEachIndexed { i, t ->
            Tappable(!still, { done = if (i in done) done - i else done + i }) { m ->
                Row(m.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(10.dp)).background(Row1).padding(horizontal = 12.dp, vertical = if (still) 8.dp else 13.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(16.dp).clip(CircleShape).background(if (i in done) Color(0xFF7FB08A) else Color.Transparent).border(1.5.dp, if (i in done) Color(0xFF7FB08A) else Soft, CircleShape))
                    Say(t, Type.small, if (i in done) Soft else Ink, Modifier.padding(start = 12.dp).then(if (fixed) Modifier else Modifier.widthIn(max = 150.dp)), lines = if (fixed) 3 else 1)
                }
            }
        }
        if (!still) Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Paper(true) {
                Field(adding, { adding = it }, "Add one", Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(Row1).padding(13.dp), 1)
                Pill("Add", { if (adding.isNotBlank()) { rows = rows + adding.trim(); adding = "" } }, Modifier.padding(start = 8.dp))
            }
        }
    }
}

/** The whole screen is the pretend build, with a strip on top that says so. */
@Composable
fun TryPage(model: ChorusModel, world: World, itemId: Int) {
    val item = world.item(itemId)
    if (item == null) { LaunchedEffect(Unit) { model.back() }; return }
    val project = world.project(item.projectId)?.name ?: ""
    val isWeb = item.webPreviewPath != null
    var ready by rememberSaveable(itemId) { mutableStateOf(item.tried || isWeb) }
    val bar = remember { Animatable(0f) }
    LaunchedEffect(itemId) {
        if (!ready) { bar.animateTo(1f, tween(1800, easing = LinearEasing)); ready = true }
        if (item.open) model.director.tried(itemId)
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().background(paint.raised).padding(start = 20.dp, end = 6.dp).heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                Say("$project, build ${buildName(item.build)}", Type.row, lines = 1)
                Say(
                    if (isWeb) "Live preview running locally on this phone."
                    else "Pretend build. A real one installs next to your own app.",
                    Type.small,
                    paint.muted,
                )
            }
            Pill("Done", { model.back() }, fill = Fill.SOLID)
        }
        if (isWeb) {
            RealWebPreview(item.webPreviewPath!!, Modifier.weight(1f).fillMaxWidth())
        } else if (ready) {
            Box(Modifier.weight(1f).fillMaxWidth().background(Night), contentAlignment = Alignment.TopCenter) { Box(Modifier.widthIn(max = 640.dp).heightIn(max = 560.dp)) { Toy(world, item, still = false) } }
        } else Column(Modifier.weight(1f).fillMaxWidth().padding(40.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Say("Installing build ${buildName(item.build)}", color = paint.muted)
            Spacer(Modifier.height(16.dp))
            Box(Modifier.width(180.dp).height(4.dp).clip(CircleShape).background(paint.raised)) { Box(Modifier.fillMaxHeight().fillMaxWidth(bar.value).background(paint.text)) }
        }
    }
}
