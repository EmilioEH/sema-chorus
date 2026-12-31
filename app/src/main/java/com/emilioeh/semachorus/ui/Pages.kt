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
internal fun Choice(options: List<String>, chosen: Int, onPick: (Int) -> Unit) {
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
                Say("Sema asks three questions at most, then writes a plan for you to read. Nothing gets built before you say so.", Type.small, paint.muted, Modifier.padding(top = 6.dp))
            } else {
                val gh by m.gitHubState.collectAsState()
                Say("Pick a project", Type.row)
                when (val state = gh) {
                    is GitHubState.Connected -> {
                        Say("Connected as @${state.login}.", Type.small, paint.muted, Modifier.padding(top = 4.dp, bottom = 8.dp))
                        if (state.repos.isEmpty()) Say("No repositories found for this token.", Type.small, paint.muted, Modifier.padding(vertical = 8.dp))
                        state.repos.forEach { r ->
                            val there = ui.world.projects.firstOrNull { it.repo == r.fullName }
                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) {
                                val id = there?.id ?: ui.director.connect(r.fullName, r.description.ifBlank { r.name })
                                m.open(Place.InProject(id)); if (there == null) m.showChat(true)
                            }.heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Say(r.fullName, Type.row, lines = 1)
                                    Say(r.description.ifBlank { if (r.isPrivate) "Private repository" else "Public repository" }, Type.small, paint.muted, lines = 1)
                                }
                                Say(if (there != null) "Open" else "Connect", Type.button, paint.muted)
                            }
                            Thin()
                        }
                    }
                    else -> {
                        Say("Connect GitHub in Settings to pick your real repositories, or look around in a sample below.", Type.small, paint.muted, Modifier.padding(top = 4.dp, bottom = 8.dp))
                        Pill("Connect GitHub", { m.open(Place.Options) }, Modifier.fillMaxWidth().padding(bottom = 12.dp), Fill.OUTLINE, big = true)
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
    }
}

@Composable
private fun GitHubPart(ui: Ui) {
    val m = ui.model
    val state by m.gitHubState.collectAsState()
    var open by remember { mutableStateOf(false) }
    var tokenInput by remember { mutableStateOf("") }
    var disconnecting by remember { mutableStateOf(false) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val summary = when (val s = state) {
        GitHubState.Disconnected -> "Not connected"
        GitHubState.Checking -> "Checking..."
        is GitHubState.Connected -> "@${s.login} · ${s.repos.size} repos"
        is GitHubState.Error -> "Could not connect"
    }
    Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Show more") { open = !open }.padding(vertical = 13.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Say("GitHub", Type.row); Say(summary, Type.small, paint.muted) }
            Icon(if (open) Mark.CLOSE else Mark.DOWN, if (open) "Show less" else "Show more", paint.muted, 14.dp)
        }
        if (open) {
            Spacer(Modifier.height(10.dp))
            when (val s = state) {
                is GitHubState.Connected -> {
                    Say("Your key is locked away on this phone, and no AI ever sees it. Sema only writes to branches of its own. Your main version changes when you press Keep it.", Type.small, paint.muted)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Pill("Refresh", { m.refreshGitHubRepos() }, fill = Fill.OUTLINE)
                        Pill("Disconnect", { disconnecting = true }, fill = Fill.PLAIN)
                    }
                }
                else -> {
                    Say("GitHub gives you a key for this, called a token. On the page below, pick the projects Sema may change. Under Repository permissions, set Contents and Pull requests to “Read and write”, and Actions to “Read-only”. Then paste the key here. It stays on this phone, locked, and no AI ever sees it.", Type.small, paint.muted)
                    if (s is GitHubState.Error) {
                        Say(s.message, Type.small, Brick, Modifier.padding(top = 6.dp))
                    }
                    Spacer(Modifier.height(8.dp))
                    Pill("Open GitHub token page", {
                        val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://github.com/settings/personal-access-tokens/new"))
                        runCatching { ctx.startActivity(intent) }
                    }, fill = Fill.OUTLINE)
                    Spacer(Modifier.height(8.dp))
                    BoxedField(tokenInput, { tokenInput = it }, "github_pat_...", lines = 1)
                    Spacer(Modifier.height(8.dp))
                    Pill(
                        if (s is GitHubState.Checking) "Checking..." else "Connect",
                        { val t = tokenInput; tokenInput = ""; m.connectGitHub(t) },
                        Modifier.fillMaxWidth(),
                        Fill.SOLID,
                        big = true,
                        enabled = s !is GitHubState.Checking && tokenInput.isNotBlank(),
                    )
                }
            }
        }
    }
    Thin()
    if (disconnecting) Ask("Disconnect GitHub?", "Removes the saved token from this phone. Your repositories on GitHub stay as they are.", { disconnecting = false }) {
        Pill("Disconnect", { disconnecting = false; m.disconnectGitHub() }, Modifier.fillMaxWidth(), Fill.SOLID, big = true)
        Pill("Not now", { disconnecting = false }, Modifier.fillMaxWidth(), Fill.OUTLINE, big = true)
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

            part("How Sema talks")
            TwoVoicesPart(ui)

            part("Who does a new job")
            Choice(listOf("One agent", "A team"), if (s.team) 1 else 0) { i -> d.settings { copy(team = i == 1) } }
            Say(if (s.team) "Two agents work side by side on some steps. In our test, one agent did better, so this is here to try." else "One agent does every step. In our test, it did better than a team.", Type.small, paint.muted, Modifier.padding(top = 10.dp))

            part("AI on this phone")
            CoderPart(ui)
            VoicePart(ui)
            GitHubPart(ui)

            if (ui.talks != null) {
                part("Looking things up")
                Toggle("Search the web", s.online == true) { d.settings { copy(online = it) } }
                Say("Sema searches when it doesn't know something for sure. Only search words and a sentence that Sema writes about what they're for leave your phone, never your own message or the chat. The panel behind the pearl shows them. They go to Parallel, a free search service that may keep them, to Google for questions about Android code, or to Open-Meteo for the weather, with the name of your town. The app checks both first and holds back things like phone numbers, addresses and the names of your people and projects.", Type.small, paint.muted, Modifier.padding(top = 10.dp))
            }

            part("What Sema knows about you")
            Say(if (ui.world.aboutYou.isEmpty()) "Nothing yet. Say “remember that…” in the chat, or add it here." else "Only what you asked it to remember, and your town once you've told it. It stays on this phone.", Type.small, paint.muted, Modifier.padding(bottom = 6.dp))
            ui.world.aboutYou.forEach { n ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Say(n.text, modifier = Modifier.weight(1f))
                    IconButton(Mark.CLOSE, "Forget this", { ui.model.act("Forgotten") { d.forgetAboutYou(n.id) } }, color = paint.faint)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                BoxedField(ui.model.draft("about.you"), { ui.model.type("about.you", it) }, "Something to remember", Modifier.weight(1f))
                Pill("Add", { d.noteAboutYou(ui.model.draft("about.you")); ui.model.type("about.you", "") }, Modifier.padding(start = 10.dp), enabled = ui.model.draft("about.you").isNotBlank())
            }

            part("See what happens when")
            Toggle("The phone gets too hot", t.hot) { d.trouble { copy(hot = it) } }
            Toggle("The battery is low", t.lowBattery) { d.trouble { copy(lowBattery = it) } }
            Toggle("There is no internet", t.offline) { d.trouble { copy(offline = it) } }
            Toggle("Sema gets stuck on the next step", t.stickNext) { d.trouble { copy(stickNext = it) } }
            Say("These are only here so you can see the screens.", Type.small, paint.muted, Modifier.padding(top = 10.dp))

            part("Begin again")
            Pill("Start over", { over = true }, Modifier.fillMaxWidth(), Fill.OUTLINE, big = true)
            Say("Sema Chorus ${BuildConfig.VERSION_NAME}", Type.small, paint.faint, Modifier.padding(top = 14.dp))
        }
    }
    if (over) Ask("Start over?", "All projects, apps and chats in here go away. Then you can pick the samples or an empty app.", { over = false }) {
        Pill("Start over", { over = false; ui.model.startOver() }, Modifier.fillMaxWidth(), Fill.SOLID, big = true)
        Pill("Not now", { over = false }, Modifier.fillMaxWidth(), Fill.OUTLINE, big = true)
    }
}
