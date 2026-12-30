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
                Say(if (ui.talks == null) "Sema's replies are still written in advance. To really talk, download ${m.name}. It is ${gb(m.bytes)}, over Wi-Fi, and everything you say stays on this phone."
                    else "There's a new model to talk with, ${m.name}. In our tests it said fewer untrue things. It is ${gb(m.bytes)}, over Wi-Fi. Until it's here, Sema talks with ${ui.talks.name}, and your chats and projects stay either way.", Type.small, paint.muted)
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

@Composable
fun voiceCardShows(ui: Ui): Boolean {
    val v = ui.model.voice; val old by v.old.collectAsState(); val offer by v.offerToDelete.collectAsState()
    return ui.voice != ModelState.Ready || offer && old != null
}

/** After the app closed by itself. It says so, and lets you pass on why. */
@Composable
fun EndedCard(ui: Ui, modifier: Modifier = Modifier) {
    val ended = ui.model.ended ?: return
    val context = androidx.compose.ui.platform.LocalContext.current
    Card(modifier.padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 6.dp)) {
        Say("${if (ended.closed) "I closed by myself" else "Something broke in me"} at ${java.text.SimpleDateFormat("h:mm a", java.util.Locale.US).format(java.util.Date(ended.at))}. That's a fault of mine, not yours. Your chats and projects are still here.", Type.small)
        Say("The details say which part broke. They hold nothing you wrote, and they only leave the phone if you share them.", Type.small, paint.muted, Modifier.padding(top = 6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("Share the details", {
                val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, ended.details)
                runCatching { context.startActivity(android.content.Intent.createChooser(send, "What went wrong in Sema Chorus")) }
            }, fill = Fill.OUTLINE)
            Pill("OK", { ui.model.knowsWhy() }, fill = Fill.PLAIN)
        }
    }
}

/** On the Sema page, until the model is there. After its first answer, the one before it can go. */
@Composable
fun VoiceCard(ui: Ui, modifier: Modifier = Modifier) {
    if (!voiceCardShows(ui)) return
    val v = ui.model.voice; val old by v.old.collectAsState()
    Card(modifier.padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 6.dp)) {
        val o = old
        if (ui.voice != ModelState.Ready || o == null) VoiceState(ui) else {
            Say("${v.model.name} is talking now. The one before it, ${o.name}, isn't needed anymore and takes ${gb(o.bytes)}.", Type.small, paint.muted)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Pill("Delete the old one", { v.deleteOld() }, fill = Fill.OUTLINE); Pill("Keep it", { v.keepOld() }, fill = Fill.PLAIN) }
        }
    }
}

/** In Settings. */
@Composable
fun VoicePart(ui: Ui) {
    val v = ui.model.voice
    val old by v.old.collectAsState()
    var sure by remember { mutableStateOf(false) }; var sureOld by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(vertical = 13.dp)) {
        Say("Talks with you", Type.row)
        if (ui.voice == ModelState.Ready) {
            Say("${v.model.name}, on this phone", Type.small, paint.muted)
            val speed by v.speed.collectAsState(); val noChip by v.noChip.collectAsState()
            val took = speed?.let { "The last answer took %.1f seconds on the ${if (it.chip) "AI chip" else "processor"}.".format(java.util.Locale.US, it.seconds) }
            Say(when {
                noChip != null -> "It runs on the processor, which is slower, because the AI chip didn't work: $noChip. ${took.orEmpty()}"
                took != null -> took
                else -> "It runs on the phone's AI chip. The first time, it gets a few test questions, so that takes longer."
            }.trim(), Type.small, paint.muted, Modifier.padding(top = 8.dp))
            if (noChip != null) Pill("Try the AI chip again", { v.tryChip() }, fill = Fill.OUTLINE)
            Say("It answers you and asks the questions before new work. It can't stay loaded next to the one that writes code, so the two take turns.", Type.small, paint.muted, Modifier.padding(top = 8.dp))
            Pill("Delete it", { sure = true }, fill = Fill.OUTLINE)
        } else { Spacer(Modifier.height(4.dp)); VoiceState(ui) }
        old?.let { o ->
            Say("${o.name}, the one before, is still on this phone" + (if (ui.voice == ModelState.Ready) " and isn't used anymore." else " and talks until the new one is here."), Type.small, paint.muted, Modifier.padding(top = 14.dp))
            Pill("Delete the old one", { sureOld = true }, fill = Fill.OUTLINE)
        }
    }
    Thin()
    old?.let { o -> if (sureOld) Ask("Delete ${o.name}?", "This frees ${gb(o.bytes)}. " + (if (ui.voice == ModelState.Ready) "Sema keeps talking with ${v.model.name}." else "Sema's replies are written in advance until ${v.model.name} is here.") + " Your chats and projects stay.", { sureOld = false }) {
        Pill("Delete it", { sureOld = false; v.deleteOld() }, Modifier.fillMaxWidth(), Fill.SOLID, big = true)
        Pill("Not now", { sureOld = false }, Modifier.fillMaxWidth(), Fill.OUTLINE, big = true)
    } }
    if (sure) Ask("Delete ${v.model.name}?", "This frees ${gb(v.model.bytes)}. " + (old?.let { "Then Sema talks with ${it.name} again." } ?: "Sema's replies are written in advance again until you download it again."), { sure = false }) {
        Pill("Delete it", { sure = false; v.delete() }, Modifier.fillMaxWidth(), Fill.SOLID, big = true)
        Pill("Not now", { sure = false }, Modifier.fillMaxWidth(), Fill.OUTLINE, big = true)
    }
}

/** B alone, or A writes and B checks. Everything one screenshot has to tell about the test is here. */
@Composable
fun TwoVoicesPart(ui: Ui) {
    val v = ui.model.voice; val two by v.two.collectAsState(); val w by v.writerState.collectAsState(); val meter by v.meter.collectAsState()
    val a = v.writer; val b = v.model
    @Composable fun line(text: String) = Say(text, Type.small, paint.muted, Modifier.padding(top = 10.dp))
    Choice(listOf("B alone", "A writes, B checks"), if (two) 1 else 0) { v.setTwo(it == 1) }
    line("A is ${a.name}. B is ${b.name}.")
    if (!two) line("B does all the talking. It answers fastest this way.")
    else {
        line("A writes the answer. When it says something about your work or a fact, B checks it first. Your phone has room for one of them at a time, so each check takes a few seconds longer. In whole test conversations it was slower and wrong more often than B alone.")
        val lacks = listOfNotNull(a.takeIf { w != ModelState.Ready }, b.takeIf { ui.voice != ModelState.Ready })
        if (lacks.isNotEmpty()) line("Still missing: " + lacks.joinToString(" and ") { "${it.name}, ${gb(it.bytes)}" } + "." + (if (b in lacks) "" else " Until then, B answers alone.") + (if (a in lacks) " The part that writes code uses the same file, so it downloads once." else ""))
        when (val s = w) {
            ModelState.Ready -> {}
            ModelState.Missing -> Pill("Download ${a.name}", { v.downloadWriter() }, fill = Fill.OUTLINE)
            is ModelState.Downloading -> { line(s.says(a.bytes)); Pill("Stop", { v.stopWriter() }, fill = Fill.PLAIN) }
            ModelState.Checking -> line("Checking that ${a.name} arrived whole.")
            is ModelState.Broken -> { line(s.why); Pill("Try again", { v.downloadWriter() }, fill = Fill.OUTLINE) }
        }
    }
    if (meter.total > 0) line("Free memory now ${gb(meter.free)}, lowest ${gb(meter.lowest)}, of ${gb(meter.total)}. The phone is ${meter.heatSays}.")
}
