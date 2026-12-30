package com.emilioeh.semachorus.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill as Solid
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.sp
import com.emilioeh.semachorus.*

/*
 * The three pages and the floating bar that switches between them on the cover screen.
 */

enum class HomePage(val label: String, val place: Place) { SEMA("Sema", Place.Sema), INBOX("Inbox", Place.Inbox), PROJECTS("Projects", Place.Projects) }

val TabsHeight = 56.dp

/** How far the bar floats above the bottom edge, or above the phone's own swipe line. */
@Composable
fun tabsGap(): Dp = max(6.dp, 12.dp - WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())

@Composable
fun Tabs(ui: Ui, gap: Dp, modifier: Modifier) {
    val dark = paint.dark
    val fill = if (dark) Color(0xFF1A1B1E) else Color(0xFFFFFFFF)
    val edge = if (dark) Color(0xFF3A3C42) else Color(0xFFD3D7DE)
    val pill = if (dark) Color(0xFF2C2C2F) else Color(0xFFECEEF2)
    val pillEdge = if (dark) Color(0xFF7C7E85) else Color(0xFFA9AEB8)
    val quiet = if (dark) Color(0xFFB9BBC1) else paint.muted
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
        // The Inbox scrolls behind the bar and fades out. The other two pages have something pinned above it that does this.
        if (ui.here.top == Place.Inbox) Column(Modifier.fillMaxWidth()) {
            Fade()
            Box(Modifier.fillMaxWidth().background(paint.back).navigationBarsPadding().height(TabsHeight + gap - 2.dp))
        }
        Row(
            Modifier.navigationBarsPadding().padding(bottom = gap).size(300.dp, TabsHeight).clip(RoundedCornerShape(28.dp)).background(fill)
                .border(1.2.dp, edge, RoundedCornerShape(28.dp)).padding(4.dp),
        ) {
            HomePage.entries.forEach { page ->
                val on = ui.here.top == page.place
                val shape = RoundedCornerShape(24.dp)
                Column(
                    Modifier.weight(1f).fillMaxHeight().clip(shape).then(if (on) Modifier.background(pill).border(1.2.dp, pillEdge, shape) else Modifier)
                        .clickable(role = Role.Tab) { ui.model.open(page.place) }.semantics { selected = on },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Spacer(Modifier.height(4.dp))
                    PageIcon(ui, page, on, if (on) paint.text else quiet, if (on) pill else fill)
                    // Fixed size on purpose: with the phone's largest text these three words would not fit.
                    val still = with(LocalDensity.current) { 11.5.dp.toSp() }
                    Say(page.label, Type.small.copy(fontSize = still, lineHeight = still * 1.4f, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium), if (on) paint.text else quiet, lines = 1)
                }
            }
        }
    }
}

/** [under] is the color behind the icon. */
@Composable
fun PageIcon(ui: Ui, page: HomePage, on: Boolean, color: Color, under: Color) {
    Box(Modifier.size(30.dp, 22.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.size(22.dp).drawBehind { icon(page, on, color, under) })
        val waiting = if (page == HomePage.INBOX) ui.world.waitingItems().firstOrNull()?.signal else null
        if (waiting != null) Box(Modifier.align(Alignment.TopEnd)) { Dot(waiting) }
        // Sema said something you haven't seen.
        else if (page == HomePage.SEMA && !on && ui.world.chat.any { !it.mine && !it.seen })
            Box(Modifier.align(Alignment.TopEnd).size(7.dp).clip(RoundedCornerShape(4.dp)).background(paint.text).semantics { contentDescription = "New message" })
    }
}

private fun DrawScope.icon(page: HomePage, on: Boolean, c: Color, under: Color) {
    val u = 1.dp.toPx(); val m = center; val line = Stroke(1.8f * u, cap = StrokeCap.Round)
    fun at(x: Float, y: Float) = Offset(m.x + x * u, m.y + y * u)
    when (page) {
        // A pearl: a circle with a curve of light. One color, because all of its colors turn to mud this small.
        HomePage.SEMA -> {
            if (on) drawCircle(c, 10 * u) else drawCircle(c, 9.1f * u, style = line)
            drawArc(if (on) under else c, 186f, 72f, false, at(-5.2f, -5.2f), Size(10.4f * u, 10.4f * u), style = Stroke(2f * u, cap = StrokeCap.Round))
        }
        HomePage.INBOX -> {
            if (on) drawRoundRect(c, at(-10.9f, -9.4f), Size(21.8f * u, 18.8f * u), CornerRadius(5.4f * u)) else drawRoundRect(c, at(-10f, -8.5f), Size(20 * u, 17 * u), CornerRadius(4.5f * u), line)
            val k = if (on) under else c
            listOf(at(-10f, 1f), at(-4.5f, 1f), at(-2.5f, 4f), at(2.5f, 4f), at(4.5f, 1f), at(10f, 1f)).zipWithNext { a, b -> drawLine(k, a, b, 1.8f * u, StrokeCap.Round) }
        }
        HomePage.PROJECTS -> for (x in listOf(-9f, 1.5f)) for (y in listOf(-9f, 1.5f))
            drawRoundRect(c, at(x, y), Size(7.5f * u, 7.5f * u), CornerRadius(2.2f * u), if (on) Solid else line)
    }
}

@Composable
private fun Fade() = Box(Modifier.fillMaxWidth().height(34.dp).background(Brush.verticalGradient(listOf(paint.back.copy(alpha = 0f), paint.back))))

/** A list that scrolls behind whatever is [pinned] to the bottom. The list is told how much room that takes. */
@Composable
private fun Pinned(pinned: @Composable () -> Unit, list: @Composable (Dp) -> Unit) {
    var high by remember { mutableIntStateOf(0) }
    Box(Modifier.fillMaxSize()) {
        list(with(LocalDensity.current) { high.toDp() })
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
            Fade()
            Box(Modifier.fillMaxWidth().background(paint.back).onSizeChanged { high = it.height }, contentAlignment = Alignment.Center) { pinned() }
        }
    }
}

internal val Readable = Modifier.widthIn(max = 680.dp)

/** The whole chat, where new work starts. */
@Composable
fun SemaPage(ui: Ui) = Column(Modifier.fillMaxSize()) {
    val under = WindowInsets.navigationBars.add(WindowInsets(bottom = if (ui.tabs > 0.dp) ui.tabs + 4.dp else 0.dp)).union(WindowInsets.ime).only(WindowInsetsSides.Bottom)
    Pinned({ Bar(ui, Readable.windowInsetsPadding(under)) }) { below ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) { 
            Conversation(ui, Readable.fillMaxHeight(), paint.back, below + 12.dp,
                corner = { if (!ui.rail) Box(Modifier.padding(end = 10.dp).size(48.dp).clip(CircleShape).background(paint.card).border(1.dp, paint.line, CircleShape), contentAlignment = Alignment.Center) { IconButton(Mark.GEAR, "Settings", { ui.model.open(Place.Options) }, color = paint.muted) } },
                side = { Row(Modifier.padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) { if (ui.world.chat.any { it.mine } || ui.world.shelf.isNotEmpty()) Box(Modifier.size(48.dp).clip(CircleShape).background(paint.card).border(1.dp, paint.line, CircleShape), contentAlignment = Alignment.Center) { IconButton(Mark.CHATS, "Chats", { ui.model.chats = true }, color = paint.muted) }; if (ui.talks == null) SampleTag(ui.explain) } },
                // The keyboard takes half of the small screen. What you type comes first, so the card steps aside.
                card = if (WindowInsets.ime.getBottom(LocalDensity.current) != 0) null else if (ui.model.ended != null) { { EndedCard(ui) } } else if (voiceCardShows(ui)) { { VoiceCard(ui) } } else null)
        }
    }
}

@Composable
fun ProjectsPage(ui: Ui) = Column(Modifier.fillMaxSize()) {
    Header(ui, "Projects", null, pushed = false, home = true)
    Pinned({
        if (!ui.rail) Pill("New project", { ui.model.open(Place.NewProject) }, Readable.navigationBarsPadding().padding(start = 18.dp, end = 18.dp, bottom = ui.tabs + 10.dp).fillMaxWidth(), Fill.OUTLINE, big = true)
    }) { below ->
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = below + 16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(11.dp)) {
            if (ui.world.projects.isEmpty()) Nothing("No projects yet", "Tell Sema what you want to build, or connect a project you already have.") {}
            ui.world.projects.forEach { p ->
                val shape = RoundedCornerShape(18.dp)
                Row(Readable.fillMaxWidth().clip(shape).background(paint.card).border(1.dp, paint.line, shape).clickable(role = Role.Button, onClickLabel = "Open") { ui.model.open(Place.InProject(p.id)) }
                    .heightIn(min = 76.dp).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Ring(ui.world.ring(p.id), 26.dp)
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                        Say(p.name, Type.row, lines = 1)
                        Spacer(Modifier.height(2.dp))
                        Say(ui.world.sampleWord(p.id) + ui.world.statusLine(p.id), Type.small, paint.muted, lines = 1)
                    }
                    Icon(Mark.NEXT, null, paint.muted, 16.dp)
                }
            }
            NotesList(ui)
        }
    }
}
