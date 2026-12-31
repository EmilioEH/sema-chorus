package com.emilioeh.semachorus.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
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
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.window.Dialog
import androidx.core.view.WindowCompat
import com.emilioeh.semachorus.*
import com.emilioeh.semachorus.R
import com.emilioeh.semachorus.talk.ModelFile
import com.emilioeh.semachorus.talk.ModelState
import com.emilioeh.semachorus.talk.talks
import com.emilioeh.semachorus.talk.gb

/** What every screen gets. */
class Ui(
    val model: ChorusModel, val world: World, val busy: Busy, val now: Long,
    /** The side list shows, on the open screen. */
    val rail: Boolean,
    /** The height the floating bar takes from the bottom of a page, or zero. */
    val tabs: Dp,
    /** What the words in the bar are about. */
    val item: Int?,
    val explain: () -> Unit, val words: FocusRequester,
    val voice: ModelState, val waking: Boolean,
    /** The model that answers right now. Null until there is one. */
    val talks: ModelFile?,
    /** The words Sema is searching for online, while it does. */
    val looking: String? = null,
    val saying: String? = null,
    /** The steps of the answer that is being made. */
    val doing: List<Did> = emptyList(),
) {
    val project get() = world.item(item)?.projectId ?: model.chatProject
    /** The open Inbox shows its first item without a tap. Talking about it picks it. */
    fun settleOnItem() { if (item != null && model.openItem == null) model.open(Place.Review(item)) }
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
private val ChatWidth = 324.dp

@Composable
private fun Shell(model: ChorusModel, world: World, busy: Busy) {
    val here = model.here
    val voice by model.voice.state.collectAsState()
    val trouble by model.effectiveTrouble.collectAsState()
    val waking by model.voice.waking.collectAsState()
    val old by model.voice.old.collectAsState()
    val talks = model.voice.talks(voice, old)
    val looking by model.lookingUp.collectAsState()
    val saying by model.saying.collectAsState()
    val doing by model.doing.collectAsState()
    var explaining by remember { mutableStateOf(false) }
    val words = remember { FocusRequester() }
    val keep = rememberSaveableStateHolder()
    BackHandler(model.canGoBack) { model.back() }
    val top = here.top
    if (top is Place.TryBuild) { TryPage(model, world, top.itemId); return }

    // Opening anything puts the keyboard away.
    val focus = LocalFocusManager.current
    LaunchedEffect(here.places) { focus.clearFocus() }

    BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.displayCutout.union(WindowInsets.navigationBars).only(WindowInsetsSides.Horizontal))) {
        val open = maxWidth >= 600.dp
        val side = open && here.chat && here.hasChat
        // The side list gives way when the work and the chat need the room.
        val rail = open && maxWidth - (if (side) ChatWidth else 0.dp) - RailWidth >= 340.dp
        val main = maxWidth - (if (side) ChatWidth else 0.dp) - (if (rail) RailWidth else 0.dp)
        val home = top == Place.Sema || top == Place.Inbox || top == Place.Projects
        val gap = tabsGap()
        // The Inbox and the chosen item, next to each other.
        val pair = main >= 620.dp && here.base == Place.Inbox && (top is Place.Inbox || top is Place.Review)
        val item = model.openItem ?: if (pair) world.waitingItems().firstOrNull()?.id else null
        val ui = Ui(model, world, busy, System.currentTimeMillis(), rail, if (home && !open) TabsHeight + gap else 0.dp, item, { explaining = true }, words, voice, waking, talks, looking, saying, doing)
        Row(Modifier.fillMaxSize()) {
            if (rail) {
                Box(Modifier.width(RailWidth).fillMaxHeight().background(paint.panel)) { Panel(ui) }
                Upright()
            }
            Box(Modifier.weight(1f).fillMaxHeight()) {
                Column(Modifier.fillMaxSize().statusBarsPadding()) {
                    Trouble(world.copy(trouble = trouble))
                    Box(Modifier.weight(1f).fillMaxWidth()) { keep.Page(ui, top, pair, sheet = !open, side = side) }
                }
                if (home && !open) Tabs(ui, gap, Modifier.align(Alignment.BottomCenter))
                Undo(model, if (top == Place.Inbox) ui.tabs + 12.dp else ui.tabs + 74.dp, Modifier.align(Alignment.BottomCenter))
            }
            if (side) {
                Upright()
                Column(Modifier.width(ChatWidth).fillMaxHeight().background(paint.card).statusBarsPadding()) {
                    Conversation(ui, Modifier.weight(1f), paint.card, tight = true, corner = { Box(Modifier.padding(end = 4.dp)) { IconButton(Mark.CLOSE, "Close the chat", { model.showChat(false) }, color = paint.muted) } })
                    Bar(ui, Modifier.windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime).only(WindowInsetsSides.Bottom)))
                }
            }
        }
    }
    if (explaining) Explain(talks != null) { explaining = false }
}

@Composable
private fun Upright() = Box(Modifier.width(1.dp).fillMaxHeight().background(paint.line))

@Composable
private fun SaveableStateHolder.Page(ui: Ui, top: Place, pair: Boolean, sheet: Boolean, side: Boolean) {
    /** A build or a project, with the bar under it unless the chat is open beside it. */
    @Composable fun work(content: @Composable () -> Unit) = if (side) Box(Modifier.fillMaxSize().navigationBarsPadding()) { content() } else WithBar(ui, sheet) { Box(it) { content() } }
    if (pair) {
        Row {
            Box(Modifier.width(320.dp)) { SaveableStateProvider("inbox") { InboxPage(ui, ui.item) } }
            Upright()
            Box(Modifier.weight(1f)) { if (ui.item != null) work { SaveableStateProvider("review${ui.item}") { ReviewPage(ui, ui.item, beside = true) } } else NothingWaiting(ui) }
        }
        return
    }
    when (top) {
        Place.Sema -> SaveableStateProvider("sema") { SemaPage(ui) }
        Place.Inbox -> SaveableStateProvider("inbox") { InboxPage(ui, null) }
        Place.Projects -> SaveableStateProvider("projects") { ProjectsPage(ui) }
        is Place.InProject -> work { SaveableStateProvider("project${top.id}") { ProjectPage(ui, top) } }
        is Place.Review -> work { SaveableStateProvider("review${top.itemId}") { ReviewPage(ui, top.itemId, beside = false) } }
        Place.NewProject -> Box(Modifier.imePadding()) { SaveableStateProvider("new") { NewProjectPage(ui) } }
        is Place.Notes -> SaveableStateProvider("notes${top.id}") { NotesPage(ui, top.id) }
        Place.Options -> Box(Modifier.imePadding()) { SaveableStateProvider("options") { OptionsPage(ui) } }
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

/** [tag] marks a page with made-up work on it. [home] is one of the three pages, which carry the settings button unless the side list has it. */
@Composable
fun Header(ui: Ui, title: String, sub: String?, pushed: Boolean, home: Boolean = false, tag: Boolean = false, end: @Composable RowScope.() -> Unit = {}) {
    val gear = home && !ui.rail
    Column {
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = if (pushed) 4.dp else 20.dp, end = if (gear) 4.dp else 10.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (pushed) IconButton(Mark.BACK, "Back", { ui.model.back() })
            Column(Modifier.weight(1f)) {
                Say(title, Type.title, lines = 1)
                if (sub != null) Say(sub, Type.small, paint.muted, lines = 1)
            }
            end()
            if (tag) SampleTag(ui.explain)
            if (gear) IconButton(Mark.GEAR, "Settings", { ui.model.open(Place.Options) }, color = paint.muted)
        }
        Thin()
    }
}

/** The same three pages as the floating bar, with every project one tap away. For the open screen. */
@Composable
private fun Panel(ui: Ui) {
    val world = ui.world
    val top = ui.here.top
    val project = ui.here.places.filterIsInstance<Place.InProject>().lastOrNull()?.id
    val aside = top == Place.Options || top == Place.NewProject
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 8.dp)) {
        Spacer(Modifier.height(6.dp))
        HomePage.entries.forEach { page ->
            val on = !aside && project == null && ui.here.base == page.place
            PanelRow(on, { ui.model.open(page.place) }) {
                // Lines up with the rings below it.
                Box(Modifier.width(22.dp).wrapContentWidth(unbounded = true)) { PageIcon(ui, page, on, if (on) paint.text else paint.muted, if (on) paint.raised else paint.panel) }
                Spacer(Modifier.width(10.dp))
                Say(page.label, Type.row, modifier = Modifier.weight(1f))
                val waiting = world.waitingItems().size
                if (page == HomePage.INBOX && waiting > 0) Say("$waiting", Type.small, paint.muted)
            }
        }
        Thin(Modifier.padding(horizontal = 10.dp, vertical = 8.dp))
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            if (world.projects.isEmpty()) Say("No projects yet.", Type.small, paint.muted, Modifier.padding(10.dp))
            world.projects.forEach { p ->
                PanelRow(!aside && project == p.id, { ui.model.open(Place.InProject(p.id)) }) {
                    Ring(world.ring(p.id))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Say(p.name, Type.row, lines = 1)
                        Say(world.sampleWord(p.id) + world.statusLine(p.id), Type.small, paint.muted, lines = 1)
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
        .clickable(role = Role.Tab, onClick = onClick).semantics { selected = chosen }.heightIn(min = 48.dp).padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, content = content)

/** The phone's own limits, said plainly at the top of every page. */
@Composable
private fun Trouble(world: World) {
    val t = world.trouble
    val says = when {
        t.hot -> "Your phone is too hot. Work is paused and starts again by itself when it cools down."
        // Talking goes on, so this only matters when something is being made.
        t.lowBattery && world.jobs.any { it.working && !it.paused } -> "Battery is under 20%. Building waits until you plug in."
        t.offline -> "No internet. Sema keeps working on the phone. Saving to GitHub waits."
        else -> return
    }
    Row(Modifier.fillMaxWidth().background(paint.raised).padding(horizontal = 20.dp, vertical = 10.dp).semantics { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically) {
        if (t.stops) { Dot(Signal.PROBLEM); Spacer(Modifier.width(12.dp)) }
        Say(says, Type.small)
    }
}

@Composable
private fun Undo(model: ChorusModel, up: Dp, modifier: Modifier) {
    val undo = model.undo ?: return
    Row(modifier.windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime).only(WindowInsetsSides.Bottom)).padding(bottom = up).clip(RoundedCornerShape(24.dp)).background(paint.raised).border(1.dp, paint.line, RoundedCornerShape(24.dp))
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
private fun Explain(talks: Boolean, close: () -> Unit) = Ask(
    "What “Sample” means",
    "These projects came with the app, so you can look around. Their plans, steps and builds are made up. What you ask for in a project of your own is real." +
        if (talks) "" else " Sema's replies are written in advance, until you download the model that talks.", close,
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
            Say("The AI runs on this phone, so it gets downloaded first: ${gb(model.voice.model.bytes)} to talk, and ${gb(model.coder.selected.value.bytes)} to write code. You start both when you like. The sample projects are made up.", Type.small, paint.muted)
            Spacer(Modifier.height(26.dp))
            Pill("Look around with sample projects", { model.startWithSamples() }, Modifier.fillMaxWidth(), Fill.SOLID, big = true)
            Spacer(Modifier.height(8.dp))
            Pill("Start empty", { model.startEmpty() }, Modifier.fillMaxWidth(), Fill.OUTLINE, big = true)
        }
    }
}
