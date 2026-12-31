package com.emilioeh.semachorus.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.emilioeh.semachorus.talk.ModelFile
import com.emilioeh.semachorus.talk.ModelState
import com.emilioeh.semachorus.talk.ORNITH_9B
import com.emilioeh.semachorus.talk.QWEN_4B
import com.emilioeh.semachorus.talk.QWEN_9B
import com.emilioeh.semachorus.talk.gb
import com.emilioeh.semachorus.talk.says
import java.util.Locale

private fun ModelFile.note(): String = when (file) {
    QWEN_9B.file -> "The one to start with. Tested on a Fold 8."
    ORNITH_9B.file -> "Faster at reading long code files."
    QWEN_4B.file -> "Lighter on memory and faster to write."
    else -> ""
}

/** Collapsed Settings row for choosing and downloading the on-device coding model. */
@Composable
fun CoderPart(ui: Ui) {
    val c = ui.model.coder
    val selectedModel by c.selected.collectAsState()
    val state by c.state.collectAsState()
    val speed by c.speed.collectAsState()
    val noChip by c.noChip.collectAsState()
    val bench by ui.model.hasBench.collectAsState()
    val second by c.secondState.collectAsState()
    var open by remember { mutableStateOf(false) }
    var confirmingDelete by remember { mutableStateOf(false) }

    val summary = when (state) {
        ModelState.Missing -> "Not downloaded"
        is ModelState.Downloading -> "Downloading..."
        ModelState.Checking -> "Checking file..."
        is ModelState.Broken -> "Needs attention"
        ModelState.Ready -> "${selectedModel.name}, on this phone"
    }

    Column(
        Modifier.fillMaxWidth()
            .clickable(role = Role.Button, onClickLabel = "Show more") { open = !open }
            .padding(vertical = 13.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Say("Writes the code", Type.row)
                Say(summary, Type.small, paint.muted)
            }
            Icon(if (open) Mark.CLOSE else Mark.DOWN, if (open) "Show less" else "Show more", paint.muted, 14.dp)
        }
        if (open) {
            Spacer(Modifier.height(10.dp))
            Say("Runs on this phone and takes turns in memory with the talking model.", Type.small, paint.muted)
            Spacer(Modifier.height(10.dp))
            c.catalog.forEach { option ->
                val active = option.file == selectedModel.file
                Row(
                    Modifier.fillMaxWidth()
                        .padding(vertical = 3.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (active) paint.raised else androidx.compose.ui.graphics.Color.Transparent)
                        .clickable(role = Role.RadioButton) { c.select(option) }
                        .semantics { selected = active }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Say("${option.name} (${gb(option.bytes)})", Type.button, paint.text)
                        Say(option.note(), Type.small, paint.muted)
                    }
                    if (active) Icon(Mark.CHECK, "Selected", paint.text, 15.dp)
                }
            }
            Spacer(Modifier.height(10.dp))
            when (val s = state) {
                ModelState.Missing -> {
                    Say("Downloads ${selectedModel.name} (${gb(selectedModel.bytes)}) over Wi-Fi.", Type.small, paint.muted)
                    Spacer(Modifier.height(6.dp))
                    Pill("Download", { c.download() }, fill = Fill.OUTLINE)
                }
                is ModelState.Downloading -> {
                    Say("Downloading ${selectedModel.name}. You can leave the app.", Type.small, paint.muted)
                    Box(
                        Modifier.padding(top = 9.dp, bottom = 8.dp).fillMaxWidth().height(4.dp)
                            .clip(CircleShape).background(paint.raised)
                            .semantics { progressBarRangeInfo = ProgressBarRangeInfo(s.bytes.toFloat() / selectedModel.bytes, 0f..1f) },
                    ) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth((s.bytes.toFloat() / selectedModel.bytes).coerceIn(0f, 1f)).clip(CircleShape).background(paint.text))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Say(s.says(selectedModel.bytes), Type.small, paint.muted, Modifier.weight(1f))
                        Pill("Stop", { c.delete() }, fill = Fill.PLAIN)
                    }
                }
                ModelState.Checking -> Say("Checking that ${selectedModel.name} arrived whole. This takes a few seconds.", Type.small, paint.muted)
                is ModelState.Broken -> {
                    Say(s.why, Type.small, paint.muted)
                    Spacer(Modifier.height(6.dp))
                    Pill("Try again", { c.download() }, fill = Fill.OUTLINE)
                }
                ModelState.Ready -> {
                    val took = speed?.let { "The last coding turn took %.1f seconds on the ${if (it.chip) "AI chip" else "processor"}.".format(Locale.US, it.seconds) }
                    Say(
                        when {
                            noChip != null -> "It runs on the processor because the AI chip didn't work: $noChip. ${took.orEmpty()}"
                            took != null -> took
                            else -> "Ready on the phone's AI chip. The first run answers a quick check."
                        }.trim(),
                        Type.small,
                        paint.muted,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (noChip != null) Pill("Try the AI chip again", { c.tryChip() }, fill = Fill.OUTLINE)
                        Pill("Delete it", { confirmingDelete = true }, fill = Fill.OUTLINE)
                    }
                }
            }
            if (bench || second != ModelState.Missing) SecondModel(c)
        }
    }
    Thin()
    if (confirmingDelete) Ask(
        "Delete ${selectedModel.name}?",
        "This frees ${gb(selectedModel.bytes)}. Until you download one again, Sema can talk but can't plan or build.",
        { confirmingDelete = false },
    ) {
        Pill("Delete it", { confirmingDelete = false; c.delete() }, Modifier.fillMaxWidth(), Fill.SOLID, big = true)
        Pill("Not now", { confirmingDelete = false }, Modifier.fillMaxWidth(), Fill.OUTLINE, big = true)
    }
}

/** The one that only changes to your real apps need. */
@Composable
private fun SecondModel(c: com.emilioeh.semachorus.work.Coder) {
    val state by c.secondState.collectAsState()
    Spacer(Modifier.height(18.dp))
    Say("To change your own apps", Type.button)
    Say("For apps you have on GitHub, a second model writes the change: ${c.second.name} (${gb(c.second.bytes)}). ${QWEN_9B.name} finds the place and checks the work, so that one has to be here too.", Type.small, paint.muted)
    Spacer(Modifier.height(6.dp))
    when (val s = state) {
        ModelState.Missing -> Pill("Download ${c.second.name}", { c.downloadSecond() }, fill = Fill.OUTLINE)
        is ModelState.Downloading -> Row(verticalAlignment = Alignment.CenterVertically) { Say(s.says(c.second.bytes), Type.small, paint.muted, Modifier.weight(1f)); Pill("Stop", { c.deleteSecond() }, fill = Fill.PLAIN) }
        ModelState.Checking -> Say("Checking that ${c.second.name} arrived whole. This takes a few seconds.", Type.small, paint.muted)
        is ModelState.Broken -> { Say(s.why, Type.small, paint.muted); Spacer(Modifier.height(6.dp)); Pill("Try again", { c.downloadSecond() }, fill = Fill.OUTLINE) }
        ModelState.Ready -> Row(verticalAlignment = Alignment.CenterVertically) { Say("${c.second.name} is on this phone.", Type.small, paint.muted, Modifier.weight(1f)); Pill("Delete it", { c.deleteSecond() }, fill = Fill.PLAIN) }
    }
}
