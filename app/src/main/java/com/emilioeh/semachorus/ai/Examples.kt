package com.emilioeh.semachorus.ai

/**
 * One short app.js that works, for the kind of app that is asked for. Rules in words weren't enough: on December 31, 2026
 * the coder got a tea timer wrong eight times in a row. With an example it was right at once, and half as long.
 * They are about other things than the usual requests, so that nothing gets copied that doesn't belong.
 * Each one was used by hand in a real Chrome with its [Example.html] that night.
 */
object Examples {
    class Example(val kind: Regex, val about: String, val html: String, val js: String)

    private const val ROW = "const button = (words, tap) => { const b = document.createElement(\"button\"); b.textContent = words; b.onclick = tap; return b; };\nconst text = (className, words) => { const s = document.createElement(\"span\"); s.className = className; s.textContent = words; return s; };\n"
    private const val ID = "const at = id => document.getElementById(id);\n"

    val all = listOf(
        Example(Regex("\\b(timers?|count ?down|how long .{0,30}(needs?|takes?|left|until|still)|steep\\w*|remind me in)\\b", RegexOption.IGNORE_CASE), "a pasta timer",
            "<button id=\"spaghetti-btn\">Spaghetti, 9 min</button>\n<div id=\"list\"></div>",
            ID + ROW + """function draw() {
  at("list").innerHTML = "";
  kit.timers().forEach(t => {
    const row = document.createElement("div"); row.className = "row";
    row.append(text("name", t.name), text("time", t.left > 0 ? kit.clock(t.left) : "Done"), button(t.left > 0 ? "Stop" : "OK", () => { kit.stopTimer(t.name); draw(); }));
    at("list").append(row);
  });
}
at("spaghetti-btn").onclick = () => { kit.startTimer("Spaghetti", 9); draw(); };
kit.everySecond(draw);"""),
        Example(Regex("\\b(by|per) (person|people|room|shop|friend|trip|client)\\b|\\b(for|each|every|which|whose) (people|persons?|friends?|family|kids?|child|members?|rooms?|shops?|stores?|trips?|clients?|guests?)\\b", RegexOption.IGNORE_CASE), "repairs for every room",
            "<div id=\"rooms-view\"><input id=\"room-box\" type=\"text\" placeholder=\"Room\"><button id=\"add-room\">Add</button><div id=\"rooms\"></div></div>\n<div id=\"room-view\"><button id=\"back\">Back</button><h2 id=\"room-name\"></h2><input id=\"repair-box\" type=\"text\" placeholder=\"Repair\"><button id=\"add-repair\">Add</button><div id=\"repairs\"></div></div>",
            ID + ROW + """let rooms = kit.load("rooms", []);
let openId = null;
const keep = () => { kit.save("rooms", rooms); draw(); };
function draw() {
  const open = rooms.find(r => r.id === openId);
  at("rooms-view").style.display = open ? "none" : "block";
  at("room-view").style.display = open ? "block" : "none";
  at("rooms").innerHTML = ""; at("repairs").innerHTML = "";
  if (!open) rooms.forEach(r => {
    const row = document.createElement("div"); row.className = "row";
    row.append(button(r.name + " (" + r.repairs.length + ")", () => { openId = r.id; draw(); }), button("Delete", () => { rooms = rooms.filter(x => x.id !== r.id); keep(); }));
    at("rooms").append(row);
  });
  else {
    at("room-name").textContent = open.name;
    open.repairs.forEach(p => {
      const row = document.createElement("div"); row.className = "row";
      row.append(text("name", p.name), button("Delete", () => { open.repairs = open.repairs.filter(x => x.id !== p.id); keep(); }));
      at("repairs").append(row);
    });
  }
}
at("add-room").onclick = () => { const name = at("room-box").value.trim(); if (!name) return; rooms.push({ id: kit.newId(), name, repairs: [] }); at("room-box").value = ""; keep(); };
at("add-repair").onclick = () => { const name = at("repair-box").value.trim(); if (!name) return; rooms.find(r => r.id === openId).repairs.push({ id: kit.newId(), name }); at("repair-box").value = ""; keep(); };
at("back").onclick = () => { openId = null; draw(); };
draw();"""),
        Example(Regex("\\b(water(ed|ing|s)? .{0,30}(plants?|garden|flowers)|plants? .{0,40}water\\w*|chores?|clean(ed|ing) schedule|every (few|couple of|other|\\d+|two|three) (days?|weeks?|months?)|overdue|due again|last time i (did|changed|cleaned|watered|fed)|feed(ing)? .{0,20}(fish|cat|dog|starter))\\b", RegexOption.IGNORE_CASE), "filters that need cleaning again after some days",
            "<input id=\"name-box\" type=\"text\" placeholder=\"Filter\"><label>Every <input id=\"every-box\" type=\"number\" value=\"7\"> days</label><button id=\"add\">Add</button><div id=\"list\"></div>",
            ID + ROW + """let filters = kit.load("filters", []);
const keep = () => { kit.save("filters", filters); draw(); };
const dueDay = f => f.last ? kit.addDays(f.last, f.every) : kit.today();
function draw() {
  at("list").innerHTML = "";
  [...filters].sort((a, b) => kit.daysBetween(dueDay(b), dueDay(a))).forEach(f => {
    const row = document.createElement("div"); row.className = "row";
    row.append(text("name", f.name), text("due", kit.due(dueDay(f))), button("Cleaned", () => { f.last = kit.today(); keep(); }), button("Delete", () => { filters = filters.filter(x => x.id !== f.id); keep(); }));
    at("list").append(row);
  });
}
at("add").onclick = () => { const name = at("name-box").value.trim(); const every = Number(at("every-box").value); if (!name || !(every > 0)) return; filters.push({ id: kit.newId(), name, every, last: null }); at("name-box").value = ""; keep(); };
draw();"""),
        Example(Regex("\\b(how (old|long ago|long has|long have)|when i (put|bought|got|opened|made|started|last)|old(est)?|expir\\w*|go(es|ne)? bad|freezer|fridge|pantry|leftovers?)\\b", RegexOption.IGNORE_CASE), "paint cans and how old they are",
            "<input id=\"name-box\" type=\"text\" placeholder=\"Paint\"><input id=\"day-box\" type=\"date\"><button id=\"add\">Add</button><div id=\"list\"></div>",
            ID + ROW + """let cans = kit.load("cans", []);
const keep = () => { kit.save("cans", cans); draw(); };
const age = day => { const n = kit.daysBetween(day, kit.today()); return n === 1 ? "1 day" : n + " days"; };
function draw() {
  at("list").innerHTML = "";
  [...cans].sort((a, b) => kit.daysBetween(b.day, a.day)).forEach(c => {
    const row = document.createElement("div"); row.className = "row";
    row.append(text("name", c.name), text("age", age(c.day)), button("Delete", () => { cans = cans.filter(x => x.id !== c.id); keep(); }));
    at("list").append(row);
  });
}
at("add").onclick = () => { const name = at("name-box").value.trim(); if (!name) return; cans.push({ id: kit.newId(), name, day: at("day-box").value || kit.today() }); at("name-box").value = ""; at("day-box").value = kit.today(); keep(); };
at("day-box").value = kit.today();
draw();"""),
        Example(Regex("\\b(count(er|ing)?|sets|tally|how (many|much))\\b.{0,80}\\b(today|days?|daily|every ?day|week)\\b|\\b(today|days?|daily|every ?day|week)\\b.{0,80}\\b(count(er|ing)?|sets|tally|how (many|much))\\b", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "pages read every day",
            "<div id=\"total\"></div><input id=\"pages-box\" type=\"number\" placeholder=\"Pages\"><button id=\"add\">Add</button><div id=\"list\"></div>",
            ID + ROW + """let reads = kit.load("reads", []);
const keep = () => { kit.save("reads", reads); draw(); };
const total = day => reads.filter(r => r.day === day).reduce((sum, r) => sum + r.pages, 0);
function draw() {
  at("total").textContent = total(kit.today());
  at("list").innerHTML = "";
  reads.filter(r => r.day === kit.today()).forEach(r => {
    const row = document.createElement("div"); row.className = "row";
    row.append(text("name", r.pages), button("Delete", () => { reads = reads.filter(x => x.id !== r.id); keep(); }));
    at("list").append(row);
  });
}
at("add").onclick = () => { const pages = Number(at("pages-box").value); if (!(pages > 0)) return; reads.push({ id: kit.newId(), day: kit.today(), pages }); at("pages-box").value = ""; keep(); };
draw();"""),
        Example(Regex("\\b(lists?|check(ing|ed|s)? .{0,25}\\boff|notes?|ideas?|items?|collect\\w*|remember|entries|keep track)\\b", RegexOption.IGNORE_CASE), "a list of birds",
            "<input id=\"name-box\" type=\"text\" placeholder=\"Bird\"><button id=\"add\">Add</button><div id=\"list\"></div>",
            ID + ROW + """let birds = kit.load("birds", []);
const keep = () => { kit.save("birds", birds); draw(); };
function draw() {
  at("list").innerHTML = "";
  birds.forEach(b => {
    const row = document.createElement("div"); row.className = "row";
    row.append(text("name", b.name), button("Delete", () => { birds = birds.filter(x => x.id !== b.id); keep(); }));
    at("list").append(row);
  });
}
at("add").onclick = () => { const name = at("name-box").value.trim(); if (!name) return; birds.push({ id: kit.newId(), name }); at("name-box").value = ""; keep(); };
draw();"""),
    )

    fun of(words: String) = all.firstOrNull { it.kind.containsMatchIn(words) }
    /** What the coder reads before it writes the first draft. */
    fun tell(words: String) = of(words)?.let { "An app.js that works, for another app (${it.about}). Build yours the same way, with your own names, ids and words, and take over nothing that this request doesn't need:\n${it.js}" }
}
