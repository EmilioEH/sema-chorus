package com.emilioeh.semachorus.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.emilioeh.semachorus.*
import com.emilioeh.semachorus.talk.*
import com.emilioeh.semachorus.work.ChatFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/*
 * What stands under an answer, and what slides down from the pearl. Emilio's five notes on build 120, December 30, 2026:
 * dots until the last word, a panel that slides, and "standard llm chat stuff". On build 149 he added: "I don't want see how under
 * each message", so the time, the pages and where it came from stand in the panel.
 */

fun open(ctx: Context, address: String) { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(address))) } }

/** "5.4 seconds · 3 pages", in the panel. */
fun line(msg: Msg): String = listOfNotNull(msg.took?.let { t -> t.substringBefore(": ").substringBefore(". ") + (Regex("A wrote it(, B checked it)?").find(t)?.let { ". " + it.value } ?: "") }, msg.from).joinToString(" · ")

val OFF = listOf("It's wrong", "Not what I asked", "Too long", "Too short", "Not my kind of tone")

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun UnderAnswer(ui: Ui, msg: Msg, above: Dp, below: Dp) {
    val ctx = LocalContext.current; val d = ui.director
    var more by remember(msg.id) { mutableStateOf(false) }
    var copied by remember(msg.id) { mutableStateOf(false) }
    val current = ui.world.chat.any { it.id == msg.id } // or it's from a conversation you left, and shows with its project
    val still = ui.busy != Busy.TALKING && ui.world.chat.none { it.waiting }
    // "What was off?" once opened behind the bar at the bottom, and nobody saw it. The bar is [below] high, and the pearl takes [above].
    val here = remember { BringIntoViewRequester() }; val room = with(LocalDensity.current) { (below + 12.dp).toPx() }; val top = with(LocalDensity.current) { above.toPx() }; var size by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    var first by remember(msg.id) { mutableStateOf(true) }
    LaunchedEffect(more, msg.good == false, msg.off, size) { if (!first && (more || msg.good == false) && size.height > 0) here.bringIntoView(androidx.compose.ui.geometry.Rect(0f, -top, size.width.toFloat(), size.height + room)); first = false }
    Column(Modifier.bringIntoViewRequester(here).onSizeChanged { size = it }) {
    Row(Modifier.padding(start = 2.dp)) {
        Act(if (copied) Mark.CHECK else Mark.COPY, if (copied) "Copied" else "Copy") { (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Sema", msg.text)); copied = true }
        if (current) Act(Mark.AGAIN, "Try again", enabled = still) { d.again(msg.id) }
        Act(Mark.GOOD, "Good answer", on = msg.good == true) { d.thumb(msg.id, if (msg.good == true) null else true) }
        Act(Mark.BAD, "Bad answer", on = msg.good == false) { d.thumb(msg.id, if (msg.good == false) null else false) }
        Act(Mark.MORE, "More", on = more) { more = !more }
    }
    if (more) FlowRow(Modifier.padding(start = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        fun then(what: () -> Unit) = { more = false; what() }
        if (current) Pill("Reply", then { ui.model.quoting = msg.id; runCatching { ui.words.requestFocus() } }, fill = Fill.OUTLINE)
        if (current && still) Pill("Fork", then { ui.model.act("New chat from here") { d.fork(msg.id) } }, fill = Fill.OUTLINE)
        if (msg.study == null && ui.world.studies.none { it.text == msg.text }) Pill("Save to notes", then { ui.model.act("Saved. It's under Projects") { d.save(msg.id) } }, fill = Fill.OUTLINE)
        if (current && still && ui.world.settings.online != false) Pill("Check this online", then { online(ui, msg) }, fill = Fill.OUTLINE)
    }
    if (msg.good == false) Column(Modifier.padding(start = 14.dp, end = 10.dp, bottom = 4.dp)) {
        if (msg.off == null) {
            Say("What was off?", Type.small, paint.muted, Modifier.padding(top = 2.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { OFF.forEach { o -> Pill(o, { d.thumb(msg.id, false, o) }, fill = Fill.OUTLINE) } }
        } else Row(verticalAlignment = Alignment.CenterVertically) {
            Say("Noted: ${msg.off.replaceFirstChar { it.lowercase() }}. That stays on this phone.", Type.small, paint.faint, Modifier.weight(1f, fill = false))
            if (msg.off == OFF[0] && current && still && ui.world.settings.online != false) Pill("Check this online", { online(ui, msg) }, Modifier.padding(start = 8.dp), fill = Fill.OUTLINE)
        }
    }
    }
}

private fun online(ui: Ui, msg: Msg) = ui.director.say(CHECK_ONLINE, msg.projectId, quotes = msg.id)
const val CHECK_ONLINE = "Look that up online and tell me if it's right."

@Composable
private fun Act(mark: Mark, says: String, on: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) =
    Box(Modifier.size(44.dp).clip(CircleShape).clickable(enabled = enabled, role = Role.Button, onClickLabel = says, onClick = onClick).semantics { selected = on }, contentAlignment = Alignment.Center) { Icon(mark, says, if (on) paint.text else if (enabled) paint.muted else paint.faint, 17.dp) }

/** The message you are answering, above the box you type in. */
@Composable
fun Quoting(ui: Ui) {
    val msg = ui.world.chat.firstOrNull { it.id == ui.model.quoting } ?: return
    Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(2.dp).height(22.dp).background(paint.edge))
        Say("About “${msg.text.replace("\n", " ")}”", Type.small, paint.muted, Modifier.weight(1f).padding(start = 10.dp), lines = 1)
        IconButton(Mark.CLOSE, "Don't reply to this one", { ui.model.quoting = null }, color = paint.faint)
    }
}

/** Your notes behind an answer, one tap away. */
@Composable
fun StudyCard(ui: Ui, study: Study) {
    val shape = RoundedCornerShape(16.dp); val go = { ui.model.open(Place.Notes(study.id)) }
    Row(Modifier.padding(top = 8.dp, bottom = 2.dp).fillMaxWidth().clip(shape).background(if (ui.here.top == Place.Sema) paint.card else paint.raised.copy(alpha = .5f)).border(1.dp, paint.line, shape).clickable(role = Role.Button, onClickLabel = "Open the notes", onClick = go).padding(start = 14.dp, end = 10.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Say(if (study.text == null) Research.noted(study.points.size, study.pages.size) else "Saved answer", Type.row, lines = 1)
            Say(study.question, Type.small, paint.muted, lines = 1)
        }
        Pill("Open", go)
    }
}

/** Everything that was written down for one question, with the page next to each note. */
@Composable
fun NotesPage(ui: Ui, id: Int) = Column(Modifier.fillMaxSize()) {
    val study = ui.world.studies.firstOrNull { it.id == id }; val ctx = LocalContext.current
    Header(ui, "Notes", study?.let { if (it.text == null) Research.noted(it.points.size, it.pages.size) else "An answer you saved" }, pushed = true)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Readable.fillMaxWidth()) {
            if (study == null) { Say("These notes are gone.", color = paint.muted); return@Column }
            Say(study.question, Type.title, modifier = Modifier.semantics { heading() })
            study.text?.let { Say(it, modifier = Modifier.padding(top = 14.dp)) }
            study.points.filter { it.text.isNotEmpty() }.groupBy { it.part }.forEach { (part, points) ->
                if (part.isNotBlank()) Heading(part.replaceFirstChar { it.uppercase() }, Modifier.padding(top = 22.dp))
                points.forEach { p ->
                    Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                        Say(p.text)
                        Say(Lookup.site(p.page.address), Type.small, paint.muted, Modifier.clickable(role = Role.Button, onClickLabel = "Open the page") { open(ctx, p.page.address) }.padding(vertical = 6.dp))
                    }
                }
            }
            if (study.text != null && study.points.isNotEmpty()) { Heading("Pages", Modifier.padding(top = 20.dp)); study.pages.forEach { p -> Say(Lookup.site(p.address), Type.small, modifier = Modifier.clickable(role = Role.Button, onClickLabel = "Open the page") { open(ctx, p.address) }.padding(vertical = 8.dp)) } }
            study.missing.forEach { Say("Nothing solid found on: ${it.replaceFirstChar { c -> c.lowercase() }}.", Type.small, paint.muted, Modifier.padding(top = 14.dp)) }
            if (study.text == null) Say("Sema wrote each note from the page under it, and checked it against that page. It can still be wrong, so open the page when it matters.", Type.small, paint.faint, Modifier.padding(top = 24.dp))
            Pill("Delete these notes", { ui.model.act("Deleted") { ui.director.forgetStudy(id) }; ui.model.back() }, Modifier.padding(top = 12.dp), Fill.OUTLINE)
        }
    }
}

/** On the Projects page: what Sema looked into, and what you saved. */
@Composable
fun NotesList(ui: Ui) {
    if (ui.world.studies.isEmpty()) return
    Heading("Notes", Readable.fillMaxWidth().padding(top = 12.dp, start = 4.dp))
    ui.world.studies.asReversed().forEach { s -> Box(Readable) { StudyCard(ui, s) } }
}

// ---- the panel ----

/**
 * Slides down from the pearl over the talk, and goes back up when you drag it, tap beside it, or go back.
 * It stays where it is inside the conversation, so it never looks like a new page or a pop-up. The bar at the bottom is
 * [below] high, and the handle ends above it: once it lay behind the tabs, and a tap on it opened the Inbox.
 */
@Composable
fun BoxScope.SlideDown(says: String, below: Dp, onClosed: () -> Unit, content: @Composable ColumnScope.(close: () -> Unit) -> Unit) {
    val moves = LocalMotion.current; val scope = rememberCoroutineScope(); val density = LocalDensity.current
    val at = remember { Animatable(if (moves) 0f else 1f) } // how far it is out, from 0 to 1
    var high by remember { mutableIntStateOf(1) }
    LaunchedEffect(Unit) { if (moves) at.animateTo(1f, tween(280)) }
    val close: () -> Unit = { scope.launch { if (moves) at.animateTo(0f, tween(200)); onClosed() } }
    fun drag(dy: Float) { scope.launch { at.snapTo((at.value + dy / high).coerceIn(0f, 1f)) } }
    fun settle(speed: Float) = scope.launch { if (speed < -900 || at.value < .72f) { if (moves) at.animateTo(0f, tween(160)); onClosed() } else if (moves) at.animateTo(1f) else at.snapTo(1f) }
    val pull = remember { object : NestedScrollConnection {
        // Pulling up at the end of the list takes the panel along.
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset { if (source != NestedScrollSource.UserInput || available.y >= 0) return Offset.Zero; drag(available.y); return available }
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset { if (source != NestedScrollSource.UserInput || available.y <= 0 || at.value >= 1f) return Offset.Zero; drag(available.y); return available }
        override suspend fun onPreFling(available: Velocity): Velocity { if (at.value >= 1f) return Velocity.Zero; settle(available.y); return available }
    } }
    BackHandler { close() }
    Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = .45f * at.value)).clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Close", onClick = close))
    val shape = RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp)
    BoxWithConstraints(Modifier.matchParentSize().clipToBounds()) {
        Column(Modifier.align(Alignment.TopCenter).fillMaxWidth().heightIn(max = minOf(maxHeight * .9f, maxHeight - below - 8.dp)).onSizeChanged { high = it.height.coerceAtLeast(1) }.offset(y = with(density) { (-(1f - at.value) * high).toDp() })
            .clip(shape).background(paint.card).border(1.dp, paint.line, shape).nestedScroll(pull).semantics { paneTitle = says }) {
            Column(Modifier.weight(1f, fill = false)) { content(close) }
            Box(Modifier.fillMaxWidth().height(34.dp).draggable(rememberDraggableState { drag(it) }, Orientation.Vertical, onDragStopped = { settle(it) }).clickable(role = Role.Button, onClickLabel = "Close", onClick = close).semantics { contentDescription = "Close the panel" }, contentAlignment = Alignment.Center) { Box(Modifier.size(36.dp, 4.dp).clip(CircleShape).background(paint.edge)) }
        }
    }
}

/** The whole chat as a Markdown file, with how each answer came about. It stays above the list, so it's there without scrolling. */
@Composable
fun TakeAlong(ui: Ui, all: List<Msg>) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var saved by remember { mutableStateOf<ChatFile.Saved?>(null) }; var of by remember { mutableStateOf<List<Msg>?>(null) }; var says by remember { mutableStateOf<String?>(null) }; var busy by remember { mutableStateOf(false) }
    // The same chat isn't saved twice. One more message, or a file you deleted, and there is a new one.
    fun take(then: (ChatFile.Saved) -> Unit) { if (busy) return; busy = true; scope.launch {
        val got = withContext(Dispatchers.IO) { saved?.takeIf { of == all && ChatFile.there(ctx, it) } ?: ChatFile.save(ctx, Transcript.file(System.currentTimeMillis()), ui.model.transcript(all)) }
        busy = false; saved = got; of = all
        says = if (got == null) "I couldn't save it. Is there room on the phone?" else "In your Downloads: ${got.name}"
        got?.let(then)
    } }
    Column(Modifier.fillMaxWidth().padding(start = 22.dp, end = 14.dp, top = 16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("Download chat", { take {} }, fill = Fill.OUTLINE)
            Pill("Share", { take { if (!ChatFile.share(ctx, it)) says = "I found no app to share it with. It's in your Downloads: ${it.name}" } }, fill = Fill.OUTLINE)
        }
        says?.let { Say(it, Type.small, paint.muted, Modifier.padding(top = 4.dp).semantics { liveRegion = LiveRegionMode.Polite }) }
    }
}

/** Every answer of this talk with everything Sema did for it, the newest first. [at] is the one you tapped, or below zero for what goes on right now. */
@Composable
fun BoxScope.HowPanel(ui: Ui, all: List<Msg>, at: Int, below: Dp, closed: () -> Unit) = SlideDown("How Sema got there", below, closed) {
    val job = ui.running(); val live = ui.busy == Busy.TALKING
    val shown = remember(all) { all.filter { !it.mine && (it.did.isNotEmpty() || it.took != null) }.asReversed() }
    val first = (if (job != null || live) 1 else 0); val list = rememberLazyListState(if (at < 0) 0 else (shown.indexOfFirst { it.id == at }.coerceAtLeast(0) + first))
    val opened = remember { mutableStateListOf<Int>().apply { (shown.firstOrNull { it.id == at } ?: shown.firstOrNull().takeIf { first == 0 })?.let { add(it.id) } } }
    if (all.isNotEmpty()) TakeAlong(ui, all)
    LazyColumn(Modifier.fillMaxWidth().testTag("how"), list, PaddingValues(start = 22.dp, end = 14.dp, top = if (all.isEmpty()) 20.dp else 10.dp, bottom = 6.dp)) {
        if (job != null) item(key = "job") { Column(Modifier.padding(bottom = 18.dp)) { Say("What I'm working on", Type.title, modifier = Modifier.semantics { heading() }); Working(job) } }
        else if (live) item(key = "live") { Column(Modifier.padding(bottom = 18.dp)) {
            Say("What I'm doing", Type.title, modifier = Modifier.semantics { heading() })
            (all.firstOrNull { it.waiting } ?: all.lastOrNull { it.mine })?.let { Asked(it.text) }
            ui.doing.ifEmpty { listOf(Did(if (ui.waking) What.WAKE else What.READ)) }.let { d -> d.forEachIndexed { i, x -> Step(x, i == d.lastIndex) } }
        } }
        if (shown.isEmpty() && first == 0) item { Say("Nothing yet. When I answer you, everything I do for it shows up here.", color = paint.muted, modifier = Modifier.padding(bottom = 8.dp)) }
        items(shown, key = { it.id }) { m ->
            val isOpen = m.id in opened
            Column(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
                if (m.id == shown.first().id) Say("How I got there", if (first == 0) Type.title else Type.row, modifier = Modifier.padding(bottom = 6.dp).semantics { heading() })
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClickLabel = if (isOpen) "Close" else "Open") { if (isOpen) opened -= m.id else opened += m.id }.semantics { stateDescription = if (isOpen) "Open" else "Closed" }.heightIn(min = 48.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Say(all.lastOrNull { it.mine && it.id < m.id }?.text?.let { "“${it.replace("\n", " ")}”" } ?: "Sema spoke first", Type.row, if (isOpen) paint.text else paint.muted, lines = if (isOpen) 4 else 1)
                        Say(line(m).ifEmpty { "Right away" }, Type.small, paint.faint)
                    }
                    Icon(if (isOpen) Mark.DOWN else Mark.NEXT, null, paint.faint, 14.dp); Spacer(Modifier.width(8.dp))
                }
                if (isOpen) Column(Modifier.padding(bottom = 14.dp)) {
                    if (m.did.isEmpty()) Say(if (m.took != null) m.took else "No steps to show.", Type.small, paint.muted) else {
                        m.did.forEach { Step(it, false) }
                        m.took?.let { Say(it, Type.small, paint.faint, Modifier.padding(top = 14.dp)) }
                    }
                    ui.world.studies.firstOrNull { it.id == m.study }?.let { s -> Pill("Open my notes", { closed(); ui.model.open(Place.Notes(s.id)) }, Modifier.padding(top = 4.dp), Fill.OUTLINE) }
                }
                Thin()
            }
        }
    }
}

/** The conversations. The one you are in is on the screen, so the list has the others. */
@Composable
fun BoxScope.ChatsPanel(ui: Ui, below: Dp, closed: () -> Unit) = SlideDown("Chats", below, closed) { close ->
    val still = ui.world.chat.none { it.waiting }
    LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(start = 22.dp, end = 10.dp, top = 18.dp, bottom = 6.dp)) {
        item { Row(Modifier.padding(end = 10.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Say("Chats", Type.title, modifier = Modifier.weight(1f).semantics { heading() })
            Pill("New chat", { ui.director.newChat(); close() }, fill = Fill.OUTLINE, enabled = still && ui.world.chat.any { it.mine })
        } }
        if (!still) item { Say("I'm still answering here. You can switch right after.", Type.small, paint.muted, Modifier.padding(bottom = 6.dp)) }
        if (ui.world.shelf.isEmpty()) item { Say("This is the only one so far. A new chat starts fresh, and this one stays here.", Type.small, paint.muted, Modifier.padding(end = 12.dp, bottom = 6.dp)) }
        items(ui.world.shelf, key = { it.id }) { t ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(enabled = still, role = Role.Button, onClickLabel = "Open this chat") { ui.director.openChat(t.id); close() }.heightIn(min = 52.dp).padding(vertical = 7.dp), verticalArrangement = Arrangement.Center) {
                    Say(t.name, Type.row, lines = 1)
                    Say(dayWord(t.at, ui.now) + ", " + t.chat.size.let { "$it messages" }, Type.small, paint.muted, lines = 1)
                }
                IconButton(Mark.CLOSE, "Delete this chat", { ui.model.act("Deleted the chat") { ui.director.dropChat(t.id) } }, color = paint.faint)
            }
        }
    }
}
