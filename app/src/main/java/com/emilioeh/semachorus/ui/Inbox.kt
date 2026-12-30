package com.emilioeh.semachorus.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.emilioeh.semachorus.*

/** [chosen] is the row shown beside the list on the open screen. */
@Composable
fun InboxPage(ui: Ui, chosen: Int?) {
    val waiting = ui.world.waitingItems()
    val done = ui.world.doneItems()
    Column(Modifier.fillMaxSize()) {
        Header(ui, "Inbox", null, pushed = false, home = true)
        // The end of the list can scroll clear of the floating bar.
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 16.dp + ui.tabs)) {
            if (ui.world.projects.isEmpty()) {
                Nothing("Nothing here yet", "Tell Sema what you want to build, or connect a project you already have.") { Pill("New project", { ui.model.open(Place.NewProject) }, fill = Fill.SOLID) }
                return@Column
            }
            Heading("Needs you", Modifier.padding(start = 20.dp, top = 18.dp, bottom = 4.dp))
            if (waiting.isEmpty()) Say(quiet(ui.world), Type.body, paint.muted, Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
            waiting.forEachIndexed { i, item -> ItemRow(ui, item, chosen == item.id, chosen != null); if (i < waiting.lastIndex && chosen == null) Thin(Modifier.padding(start = 42.dp, end = 20.dp)) }
            if (done.isNotEmpty()) Heading("Done", Modifier.padding(start = 20.dp, top = 22.dp, bottom = 4.dp))
            done.take(12).forEach { DoneRow(ui, it, chosen == it.id) }
        }
    }
}

private fun quiet(world: World): String {
    val job = world.jobs.firstOrNull { it.live && it.working && !it.paused } ?: return "Nothing needs you."
    return "Nothing needs you. Sema is working on “${job.title}”."
}

@Composable
fun NothingWaiting(ui: Ui) = Column(Modifier.fillMaxSize()) {
    Header(ui, "", null, pushed = false)
    Nothing("Nothing needs you", "When Sema has a question or a build, it opens here.") {}
}

@Composable
fun Nothing(title: String, text: String, button: @Composable () -> Unit) = Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 40.dp)) {
    Say(title, Type.title)
    Spacer(Modifier.height(6.dp))
    Say(text, color = paint.muted)
    Spacer(Modifier.height(10.dp))
    button()
}

/** One short row, one button. */
@Composable
fun ItemRow(ui: Ui, item: Item, chosen: Boolean = false, narrow: Boolean = false, project: Boolean = true) {
    Row(
        Modifier.fillMaxWidth().background(if (chosen) paint.raised else Color.Transparent).clickable(role = Role.Button, onClickLabel = item.button) { ui.model.review(item.id) }
            .heightIn(min = 74.dp).padding(start = 20.dp, end = if (narrow) 16.dp else 20.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f)) {
            Box(Modifier.padding(top = 6.dp)) { Dot(item.signal) }
            Column(Modifier.padding(horizontal = 14.dp)) {
                Say(item.title, Type.row, lines = 2)
                Spacer(Modifier.height(2.dp))
                Say((if (ui.world.madeUp(item)) "Sample. " else "") + (if (project) "${ui.world.project(item.projectId)?.name}. " else "") + item.sub, Type.small, paint.muted, lines = 2)
            }
        }
        if (!narrow) Pill(item.button, { ui.model.review(item.id) })
    }
}

@Composable
fun DoneRow(ui: Ui, item: Item, chosen: Boolean = false) {
    Row(Modifier.fillMaxWidth().background(if (chosen) paint.raised else Color.Transparent).clickable(role = Role.Button, onClickLabel = "Open") { ui.model.review(item.id) }.heightIn(min = 56.dp).padding(horizontal = 20.dp, vertical = 8.dp)) {
        Box(Modifier.padding(top = 6.dp)) { Dot(Signal.READY) }
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Say(ui.world.doneTitle(item), Type.body, paint.muted, lines = 1)
            Say("${item.outcome}, ${ago(item.at, ui.now)}", Type.small, paint.faint, lines = 1)
        }
    }
}
