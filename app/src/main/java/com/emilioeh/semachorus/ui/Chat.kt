package com.emilioeh.semachorus.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.emilioeh.semachorus.*
import kotlinx.coroutines.launch

const val HalfChat = .58f

/** Where a half-typed message belongs. */
fun Ui.draftKey() = model.openItem?.let { "item$it" } ?: model.chatProject ?: "inbox"

private fun Ui.hint(): String {
    val item = world.item(model.openItem)
    val project = world.project(model.chatProject)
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
    val key = ui.draftKey()
    val text = ui.model.draft(key)
    val project = ui.model.chatProject
    val unread = !ui.here.chat && ui.world.chat.any { !it.mine && !it.seen && (project == null || it.projectId == project) }
    val empty = text.isBlank()
    val focus = LocalFocusManager.current
    // Sending puts the keyboard away, so your work shows again above the chat.
    val act = { focus.clearFocus(); if (empty) ui.model.showChat(true) else ui.model.send(key) }
    var pulled by remember { mutableFloatStateOf(0f) }
    Row(
        modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)
            .draggable(rememberDraggableState { pulled += it }, Orientation.Vertical, onDragStopped = { if (pulled < -40) ui.model.showChat(true); pulled = 0f })
            .clip(RoundedCornerShape(25.dp)).background(paint.card).border(1.dp, if (ui.here.chat) paint.edge.copy(alpha = .6f) else paint.line, RoundedCornerShape(25.dp)),
        verticalAlignment = Alignment.Bottom,
    ) {
        Field(text, { ui.model.type(key, it) }, ui.hint(), Modifier.weight(1f).padding(start = 18.dp, top = 14.dp, bottom = 14.dp).focusRequester(ui.words), send = { if (!empty) act() })
        val off = empty && ui.here.chat
        val says = if (empty) (if (unread) "Open the chat, new message" else "Open the chat") else "Send"
        Box(Modifier.size(50.dp).clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, enabled = !off, role = Role.Button, onClickLabel = says, onClick = act), contentAlignment = Alignment.Center) {
            Box(Modifier.size(34.dp).alpha(if (off) .35f else 1f).clip(CircleShape).background(if (empty && !ui.here.chat) paint.raised else paint.text), contentAlignment = Alignment.Center) {
                Icon(Mark.UP, says, if (empty && !ui.here.chat) paint.text else paint.back, 17.dp)
            }
            if (unread) Box(Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 7.dp)) { Box(Modifier.size(10.dp).clip(CircleShape).background(paint.card), contentAlignment = Alignment.Center) { Box(Modifier.size(7.dp).clip(CircleShape).background(paint.text)) } }
        }
    }
}

/** Slides up from the bar and leaves your work showing above. Pull it up for the whole history, down to close. */
@Composable
fun BoxScope.ChatSheet(ui: Ui, room: Dp, bar: Dp) {
    val density = LocalDensity.current
    val top = with(density) { WindowInsets.statusBars.getTop(density).toDp() }
    val typing = WindowInsets.ime.getBottom(density) > 0
    val full = with(density) { (room - top - 6.dp).toPx() }
    val half = with(density) { (room * HalfChat).toPx() }
    val target = if (!ui.here.chat) 0f else if (ui.here.chatTall || typing) full else half
    val height = remember { Animatable(target) }
    val moves = LocalMotion.current
    LaunchedEffect(target) { if (moves) height.animateTo(target) else height.snapTo(target) }
    val scope = rememberCoroutineScope()

    fun drag(dy: Float) { scope.launch { height.snapTo((height.value - dy).coerceIn(0f, full)) } }
    fun settle(speed: Float) {
        val h = height.value
        val goal = when {
            speed < -900 -> full
            speed > 900 -> if (h > half) half else 0f
            h > (half + full) / 2 -> full
            h > half * .62f -> half
            else -> 0f
        }
        ui.model.showChat(goal > 0f, goal == full)
        scope.launch { height.animateTo(if (goal > 0f && typing) full else goal) }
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
        Conversation(ui, Modifier.weight(1f))
        Spacer(Modifier.height(bar))
    }
}

@Composable
fun Conversation(ui: Ui, modifier: Modifier) {
    val project = ui.model.chatProject
    val all = ui.world.chat.filter { project == null || it.projectId == project }
    LaunchedEffect(all.size, project) { ui.director.seen(project) }
    if (all.isEmpty()) {
        Box(modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
            Say("Say what to build, or ask how the work is going.", color = paint.muted)
        }
        return
    }
    val list = rememberLazyListState()
    LaunchedEffect(all.last().id) { list.scrollToItem(0) }
    LazyColumn(modifier.fillMaxWidth(), list, PaddingValues(horizontal = 18.dp, vertical = 10.dp), reverseLayout = true) {
        item(key = "waiting") { Waiting(ui, all) }
        itemsIndexed(all.asReversed(), key = { _, m -> m.id }) { i, msg ->
            val before = all.getOrNull(all.size - 2 - i)
            Column(Modifier.fillMaxWidth()) {
                if (before == null || dayWord(before.at, ui.now) != dayWord(msg.at, ui.now)) Heading(dayWord(msg.at, ui.now), Modifier.padding(top = 8.dp, bottom = 8.dp))
                if (project == null && msg.projectId != null && msg.projectId != before?.projectId)
                    Say(ui.world.project(msg.projectId)?.name ?: "", Type.small, paint.faint, Modifier.padding(top = 4.dp, bottom = 4.dp))
                Line(ui, msg)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Line(ui: Ui, msg: Msg) {
    val focus = LocalFocusManager.current
    if (msg.mine) {
        Box(Modifier.fillMaxWidth().padding(start = 40.dp, top = 6.dp, bottom = 8.dp), contentAlignment = Alignment.CenterEnd) {
            Box(Modifier.clip(RoundedCornerShape(17.dp)).background(paint.raised).padding(horizontal = 14.dp, vertical = 9.dp)) { Say(msg.text) }
        }
        return
    }
    Column(Modifier.padding(top = 5.dp, bottom = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
        Say(msg.text)
        val item = ui.world.item(msg.opens)
        if (item != null && item.id != ui.model.openItem) Pill(if (item.open) item.button else "Open", { ui.model.open(Place.Review(item.id)); ui.model.showChat(false) }, fill = Fill.OUTLINE)
        if (msg.chips.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { msg.chips.forEach { c -> Pill(c, { focus.clearFocus(); ui.model.chip(msg, c) }, fill = Fill.OUTLINE) } }
    }
}

/** Why there is no answer yet. While the model that writes code is loaded, the one that talks can't be. */
@Composable
private fun Waiting(ui: Ui, all: List<Msg>) {
    if (all.none { it.waiting }) return
    val job = ui.world.jobs.firstOrNull { j -> j.phase == Phase.PLANNING || j.steps.any { it.state == StepState.WORKING } }
    Column(Modifier.padding(top = 2.dp, bottom = 6.dp)) {
        when {
            ui.world.trouble.stops -> Say("Your message is saved. I'll answer when the phone is ready again.", Type.small, paint.muted)
            ui.busy == Busy.WORKING && job != null -> {
                Row { Box(Modifier.padding(top = 5.dp)) { Dot(Signal.WORKING) }; Spacer(Modifier.width(10.dp))
                    Say("I'm in the middle of “${job.title}”. I can work or talk, not both at once. I'll answer after this step.", Type.small, paint.muted) }
                Pill("Answer now", { ui.director.answerNow() }, fill = Fill.OUTLINE)
                Say("That stops the step. It starts over after.", Type.small, paint.faint)
            }
            else -> Row(verticalAlignment = Alignment.CenterVertically) { Dot(Signal.WORKING); Spacer(Modifier.width(10.dp)); Say("Sema is answering", Type.small, paint.muted) }
        }
    }
}
