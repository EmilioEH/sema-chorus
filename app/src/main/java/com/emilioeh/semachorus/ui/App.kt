package com.emilioeh.semachorus.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.view.WindowCompat
import com.emilioeh.semachorus.*
import com.emilioeh.semachorus.R

/** What every screen gets. */
class Ui(val model: ChorusModel, val world: World, val busy: Busy, val now: Long, val rail: Boolean, val explain: () -> Unit, val words: FocusRequester) {
    val here get() = model.here
    val director get() = model.director
}

@Composable
fun App(model: ChorusModel) {
    val world by model.world.collectAsState()
    val busy by model.director.busy.collectAsState()
    val dark = when (world.settings.theme) { Shade.DARK -> true; Shade.LIGHT -> false; Shade.PHONE -> isSystemInDarkTheme() }
    val view = LocalView.current
    LaunchedEffect(dark) {
        (view.context as? android.app.Activity)?.window?.let { WindowCompat.getInsetsController(it, view).run { isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark } }
    }
    Paper(dark) {
        Box(Modifier.fillMaxSize().background(paint.back)) {
            if (!world.welcomed) Welcome(model) else Shell(model, world, busy)
        }
    }
}

private val RailWidth = 200.dp
private val ChatWidth = 300.dp

@Composable
private fun Shell(model: ChorusModel, world: World, busy: Busy) {
    val here = model.here
    var explaining by remember { mutableStateOf(false) }
    val words = remember { FocusRequester() }
    val keep = rememberSaveableStateHolder()
    BackHandler(model.canGoBack) { model.back() }
    val top = here.top
    if (top is Place.TryBuild) { TryPage(model, world, top.itemId); return }

    BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.displayCutout.union(WindowInsets.navigationBars).only(WindowInsetsSides.Horizontal))) {
        val open = maxWidth >= 600.dp
        val side = open && here.chat
        // The projects panel gives way when the work and the chat need the room.
        val rail = open && maxWidth - (if (side) ChatWidth else 0.dp) - RailWidth >= 340.dp
        val main = maxWidth - (if (side) ChatWidth else 0.dp) - (if (rail) RailWidth else 0.dp)
        val ui = Ui(model, world, busy, System.currentTimeMillis(), rail, { explaining = true }, words)
        val talks = top is Place.Inbox || top is Place.InProject || top is Place.Review
        Row(Modifier.fillMaxSize()) {
            if (rail) {
                Box(Modifier.width(RailWidth).fillMaxHeight().background(paint.panel)) { Panel(ui, null) }
                Upright()
            }
            Box(Modifier.weight(1f).fillMaxHeight()) {
                val body: @Composable (Modifier) -> Unit = { m -> Column(m.statusBarsPadding()) { Trouble(world); keep.Page(ui, top, main >= 620.dp) } }
                if (talks && !side) WithBar(ui, sheet = !open, body = body) else body(Modifier.fillMaxSize().then(if (talks) Modifier else Modifier.imePadding()))
                Undo(model, Modifier.align(Alignment.BottomCenter))
            }
            if (side) {
                Upright()
                Column(Modifier.width(ChatWidth).fillMaxHeight().background(paint.card).statusBarsPadding()) {
                    Row(Modifier.height(56.dp).padding(start = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                        Say(world.project(model.chatProject)?.let { "Sema, about ${it.name}" } ?: "Sema", Type.row, modifier = Modifier.weight(1f), lines = 1)
                        IconButton(Mark.CLOSE, "Close the chat", { model.showChat(false) }, color = paint.muted)
                    }
                    Conversation(ui, Modifier.weight(1f))
                    Bar(ui, Modifier.windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime).only(WindowInsetsSides.Bottom)))
                }
            }
        }
        if (!rail) Drawer(ui, here.panel)
    }
    if (explaining) Explain(model) { explaining = false }
}

@Composable
private fun Upright() = Box(Modifier.width(1.dp).fillMaxHeight().background(paint.line))

@Composable
private fun androidx.compose.runtime.saveable.SaveableStateHolder.Page(ui: Ui, top: Place, wide: Boolean) {
    if (wide && ui.here.base == Place.Inbox && (top is Place.Inbox || top is Place.Review)) {
        val chosen = (top as? Place.Review)?.itemId ?: ui.world.waitingItems().firstOrNull()?.id
        Row {
            Box(Modifier.width(320.dp)) { SaveableStateProvider("inbox") { InboxPage(ui, chosen) } }
            Upright()
            Box(Modifier.weight(1f)) { if (chosen != null) SaveableStateProvider("review$chosen") { ReviewPage(ui, chosen, beside = true) } else NothingWaiting(ui) }
        }
        return
    }
    when (top) {
        Place.Inbox -> SaveableStateProvider("inbox") { InboxPage(ui, null) }
        is Place.InProject -> SaveableStateProvider("project${top.id}") { ProjectPage(ui, top) }
        is Place.Review -> SaveableStateProvider("review${top.itemId}") { ReviewPage(ui, top.itemId, beside = false) }
        Place.NewProject -> SaveableStateProvider("new") { NewProjectPage(ui) }
        Place.Options -> SaveableStateProvider("options") { OptionsPage(ui) }
        is Place.TryBuild -> {}
    }
}

/** The page, the bar under it and, on the cover screen, the chat that slides up from the bar. */
@Composable
private fun WithBar(ui: Ui, sheet: Boolean, body: @Composable (Modifier) -> Unit) {
    var bar by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val room = maxHeight
        val covered = if (sheet && ui.here.chat && !ui.here.chatTall) room * HalfChat else with(density) { bar.toDp() }
        body(Modifier.fillMaxSize().padding(bottom = covered))
        if (sheet) ChatSheet(ui, room, with(density) { bar.toDp() })
        Bar(ui, Modifier.align(Alignment.BottomCenter).onSizeChanged { bar = it.height }
            .background(if (sheet && ui.here.chat) paint.card else paint.back)
            .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime).only(WindowInsetsSides.Bottom)))
    }
}

@Composable
fun Header(ui: Ui, title: String, sub: String?, pushed: Boolean, menu: Boolean = true, end: @Composable RowScope.() -> Unit = {}) {
    Column {
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = if (pushed || (menu && !ui.rail)) 4.dp else 20.dp, end = 10.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (pushed) IconButton(Mark.BACK, "Back", { ui.model.back() })
            else if (menu && !ui.rail) IconButton(Mark.MENU, "Projects", { ui.model.here = ui.here.copy(panel = true) })
            Column(Modifier.weight(1f)) {
                Say(title, Type.title, lines = 1)
                if (sub != null) Say(sub, Type.small, paint.muted, lines = 1)
            }
            end()
            SampleTag(ui.explain)
        }
        Thin()
    }
}

/** Inbox and projects: always there on the open screen, behind the menu button on the cover screen. */
@Composable
private fun Panel(ui: Ui, close: (() -> Unit)?) {
    val world = ui.world
    val base = ui.here.base
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 8.dp)) {
        Row(Modifier.height(56.dp).padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Image(painterResource(R.drawable.ic_stat_sema), null, Modifier.size(20.dp), colorFilter = ColorFilter.tint(paint.text))
            Spacer(Modifier.width(10.dp))
            Say("Sema", Type.title, modifier = Modifier.weight(1f))
            if (close != null) IconButton(Mark.CLOSE, "Close projects", close, color = paint.muted)
        }
        val waiting = world.waitingItems()
        PanelRow(base == Place.Inbox && ui.here.top !is Place.Options && ui.here.top !is Place.NewProject, { ui.model.open(Place.Inbox) }) {
            Box(Modifier.width(22.dp), contentAlignment = Alignment.Center) { Dot(waiting.firstOrNull()?.signal ?: Signal.READY) }
            Spacer(Modifier.width(10.dp))
            Say("Inbox", Type.row, modifier = Modifier.weight(1f))
            if (waiting.isNotEmpty()) Say("${waiting.size}", Type.small, paint.muted)
        }
        Heading("Projects", Modifier.padding(start = 10.dp, top = 16.dp, bottom = 6.dp))
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            if (world.projects.isEmpty()) Say("None yet.", Type.small, paint.muted, Modifier.padding(10.dp))
            world.projects.forEach { p ->
                PanelRow((base as? Place.InProject)?.id == p.id && ui.here.top !is Place.Options && ui.here.top !is Place.NewProject, { ui.model.open(Place.InProject(p.id)) }) {
                    Ring(world.ring(p.id))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Say(p.name, Type.row, lines = 1)
                        Say(world.statusLine(p.id), Type.small, paint.muted, lines = 1)
                    }
                }
            }
        }
        Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Pill("New project", { ui.model.open(Place.NewProject) }, Modifier.weight(1f), Fill.OUTLINE, big = true)
            IconButton(Mark.GEAR, "Settings", { ui.model.open(Place.Options) }, color = paint.muted)
        }
    }
}

@Composable
private fun PanelRow(chosen: Boolean, onClick: () -> Unit, content: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp).clip(RoundedCornerShape(12.dp)).background(if (chosen) paint.raised else Color.Transparent)
        .clickable(role = Role.Tab, onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, content = content)

@Composable
private fun Drawer(ui: Ui, shown: Boolean) {
    val close = { ui.model.here = ui.model.here.copy(panel = false) }
    val moves = LocalMotion.current
    AnimatedVisibility(shown, enter = if (moves) fadeIn() else EnterTransition.None, exit = if (moves) fadeOut() else ExitTransition.None) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .55f)).clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Close projects", onClick = close))
    }
    AnimatedVisibility(shown, enter = if (moves) slideInHorizontally { -it } else EnterTransition.None, exit = if (moves) slideOutHorizontally { -it } else ExitTransition.None) {
        var pulled by remember { mutableFloatStateOf(0f) }
        Box(Modifier.width(290.dp).fillMaxHeight().background(paint.panel).draggable(rememberDraggableState { pulled += it }, Orientation.Horizontal, onDragStopped = { if (pulled < -80) close(); pulled = 0f })) { Panel(ui, close) }
    }
}

/** The phone's own limits, said plainly at the top of every page. */
@Composable
private fun Trouble(world: World) {
    val t = world.trouble
    val says = when {
        t.hot -> "Your phone is too hot. Work is paused and starts again by itself when it cools down."
        t.lowBattery -> "Battery is under 20%. Work is paused until you plug in."
        t.offline -> "No internet. Sema keeps working on the phone. Saving to GitHub waits."
        else -> return
    }
    Row(Modifier.fillMaxWidth().background(paint.raised).padding(horizontal = 20.dp, vertical = 10.dp).semantics { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically) {
        Dot(if (t.stops) Signal.PROBLEM else Signal.DECIDE)
        Spacer(Modifier.width(12.dp))
        Say(says, Type.small)
    }
}

@Composable
private fun Undo(model: ChorusModel, modifier: Modifier) {
    val undo = model.undo ?: return
    Row(modifier.windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime).only(WindowInsetsSides.Bottom)).padding(bottom = 74.dp).clip(RoundedCornerShape(24.dp)).background(paint.raised).border(1.dp, paint.line, RoundedCornerShape(24.dp))
        .padding(start = 18.dp, end = 4.dp).semantics { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically) {
        Say(undo.first, Type.small)
        Pill("Undo", { model.takeBack() }, fill = Fill.PLAIN)
    }
}

@Composable
fun Ask(title: String, text: String, close: () -> Unit, buttons: @Composable ColumnScope.() -> Unit) = Dialog(close) {
    Column(Modifier.clip(RoundedCornerShape(22.dp)).background(paint.card).border(1.dp, paint.line, RoundedCornerShape(22.dp)).verticalScroll(rememberScrollState()).padding(22.dp)) {
        Say(title, Type.title)
        Spacer(Modifier.height(8.dp))
        Say(text, Type.body, paint.muted)
        Spacer(Modifier.height(16.dp))
        buttons()
    }
}

@Composable
private fun Explain(model: ChorusModel, close: () -> Unit) = Ask(
    "This is sample data",
    "The projects are made up, and Sema's replies were written in advance. No AI runs yet. Steps take a few seconds here so you can see the whole path. Real work will take much longer.", close,
) { Pill("OK", close, Modifier.fillMaxWidth(), Fill.SOLID, big = true) }

/** The first thing you see after installing. */
@Composable
private fun Welcome(model: ChorusModel) {
    Box(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(28.dp), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 420.dp)) {
            Box(Modifier.size(84.dp).clip(RoundedCornerShape(22.dp)).background(Color(0xFF1D221C)), contentAlignment = Alignment.Center) {
                Image(painterResource(R.mipmap.ic_launcher_foreground), null, Modifier.requiredSize(126.dp))
            }
            Spacer(Modifier.height(26.dp))
            Say("Tell Sema what to build. Decide what stays.", Type.big)
            Spacer(Modifier.height(12.dp))
            Say("You say what you want. Sema plans it, builds it and checks it on your phone. You try the build, then keep it or ask for a fix.", color = paint.muted)
            Spacer(Modifier.height(18.dp))
            Row(verticalAlignment = Alignment.Top) {
                Box(Modifier.padding(top = 7.dp)) { Dot(Signal.DECIDE) }
                Spacer(Modifier.width(12.dp))
                Say("This version is for trying the screens. The replies are written in advance, and no AI runs yet.", Type.small, paint.muted)
            }
            Spacer(Modifier.height(26.dp))
            Pill("Look around with sample projects", { model.startWithSamples() }, Modifier.fillMaxWidth(), Fill.SOLID, big = true)
            Pill("Start empty", { model.startEmpty() }, Modifier.fillMaxWidth(), Fill.OUTLINE, big = true)
        }
    }
}
