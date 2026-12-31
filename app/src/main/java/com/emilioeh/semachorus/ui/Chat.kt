package com.emilioeh.semachorus.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.text.style.TextAlign
import com.emilioeh.semachorus.*
import com.emilioeh.semachorus.talk.Waits
import kotlinx.coroutines.launch

const val HalfChat = .58f

/** Where a half-typed message belongs. */
fun Ui.draftKey() = item?.let { "item$it" } ?: project ?: "sema"

private fun Ui.hint(): String {
    val item = world.item(item)
    val project = world.project(project)
    return when {
        item != null && item.open -> when (item.kind) {
            Kind.BUILD -> if (item.tried) "Say what to change" else "Ask about this build"
            Kind.PLAN -> "Say what to change"
            Kind.STUCK -> "Or say what to try"
            else -> "Or use your own words"
        }
        here.chat -> "Reply to Sema"
        project != null -> "Direct ${project.name}"
        else -> "Ask Sema or start something"
    }
}

@Composable
fun Bar(ui: Ui, modifier: Modifier = Modifier) {
    // On the Sema page the chat is already open.
    val page = ui.here.top == Place.Sema
    val open = page || ui.here.chat
    val key = ui.draftKey()
    val text = ui.model.draft(key)
    val project = ui.project
    val unread = !open && ui.world.chat.any { !it.mine && !it.seen && (project == null || it.projectId == project) }
    val empty = text.isBlank()
    val focus = LocalFocusManager.current
    // Sending puts the keyboard away, so your work shows again above the chat.
    val act = { focus.clearFocus(); ui.settleOnItem(); if (empty) ui.model.showChat(true) else ui.model.send(key) }
    var pulled by remember { mutableFloatStateOf(0f) }
    Column(modifier) { Quoting(ui); Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)
            .draggable(rememberDraggableState { pulled += it }, Orientation.Vertical, enabled = !page, onDragStopped = { if (pulled < -40) { ui.settleOnItem(); ui.model.showChat(true) }; pulled = 0f })
            .clip(RoundedCornerShape(25.dp)).background(paint.card).border(1.dp, if (open) paint.edge.copy(alpha = .6f) else paint.line, RoundedCornerShape(25.dp)),
        verticalAlignment = Alignment.Bottom,
    ) {
        Field(text, { ui.model.type(key, it) }, ui.hint(), Modifier.weight(1f).padding(start = 18.dp, top = 14.dp, bottom = 14.dp).focusRequester(ui.words), send = { if (!empty) act() })
        val off = empty && open
        val says = if (empty) (if (unread) "Open the chat, new message" else "Open the chat") else "Send"
        Box(Modifier.size(50.dp).clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, enabled = !off, role = Role.Button, onClickLabel = says, onClick = act), contentAlignment = Alignment.Center) {
            Box(Modifier.size(34.dp).alpha(if (off) .35f else 1f).clip(CircleShape).background(if (empty && !open) paint.raised else paint.text), contentAlignment = Alignment.Center) {
                Icon(Mark.UP, says, if (empty && !open) paint.text else paint.back, 17.dp)
            }
            if (unread) Box(Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 7.dp)) { Box(Modifier.size(10.dp).clip(CircleShape).background(paint.card), contentAlignment = Alignment.Center) { Box(Modifier.size(7.dp).clip(CircleShape).background(paint.text)) } }
        }
    }
}
}

/** Slides up from the bar and leaves your work showing above. Pull it up for the whole history, down to close. */
@Composable
fun BoxScope.ChatSheet(ui: Ui, room: Dp, bar: Dp) {
    val density = LocalDensity.current
    val typing = WindowInsets.ime.getBottom(density) > 0
    val full = with(density) { (room - 6.dp).toPx() }
    val half = with(density) { (room * HalfChat).toPx() }
    val target = if (!ui.here.chat) 0f else if (ui.here.chatTall || typing) full else half
    val height = remember { Animatable(target) }
    val moves = LocalMotion.current
    LaunchedEffect(target) { if (moves) height.animateTo(target) else height.snapTo(target) }
    val scope = rememberCoroutineScope()

    fun drag(dy: Float) { scope.launch { height.snapTo((height.value - dy).coerceIn(0f, full)) } }
    // Reads the height in the same line as the drags. On a slow moment the finger can lift before the last drag was counted.
    fun settle(speed: Float) = scope.launch {
        val h = height.value
        val goal = when {
            speed < -900 -> full
            speed > 900 -> if (h > half) half else 0f
            h > (half + full) / 2 -> full
            h > half * .62f -> half
            else -> 0f
        }
        ui.model.showChat(goal > 0f, goal == full)
        height.animateTo(if (goal > 0f && typing) full else goal)
    }
    if (height.value <= 1f) return

    val pull = remember(full, half) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || available.y >= 0 || height.value >= full) return Offset.Zero
                drag(available.y); return available
            }
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || available.y <= 0) return Offset.Zero
                drag(available.y); return available
            }
            override suspend fun onPreFling(available: Velocity): Velocity {
                val h = height.value
                if (h == full || h == half) return Velocity.Zero
                settle(available.y); return available
            }
        }
    }
    val edge = paint.edge.copy(alpha = .6f)
    val shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    Column(
        Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(with(density) { height.value.toDp() })
            .clip(shape).background(paint.card)
            // Only the top edge shows: the sides and bottom are drawn just outside.
            .drawBehind { val w = 1.dp.toPx(); drawRoundRect(edge, Offset(-w, w / 2), Size(size.width + 2 * w, size.height + 60.dp.toPx()), CornerRadius(24.dp.toPx()), style = Stroke(w)) }.nestedScroll(pull),
    ) {
        Box(
            Modifier.fillMaxWidth().height(34.dp)
                .draggable(rememberDraggableState { drag(it) }, Orientation.Vertical, onDragStopped = { settle(it) })
                .semantics {
                    contentDescription = "Chat"
                    customActions = listOf(CustomAccessibilityAction("Show all") { ui.model.showChat(true, true); true }, CustomAccessibilityAction("Close the chat") { ui.model.showChat(false); true })
                },
            contentAlignment = Alignment.Center,
        ) { Box(Modifier.size(36.dp, 4.dp).clip(CircleShape).background(paint.edge)) }
        Conversation(ui, Modifier.weight(1f), paint.card, tight = true)
        Spacer(Modifier.height(bar))
    }
}

/** How far the words in a bubble sit from the edge of the list. Words without a bubble line up with them. */
private val Inset = 14.dp

/**
 * Sema's one pearl, in a circle at the top of the chat. It stays while the messages scroll under it, and every move plays here.
 * Smaller in [tight] places: the chat that slides up, the chat beside your work, and while you type.
 */
@Composable
private fun PearlSpot(pearl: PearlState, tight: Boolean, back: Color, about: String?, doing: String, open: () -> Unit) {
    val size by androidx.compose.animation.core.animateDpAsState(if (tight) 46.dp else 62.dp, if (LocalMotion.current) androidx.compose.animation.core.tween(220) else androidx.compose.animation.core.snap(), label = "pearl")
    val fill = if (back == paint.card) paint.back else paint.card
    Column(
        Modifier.clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, role = Role.Button, onClickLabel = "See what Sema does", onClick = open)
            .clearAndSetSemantics { contentDescription = if (about == null) "Sema's pearl" else "Sema's pearl, about $about"; stateDescription = doing; heading(); role = Role.Button; onClick("See what Sema does") { open(); true } },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Not clipped: in a big move the lines reach a little over the edge.
        Box(Modifier.size(size).background(fill, CircleShape).border(1.dp, paint.line, CircleShape), contentAlignment = Alignment.Center) { Pearl(size * .46f, fill, pearl) }
        if (about != null) Say(about, Type.small, paint.muted, Modifier.padding(top = 3.dp).widthIn(max = 190.dp), lines = 1)
    }
}

/**
 * The words, drawn on [back]. The list scrolls behind the pearl at the top, and can scroll behind something at the bottom that is [below] high.
 * [corner] goes at the top right, [side] at the top left, and [card] under the pearl.
 */
@Composable
fun Conversation(ui: Ui, modifier: Modifier, back: Color, below: Dp = 0.dp, tight: Boolean = false, corner: @Composable () -> Unit = {}, side: @Composable () -> Unit = {}, card: (@Composable () -> Unit)? = null) {
    val project = ui.project
    val all = ui.world.chatOf(project)
    LaunchedEffect(all.size, project) { ui.director.seen(project) }
    val move = when {
        ui.world.trouble.hot -> Move.REST
        ui.busy == Busy.WORKING -> Move.WORK
        ui.looking != null -> Move.SPLIT
        ui.busy == Busy.TALKING || all.any { it.waiting } -> Move.LEAP
        else -> Move.REST
    }
    val pearl = rememberPearl(move)
    var high by remember { mutableIntStateOf(0) }
    val above = with(LocalDensity.current) { high.toDp() }
    val typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val about = ui.world.project(project)?.takeIf { tight && !it.unnamed }?.name
    // Solid behind the pearl, its name and a card, and a fade under them, so words never show around them.
    val solid = if (card != null) 1f else if (about != null) .86f else .62f
    // The message whose steps are open. Below zero is what runs right now.
    var behind by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<Int?>(null) }
    Box(modifier.fillMaxWidth()) {
        if (all.isEmpty()) BoxWithConstraints(Modifier.fillMaxSize().padding(start = 28.dp, end = 28.dp, top = above, bottom = below), contentAlignment = Alignment.Center) {
            val size = min(132.dp, maxHeight * .4f)
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Pearl(size, back, pearl)
                Spacer(Modifier.height(size * .3f))
                Say("Say what to build, or ask how the work is going.", color = paint.muted, align = TextAlign.Center)
            }
        } else Messages(ui, all, project, back, above, below) { behind = it }
        Column(Modifier.fillMaxWidth().onSizeChanged { high = it.height }) {
            Box(Modifier.fillMaxWidth().then(if (all.isEmpty()) Modifier else Modifier.background(Brush.verticalGradient(0f to back, solid to back, 1f to back.copy(alpha = if (card != null) 1f else 0f)))).padding(top = 6.dp, bottom = 14.dp)) {
                Box(Modifier.align(Alignment.CenterStart)) { side() }
                if (all.isNotEmpty()) Box(Modifier.align(Alignment.TopCenter)) {
                    PearlSpot(pearl, tight || typing, back, about, when (move) { Move.REST -> "Resting"; Move.SPLIT -> "Looking something up"; Move.WORK -> "Working"; Move.LEAP -> "Answering" }.let { (if (all.isEmpty()) null else doingNow(ui)) ?: it }) { behind = -1 }
                }
                Box(Modifier.align(if (all.isEmpty()) Alignment.CenterEnd else Alignment.TopEnd).then(if (about == null && all.isNotEmpty()) Modifier.heightIn(min = if (tight || typing) 46.dp else 62.dp) else Modifier), contentAlignment = Alignment.Center) { corner() }
            }
            if (card != null) {
                Box(Modifier.background(back)) { card() }
                Box(Modifier.fillMaxWidth().height(20.dp).background(Brush.verticalGradient(listOf(back, back.copy(alpha = 0f)))))
            }
        }
        if (ui.model.chats) ChatsPanel(ui, below) { ui.model.chats = false } else behind?.let { id -> HowPanel(ui, all, id, below) { behind = null } }
    }
}

@Composable
private fun Messages(ui: Ui, all: List<Msg>, project: String?, back: Color, above: Dp, below: Dp, behind: (Int) -> Unit) {
    val last = all.last()
    // Until build 113 this left out the message that waits for its answer, so the growing words never showed.
    val answering = ui.busy == Busy.TALKING && !ui.world.trouble.hot && (last.mine || all.any { it.waiting })
    val thinking = answering || last.mine && !last.waiting && ui.busy == Busy.WORKING && ui.world.jobs.any { it.phase == Phase.PLANNING && !it.paused && it.projectId == last.projectId }
    val list = rememberLazyListState()
    // An answer that is longer than the screen starts at its first line, not at its last.
    LaunchedEffect(all.last().id) {
        list.scrollToItem(0)
        // What it asks you to tap has to be there, also above the keyboard. "Look it up" once stood below the edge.
        if (!last.mine && last.chips.isEmpty()) list.layoutInfo.let { i -> val room = i.viewportSize.height - i.beforeContentPadding - i.afterContentPadding; i.visibleItemsInfo.firstOrNull { it.key == last.id }?.let { if (it.size > room) list.scrollBy((it.size - room).toFloat()) } }
    }
    LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(start = 14.dp, end = 14.dp, top = above, bottom = 10.dp + below), reverseLayout = true) {
        // The answer grows in its own bubble. When it is done, the real message takes its place.
        val saying = ui.saying?.takeIf { answering && ui.looking == null }
        item(key = "waiting") { 
            val line = Waits.line(ui.doing, all.lastOrNull { it.waiting } ?: last.takeIf { it.mine }, ui.waking && answering)
            // While the words come, the dots stand under them, and they stay until the last check is done.
            if (saying != null) Saying(saying, line.takeIf { ui.doing.lastOrNull()?.what.let { it != null && it != What.WRITE && it != What.READ } }, back) else if (thinking) Wait(line, back) else if (all.any { it.waiting }) Waiting(ui, all)
            else ui.running()?.takeIf { project == null || it.projectId == project }?.let { j -> Box(Modifier.clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, role = Role.Button, onClickLabel = "See what Sema does") { behind(-1) }) { Wait("Working on “${j.title}”. " + (doingNow(ui)?.takeIf { it != "Planning “${j.title}”" } ?: "Writing the plan") + ".", back) } }
        }
        itemsIndexed(all.asReversed(), key = { _, m -> m.id }) { i, msg ->
            val before = all.getOrNull(all.size - 2 - i)
            Column(Modifier.fillMaxWidth()) {
                if (before == null || dayWord(before.at, ui.now) != dayWord(msg.at, ui.now)) Heading(dayWord(msg.at, ui.now), Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp, bottom = 8.dp))
                if (project == null && msg.projectId != null && msg.projectId != before?.projectId)
                    ui.world.project(msg.projectId)?.takeIf { !it.unnamed }?.let { Say(it.name, Type.small, paint.faint, Modifier.padding(start = Inset, top = 4.dp, bottom = 4.dp)) }
                Line(ui, msg, back, behind)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Line(ui: Ui, msg: Msg, back: Color, behind: (Int) -> Unit) {
    val focus = LocalFocusManager.current
    val shape = RoundedCornerShape(18.dp)
    // The side says who wrote it. A screen reader can't see that, so it hears the name.
    val who = Modifier.semantics { contentDescription = (if (msg.mine) "You: " else "Sema: ") + msg.text }
    if (msg.mine) {
        ui.world.chat.firstOrNull { it.id == msg.quotes }?.let { q -> Say("About “${q.text.replace("\n", " ")}”", Type.small, paint.faint, Modifier.fillMaxWidth().padding(start = 60.dp, end = Inset, top = 6.dp), lines = 1, align = TextAlign.End) }
        Box(Modifier.fillMaxWidth().padding(start = 44.dp, top = 5.dp, bottom = 5.dp), contentAlignment = Alignment.CenterEnd) {
            Box(Modifier.clip(shape).background(paint.raised).padding(horizontal = Inset, vertical = 9.dp)) { Say(msg.text, modifier = who) }
        }
        return
    }
    Column(Modifier.fillMaxWidth().padding(top = 5.dp, bottom = 5.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
        Column(Modifier.padding(end = 30.dp).clip(shape).background(if (back == paint.card) paint.back else paint.card).border(1.dp, paint.line, shape).padding(horizontal = Inset, vertical = 9.dp)) {
            Say(msg.text, modifier = who)
            if (msg.searched != null) Say("I searched for “${msg.searched}”.", Type.small, paint.muted, Modifier.padding(top = 6.dp))
        }
        if (msg.pages.isNotEmpty()) Pages(msg)
        val item = ui.world.item(msg.opens)
        if (item != null && item.id != ui.item) ItemCard(ui, item)
        if (msg.chips.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { msg.chips.forEach { c -> Pill(c, { focus.clearFocus(); ui.model.chip(msg, c) }, fill = Fill.OUTLINE) } }
        ui.world.studies.firstOrNull { it.id == msg.study }?.let { StudyCard(ui, it) }
        if (msg.took != null || msg.from != null) UnderAnswer(ui, msg, behind)
    }
}

/** What Sema is saying right now, with the dots under it until everything is done. A screen reader waits for the whole message. */
@Composable
private fun Saying(text: String, line: String?, back: Color) {
    val shape = RoundedCornerShape(18.dp)
    Column(Modifier.padding(end = 30.dp, top = 5.dp, bottom = 5.dp).clip(shape).background(if (back == paint.card) paint.back else paint.card).border(1.dp, paint.line, shape).padding(horizontal = Inset, vertical = 9.dp)) {
        Say(text, modifier = Modifier.clearAndSetSemantics { contentDescription = "Sema is answering"; this.text = androidx.compose.ui.text.AnnotatedString(text); testTag = "saying" })
        Row(Modifier.padding(top = 9.dp, bottom = 3.dp), verticalAlignment = Alignment.CenterVertically) { Beads(); if (line != null) Say(line, Type.small, paint.muted, Modifier.padding(start = 10.dp)) }
    }
}

/** Where the answer comes from. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Pages(msg: Msg) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        msg.pages.distinctBy { com.emilioeh.semachorus.talk.Lookup.site(it.address) }.take(3).forEach { p ->
            Pill(com.emilioeh.semachorus.talk.Lookup.site(p.address), { runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(p.address))) } }, fill = Fill.OUTLINE)
        }
    }
}

/** What a message is about, one tap away. */
@Composable
private fun ItemCard(ui: Ui, item: Item) {
    val go = { ui.model.open(Place.Review(item.id)); ui.model.showChat(false) }
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier.padding(top = 8.dp, bottom = 2.dp).fillMaxWidth().clip(shape).background(if (ui.here.top == Place.Sema) paint.card else paint.raised.copy(alpha = .5f)).border(1.dp, paint.line, shape)
            .clickable(role = Role.Button, onClickLabel = if (item.open) item.button else "Open", onClick = go).padding(start = 14.dp, end = 10.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Dot(if (item.open) item.signal else Signal.READY)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Say(if (item.open) item.title else ui.world.doneTitle(item), Type.row, lines = 2)
            Say(if (item.open) ui.world.project(item.projectId)?.name ?: "" else item.outcome ?: "", Type.small, paint.muted, lines = 1)
        }
        Pill(if (item.open) item.button else "Open", go)
    }
}

/** Why there is no answer yet. While the model that writes code is loaded, the one that talks can't be. */
@Composable
private fun Waiting(ui: Ui, all: List<Msg>) {
    if (all.none { it.waiting }) return
    val job = ui.world.jobs.firstOrNull { j -> j.phase == Phase.PLANNING || j.steps.any { it.state == StepState.WORKING } }
    Row(Modifier.padding(start = Inset, end = 30.dp, top = 5.dp, bottom = 8.dp)) {
        Column(Modifier.weight(1f)) {
            when {
                ui.world.trouble.hot -> Say("Your message is saved. I'll answer when the phone is ready again.", Type.small, paint.muted)
                ui.busy == Busy.WORKING && job != null -> {
                    Say("I'm in the middle of “${job.title}”. I can work or talk, not both at once. I'll answer after this step.", Type.small, paint.muted)
                    Pill("Answer now", { ui.director.answerNow() }, fill = Fill.OUTLINE)
                    Say("That stops the step. It starts over after.", Type.small, paint.faint)
                }
                else -> Say("I'll get to that in a moment.", Type.small, paint.muted)
            }
        }
    }
}
