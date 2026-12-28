package com.emilioeh.semachorus.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.emilioeh.semachorus.*
import com.emilioeh.semachorus.ai.SampleWorld

@Composable
private fun Choice(options: List<String>, chosen: Int, onPick: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(paint.raised).padding(3.dp)) {
        options.forEachIndexed { i, o ->
            val on = i == chosen
            Box(Modifier.weight(1f).heightIn(min = 46.dp).clip(RoundedCornerShape(11.dp)).background(if (on) paint.text else androidx.compose.ui.graphics.Color.Transparent)
                .clickable(role = Role.RadioButton) { onPick(i) }.semantics { selected = on }.padding(6.dp), contentAlignment = Alignment.Center) { Say(o, Type.button, if (on) paint.back else paint.text, lines = 1) }
        }
    }
}

@Composable
fun NewProjectPage(ui: Ui) {
    val m = ui.model
    val github = m.draft("new.from") == "github"
    Column(Modifier.fillMaxSize()) {
        Header(ui, "New project", null, pushed = true)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(20.dp).widthIn(max = 520.dp)) {
            Choice(listOf("From an idea", "From GitHub"), if (github) 1 else 0) { m.type("new.from", if (it == 1) "github" else "") }
            Spacer(Modifier.height(20.dp))
            if (!github) {
                Say("What do you want to build?", Type.row)
                Spacer(Modifier.height(8.dp))
                BoxedField(m.draft("new.idea"), { m.type("new.idea", it) }, "A pantry tracker that warns me before food goes bad", minLines = 3)
                Spacer(Modifier.height(16.dp))
                Say("Name, if you have one", Type.row)
                Spacer(Modifier.height(8.dp))
                BoxedField(m.draft("new.name"), { m.type("new.name", it) }, "Pantry", lines = 1)
                Spacer(Modifier.height(14.dp))
                Pill("Start", {
                    val id = ui.director.newProject(m.draft("new.name"), m.draft("new.idea"))
                    listOf("new.name", "new.idea").forEach { m.type(it, "") }
                    m.open(Place.InProject(id)); m.showChat(true)
                }, Modifier.fillMaxWidth(), Fill.SOLID, big = true, enabled = m.draft("new.idea").isNotBlank())
                Say("Sema asks one question, then writes a plan for you to read. Nothing gets built before you say so.", Type.small, paint.muted, Modifier.padding(top = 6.dp))
            } else {
                Say("Pick a project", Type.row)
                Say("A sample list. Your own GitHub gets connected in the real version.", Type.small, paint.muted, Modifier.padding(top = 4.dp, bottom = 8.dp))
                SampleWorld.repos.forEach { (name, about) ->
                    val there = ui.world.projects.firstOrNull { it.repo == name }
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) {
                        val id = there?.id ?: ui.director.connect(name, about)
                        m.open(Place.InProject(id)); if (there == null) m.showChat(true)
                    }.heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Say(name, Type.row); Say(about, Type.small, paint.muted) }
                        Say(if (there != null) "Open" else "Connect", Type.button, paint.muted)
                    }
                    Thin()
                }
            }
        }
    }
}

@Composable
private fun More(title: String, now: String, text: String) {
    var open by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Show more") { open = !open }.padding(vertical = 13.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Say(title, Type.row); Say(now, Type.small, paint.muted) }
            Icon(if (open) Mark.CLOSE else Mark.DOWN, if (open) "Show less" else "Show more", paint.muted, 14.dp)
        }
        if (open) Say(text, Type.small, paint.muted, Modifier.padding(top = 8.dp))
    }
    Thin()
}

@Composable
private fun Toggle(title: String, on: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(role = Role.Switch) { change(!on) }.semantics { toggleableState = if (on) androidx.compose.ui.state.ToggleableState.On else androidx.compose.ui.state.ToggleableState.Off }.heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        Say(title, modifier = Modifier.weight(1f))
        Box(Modifier.size(44.dp, 26.dp).clip(CircleShape).background(if (on) paint.text else paint.raised).border(1.dp, if (on) paint.text else paint.edge, CircleShape).padding(4.dp), contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart) {
            Box(Modifier.size(18.dp).clip(CircleShape).background(if (on) paint.back else paint.muted))
        }
    }
    Thin()
}

@Composable
fun OptionsPage(ui: Ui) {
    val s = ui.world.settings; val t = ui.world.trouble; val d = ui.director
    var over by remember { mutableStateOf(false) }
    @Composable fun part(name: String) = Heading(name, Modifier.padding(top = 26.dp, bottom = 8.dp))
    Column(Modifier.fillMaxSize()) {
        Header(ui, "Settings", null, pushed = true)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 30.dp).widthIn(max = 520.dp)) {
            part("Look")
            Choice(Shade.entries.map { it.label }, s.theme.ordinal) { i -> d.settings { copy(theme = Shade.entries[i]) } }

            part("Who does a new job")
            Choice(listOf("One agent", "A team"), if (s.team) 1 else 0) { i -> d.settings { copy(team = i == 1) } }
            Say(if (s.team) "Two agents work side by side on some steps. In our test, one agent did better, so this is here to try." else "One agent does every step. In our test, it did better than a team.", Type.small, paint.muted, Modifier.padding(top = 10.dp))

            part("AI on this phone")
            More("Writes the code", "Not connected yet", "Qwen3.5 9B and Ornith 1.5 9B both ran well on your Fold. One gets picked after the tests.")
            More("Talks with you", "Not connected yet", "LFM3 1.7B and Gemma 4 E2B both fit. They can't stay loaded next to the one that writes code, so the two take turns. That's why an answer sometimes waits for a step to end.")
            More("GitHub", "Not connected", "The real version signs in once and saves your work there. This one never goes online.")

            part("See what happens when")
            Toggle("The phone gets too hot", t.hot) { d.trouble { copy(hot = it) } }
            Toggle("The battery is low", t.lowBattery) { d.trouble { copy(lowBattery = it) } }
            Toggle("There is no internet", t.offline) { d.trouble { copy(offline = it) } }
            Toggle("Sema gets stuck on the next step", t.stickNext) { d.trouble { copy(stickNext = it) } }
            Say("These are only here so you can see the screens.", Type.small, paint.muted, Modifier.padding(top = 10.dp))

            part("Sample data")
            Pill("Start over", { over = true }, Modifier.fillMaxWidth(), Fill.OUTLINE, big = true)
            Say("Sema Chorus ${BuildConfig.VERSION_NAME}", Type.small, paint.faint, Modifier.padding(top = 14.dp))
        }
    }
    if (over) Ask("Start over?", "Everything you did in this version goes away. Then you can pick the samples or an empty app.", { over = false }) {
        Pill("Start over", { over = false; ui.model.startOver() }, Modifier.fillMaxWidth(), Fill.SOLID, big = true)
        Pill("Not now", { over = false }, Modifier.fillMaxWidth(), Fill.OUTLINE, big = true)
    }
}
