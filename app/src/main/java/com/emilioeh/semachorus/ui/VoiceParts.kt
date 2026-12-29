package com.emilioeh.semachorus.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.emilioeh.semachorus.talk.*

/** Getting the model Sema talks with: what it is, how far it is, and the one thing you can do about it. */
@Composable
fun VoiceState(ui: Ui) {
    val v = ui.model.voice; val m = v.model; val s = ui.voice
    Column(Modifier.fillMaxWidth()) {
        when (s) {
            ModelState.Missing -> {
                Say("Sema's replies are still written in advance. To really talk, download ${m.name}. It is ${gb(m.bytes)}, over Wi-Fi, and everything you say stays on this phone.", Type.small, paint.muted)
                Pill("Download", { v.download() }, fill = Fill.OUTLINE)
            }
            is ModelState.Downloading -> {
                Say("Downloading ${m.name}. You can leave the app.", Type.small, paint.muted)
                Box(Modifier.padding(top = 9.dp, bottom = 8.dp).fillMaxWidth().height(4.dp).clip(CircleShape).background(paint.raised).semantics { progressBarRangeInfo = ProgressBarRangeInfo(s.bytes.toFloat() / m.bytes, 0f..1f) }) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(s.bytes.toFloat() / m.bytes).clip(CircleShape).background(paint.text))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Say(s.says(m.bytes), Type.small, paint.muted, Modifier.weight(1f))
                    Pill("Stop", { v.delete() }, fill = Fill.PLAIN)
                }
            }
            ModelState.Checking -> Say("Checking that ${m.name} arrived whole. This takes a few seconds.", Type.small, paint.muted)
            is ModelState.Broken -> {
                Say(s.why, Type.small, paint.muted)
                Pill("Try again", { v.download() }, fill = Fill.OUTLINE)
            }
            ModelState.Ready -> {}
        }
    }
}

/** On the Sema page, until the model is there. */
@Composable
fun VoiceCard(ui: Ui, modifier: Modifier = Modifier) {
    if (ui.voice == ModelState.Ready) return
    Card(modifier.padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 6.dp)) { VoiceState(ui) }
}

/** In Settings. */
@Composable
fun VoicePart(ui: Ui) {
    val v = ui.model.voice
    var sure by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(vertical = 13.dp)) {
        Say("Talks with you", Type.row)
        if (ui.voice == ModelState.Ready) {
            Say("${v.model.name}, on this phone", Type.small, paint.muted)
            Say("It answers you and asks the first question about new work. It can't stay loaded next to the one that writes code, so later the two will take turns.", Type.small, paint.muted, Modifier.padding(top = 8.dp))
            Pill("Delete it", { sure = true }, fill = Fill.OUTLINE)
        } else { Spacer(Modifier.height(4.dp)); VoiceState(ui) }
    }
    Thin()
    if (sure) Ask("Delete ${v.model.name}?", "This frees ${gb(v.model.bytes)}. Sema's replies are written in advance again until you download it again.", { sure = false }) {
        Pill("Delete it", { sure = false; v.delete() }, Modifier.fillMaxWidth(), Fill.SOLID, big = true)
        Pill("Not now", { sure = false }, Modifier.fillMaxWidth(), Fill.OUTLINE, big = true)
    }
}
