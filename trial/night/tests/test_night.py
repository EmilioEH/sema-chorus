"""Checks the parts of the night shift that are plain code. Run: cd trial && python3 -m unittest night.tests.test_night"""
import json
import pathlib
import tempfile
import time
import types
import unittest
import unittest.mock
from unittest import mock

from sema_trial import checks
from sema_trial.workspace import Workspace

from .. import app, atlas, coder, kt, model, tour
from ..repo import Project

SCREEN = '''package a.b.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** The little map. Tap to move. */
@Composable
fun MiniMap(modifier: Modifier = Modifier) {
    val label = "a } b ${if (true) "{" else "x"}"
    Box(modifier) {
        // a stray } in a comment
        Text(label)
    }
}

object Icons {
    val Fold = icon("Fold") { line() }
    val Map = icon("Map") { line() }
}
'''
MODEL = '''package a.b.model

/** One thing. */
data class Item(
    val id: String,
    val w: Float = 0f,
) {
    fun wider(by: Float) = copy(w = w + by)
}
'''


def project():
    d = pathlib.Path(tempfile.mkdtemp())
    for name, text in (("app/src/main/java/a/b/ui/MiniMap.kt", SCREEN), ("app/src/main/java/a/b/model/Item.kt", MODEL)):
        (d / name).parent.mkdir(parents=True, exist_ok=True)
        (d / name).write_text(text)
    return Workspace(d, d)


class Reading(unittest.TestCase):
    def test_brackets_in_text_and_comments_do_not_count(self):
        self.assertIsNone(kt.bracket_problem(SCREEN))
        self.assertIn("never closed", kt.bracket_problem(SCREEN + "fun x() {"))

    def test_declarations(self):
        got = {d["name"]: d for d in kt.declarations(SCREEN)}
        self.assertEqual(got["MiniMap"]["doc"], "The little map.")
        self.assertEqual((got["MiniMap"]["start"], got["MiniMap"]["end"]), (7, 15))
        self.assertEqual(got["Fold"]["in"], "Icons")
        self.assertEqual({d["name"]: d["end"] for d in kt.declarations(MODEL)}["Item"], 9)

    def test_double_and_stray_imports(self):
        text, gone = kt.tidy_imports(SCREEN.replace("object Icons", "import a.b.C\nobject Icons") + "import androidx.compose.ui.Modifier\n")
        self.assertEqual(gone, 1)
        self.assertLess(text.index("import a.b.C"), text.index("fun MiniMap"))


class Editing(unittest.TestCase):
    def setUp(self):
        self.ws = project()
        self.p = Project(self.ws)
        self.f = "app/src/main/java/a/b/ui/MiniMap.kt"

    def test_adds_imports_for_new_names(self):
        ok, told = self.p.edit(self.f, "        Text(label)\n", "        var open by remember { mutableStateOf(true) }\n        Text(label, Modifier.padding(4.dp).clickable { open = !open })\n        Item(\"a\")\n")
        self.assertTrue(ok, told)
        text = self.ws.read(self.f)
        for name in ("runtime.remember", "runtime.mutableStateOf", "runtime.getValue", "runtime.setValue", "layout.padding", "unit.dp", "foundation.clickable", "a.b.model.Item"):
            self.assertIn(name, text)
        self.assertIsNone(kt.bracket_problem(text))

    def test_refuses_an_edit_that_breaks_the_file(self):
        ok, told = self.p.edit(self.f, "    Box(modifier) {", "    Box(modifier) { foo(")
        self.assertFalse(ok)
        self.assertIn("would not compile", told)
        self.assertEqual(self.ws.read(self.f), SCREEN)

    def test_forgives_lost_spaces(self):
        ok, _ = self.p.edit(self.f, "Box(modifier) {\n    // a stray } in a comment", "Box(modifier) {\n    // new")
        self.assertTrue(ok)
        self.assertIn("    Box(modifier) {\n        // new\n        Text(label)", self.ws.read(self.f))

    def test_shows_the_closest_lines(self):
        ok, told = self.p.edit(self.f, "    Box(modifier, x) {\n        Text(labels)", "y")
        self.assertFalse(ok)
        self.assertIn("Box(modifier) {", told)

    def test_explains_a_missing_icon(self):
        told = self.p.explain(f"e: {self.f}:18:5 Unresolved reference 'Folded'.")
        self.assertNotIn("has no", told)
        self.ws._put(self.f, SCREEN.replace("Text(label)", "Icon(Icons.Folded)"))
        self.assertIn("Icons has no Folded. It has: Fold, Map", self.p.explain(f"e: {self.f}:13:20 Unresolved reference 'Folded'."))


class OneLine(unittest.TestCase):
    def test_a_place_may_be_a_single_line(self):
        from night import jobs, planned
        self.assertEqual(planned._spans("52-55, 108"), [(52, 55), (108, 108)])
        job = lambda lines: {"wish": "x", "steps": [{"goal": "g", "file": "f", "lines": lines}], "tests": [{"name": "t", "do": []}]}
        said = lambda lines: [p for p in jobs.problems(job(lines)) if "lines" in p]
        self.assertEqual([said("673"), said("52-55, 108"), said("120-148")], [[], [], []])
        self.assertTrue(said("around 673"))


class Unfolded(unittest.TestCase):
    def test_a_box_is_looked_for_from_the_first_look_of_the_same_size(self):
        from unittest import mock
        from night import jobs
        shots = [{"width": 416}, {"width": 711, "n": 1}, {"width": 711, "n": 2}]
        with mock.patch.object(jobs.app, "drawn_changes", side_effect=lambda a, b: ["a box is drawn around s1 and p1 together"] if a["width"] == b["width"] else []):
            self.assertEqual(jobs._boxes(shots), ["s1 and p1 together"])


class Cut(unittest.TestCase):
    def test_old_words_that_the_old_app_does_not_show_there_are_no_fault(self):
        import pathlib, tempfile
        from night import jobs
        with tempfile.TemporaryDirectory() as d:
            f = pathlib.Path(d) / "app/src/main/A.kt"; f.parent.mkdir(parents=True); f.write_text('Text("A long hint")')
            at = lambda text, w: [{"screen": [{"text": text, "w": w}]}]
            self.assertTrue(jobs._always("A long hint", at("A long hint", 300), at("Other", 9), d))
            self.assertTrue(jobs._always("A long hint", at("A long hint", 300), at("A long hint", 280), d))
            self.assertFalse(jobs._always("A long hint", at("A long hint", 200), at("A long hint", 280), d))
            self.assertFalse(jobs._always("A new hint", at("A new hint", 200), at("Other", 9), d))


class PlainSentences(unittest.TestCase):
    BOARD = "fun Board(a: Int, modifier: Modifier = Modifier) {\n    val density = 1\n    when (how) {\n        Start.Tap -> editor.tap(start.x, start.y)\n        else -> Unit\n    }\n    Plus { nudge(prop.step) }\n    Minus { nudge(-prop.step) }\n}\n\nfun Other() {\n    val density = 2\n}\n"

    def do(self, *said):
        from night import written
        text = self.BOARD
        for s in said:
            text, left = written.do(text, 1, s)
            self.assertEqual(left, "", s)
        return text

    def test_code_without_ticks_is_written_by_code(self):
        t = self.do("In the function line of Board, add a last parameter onTap: (Float, Float) -> Unit = { _, _ -> } after modifier.",
                    "In the lines below it, next to val density, add val latest by rememberUpdatedState(onTap), because the block keeps old values.",
                    "In the when branch Start.Tap, first call latest(start.x, start.y) and then editor.tap(start.x, start.y) as now.",
                    "In the Plus button, call nudge(1f) instead of nudge(prop.step).")
        self.assertIn("modifier: Modifier = Modifier, onTap: (Float, Float) -> Unit = { _, _ -> }) {\n    val density = 1\n    val latest by rememberUpdatedState(onTap)\n", t)
        self.assertIn("        Start.Tap -> {\n            latest(start.x, start.y)\n            editor.tap(start.x, start.y)\n        }\n", t)
        self.assertIn("Plus { nudge(1f) }\n    Minus { nudge(-prop.step) }", t)

    def test_what_stands_there_twice_is_left_to_the_model(self):
        from night import written
        self.assertEqual(written.do("a(x)\na(x)\n", 1, "Call b(x) instead of a(x).")[1], "Call b(x) instead of a(x).")

    def test_a_function_keeps_its_first_line_and_without_is_checked(self):
        from night import planned
        was = "    fun nudge(by: Float) {\n        val v = (round(start / prop.step) * prop.step + by)\n    }"
        now = was.replace("by: Float", "by: Int").replace("val v", "val w")
        mine = "1. In nudge, work out w without prop.step: start plus by.\nGood to know:\n2. The return for a missing value stays."
        self.assertIn("fun nudge(by: Float) {", planned.same_head(was, now, mine))
        self.assertEqual(planned.forbidden(mine.split("\n")[0], now, was), ["prop.step"])
        self.assertEqual(planned.same_head(was, now, "Give nudge a parameter by of type Int."), now)

    def test_what_stands_at_another_place_is_not_built_again(self):
        from night import planned
        was = "fun nudge() {\n    a()\n}"
        now = was + "\nif (x) {\n    StepTap(Minus, \"Less corners\") { nudge() }\n}"
        self.assertEqual(planned.built_again(was, now, "StepTap(Minus, \"Less corners\", enabled = y) { nudge() }"), was)
        self.assertEqual(planned.built_again(was, now, "Other(\"Less corners\")"), now)

    def test_the_end_of_a_new_function_is_its_own(self):
        from night import planned
        code = "fun tapped() {\n    if (a) {\n        close()\n        open = false\n    }\n}\nBackHandler(b)"
        self.assertEqual(planned.bare(code, ["        open = false", "    }", "}"], [""], "BackHandler(b)"), code)
        self.assertEqual(planned.bare("val a = 1\nval b = 2\nval c = 3", ["val a = 1", "val b = 2"], [""], "val d = 4"), "val c = 3")

    def test_new_lines_may_follow_the_whole_place(self):
        import types
        from night import planned
        t = types.SimpleNamespace(ws=types.SimpleNamespace(read=lambda f: "a()\n    Back(x)\n    Back(y)\n\n    b()"))
        said = "Right after the two Back lines, add a local function fun tapped(). It doesn't change what is picked, and the Back lines stay."
        new = planned.only_new(t, {"file": "f", "lines": "2-3"}, planned.points(said), 2, 3)
        self.assertEqual((new["lines"], new["dent"]), ("4-4", "    "))

    def test_slips_and_only_the_function_that_was_asked_for(self):
        from night import planned
        code = "fun tapped(x: Float) {\n    when {\n        a -> return\n        else {\n            close()\n        }\n    }\n}\nModifier.clickable { tapped(1f) }"
        fine = planned.slips(code)
        self.assertIn("else -> {", fine); self.assertNotIn("clickable", fine)
        self.assertEqual(planned.slips("Row(\n    Modifier.size(3.dp)\n)"), "Row(\n    Modifier.size(3.dp)\n)")
        self.assertEqual(planned.only_made("fun tapped(x: Float) {\n    close()\n}\nBox(y) {\n}", "Add a local function fun tapped(x: Float)."), "fun tapped(x: Float) {\n    close()\n}")

    def test_a_place_that_is_one_function_gets_only_that_function(self):
        from night import planned
        was = "    fun nudge(by: Float) {\n        a()\n    }"
        now = "    fun nudge(by: Float) {\n        b()\n    }"
        self.assertEqual(planned.own_function(was, now + "\n    Row(x) {\n        c()\n    }\n}"), now)
        self.assertIsNone(planned.own_function(was, "    Row(x) {\n    }"))
        self.assertEqual(planned.own_function("    a()\n    b()", "    c()"), "    c()")
        both = now + "\n    fun helper() {\n    }"
        self.assertEqual(planned.own_function(was, both, ["helper"]), both)

    def test_a_name_outside_of_everything_needs_nothing_in_front(self):
        import types
        from night import planned
        files = {"ui/A.kt": "val t = a + StyleRail.STOP\nval u = Icons.Stop", "ui/B.kt": "internal const val STOP = 1\nfun StyleRail() {\n}"}
        put = []
        t = types.SimpleNamespace(ws=types.SimpleNamespace(read=files.get), repo=types.SimpleNamespace(kotlin=lambda m: list(files)), put=lambda f, e: (put.extend(e) or True, "ok"))
        self.assertTrue(planned.own_place(t, {"file": "ui/A.kt"}, "e: ui/A.kt:1:5 Unresolved reference 'STOP'.", []))
        self.assertEqual(put, [(1, 1, "val t = a + STOP")])
        self.assertFalse(planned.own_place(t, {"file": "ui/A.kt"}, "e: ui/A.kt:2:5 Unresolved reference 'Stop'.", []))

    def test_work_out_is_something_to_do_and_leave_alone_is_not(self):
        from night import planned
        self.assertFalse(planned.idle("1. In nudge, work out v from the number, then the same coerceIn as now."))
        self.assertTrue(planned.idle("5. Leave the class and all the places that make one alone."))
        self.assertFalse(planned.idle("5. Leave out the second row."))


class Commas(unittest.TestCase):
    def test_a_comma_too_much_at_the_end_does_not_stop_an_edit(self):
        t = coder.Try({"request": "x"}, project(), None, [])
        self.assertIn("Saved", t.do("Edit", {"file_path": "MiniMap.kt", "old_string": "        Text(label),", "new_string": "        Text(label + 2),"}))
        self.assertIn("+        Text(label + 2)\n", t.change())


    def test_a_missing_space_does_not_stop_an_edit(self):
        t = coder.Try({"request": "x"}, project(), None, [])
        self.assertIn("Saved", t.do("Edit", {"file_path": "MiniMap.kt", "old_string": "        Text( label)", "new_string": "        Text(label + 2)"}))


class Telling(unittest.TestCase):
    def test_only_changes_are_told(self):
        n = {"kind": "button", "text": "", "desc": "Hide map", "value": "", "x": 1, "y": 2, "w": 48, "h": 48}
        board = {"camera": {"centerX": 0, "centerY": 0, "zoom": 2}, "items": [{"id": "t", "kind": "Text", "x": 10, "y": 0, "w": 50, "h": 10, "text": "hi"}]}
        a = {"ok": True, "note": "Open.", "width": 400, "height": 600, "screen": [n], "saved": {"boards/1/board.json": json.dumps(board)}}
        board2 = json.loads(json.dumps(board))
        board2["items"][0]["w"] = 80
        b = {**a, "note": "", "screen": [{**n, "desc": "Map"}], "saved": {"boards/1/board.json": json.dumps(board2), "p.xml": '<map><boolean name="folded" value="true" /></map>'}}
        told = app.tell([{"do": "tap", "target": "Hide map"}], [a, b])
        self.assertIn('Text t "hi" at 220,300 (100x20)', told)
        self.assertIn('+ [button] "Map"', told)
        self.assertIn("items[t].w: 50 -> 80", told)
        self.assertIn('folded = "true" (new)', told)


class Seeing(unittest.TestCase):
    def test_the_phone_goes_on_where_it_was(self):
        def shot(word, ok=True):
            return {"ok": ok, "note": "Open." if word == "a" else "" if ok else "nothing is called z", "width": 9, "height": 9, "saved": {},
                    "screen": [{"kind": "button", "text": word, "desc": "", "value": "", "x": 1, "y": 1, "w": 2, "h": 2}]}
        asked = []

        def play(work, scripts):
            asked.append([s["target"] for s in scripts[0]])
            return [[shot("a")] + [shot(s["target"], s["target"] != "z") for s in scripts[0]]], None
        with mock.patch.object(app, "play", play):
            p = app.Phone("w")
            self.assertIn('"a" at 2,2', p.use([{"do": "tap", "target": "b"}])[0])
            told = p.use([{"do": "tap", "target": "c"}, {"do": "tap", "target": "z"}])[0]
            self.assertIn("Going on", told)
            self.assertIn('Step 1: tap (target="c")', told)
            self.assertIn("FAILED", told)
            self.assertNotIn('target="b"', told)
            p.use([{"do": "tap", "target": "d"}])
            told = p.use([{"do": "tap", "target": "e"}], version="new code")[0]
            self.assertIn("your last change", told)
        self.assertEqual(asked, [["b"], ["b", "c", "z"], ["b", "c", "d"], ["e"]])

    def test_an_outline_is_seen(self):
        import base64
        import zlib
        w, h = 100, 60
        a = bytearray(b"\xff" * (w * h * 3))
        b = bytearray(a)
        for px in range(20, 60):
            for py in range(10, 40):
                if px in (20, 59) or py in (10, 39):
                    b[(py * w + px) * 3:(py * w + px) * 3 + 3] = bytes((130, 90, 230))
        pack = lambda x: {"width": w, "height": h, "screen": [], "picture": base64.b64encode(zlib.compress(bytes(x))).decode()}
        self.assertEqual(app.drawn_changes(pack(a), pack(b)), ["an outline from 20,10 to 59,39, now purple #825ae6, upright lines at x 20, 59, flat lines at y 10, 39"])


class Fake:
    """Plays a fixed list of replies."""
    def __init__(self, replies):
        self.replies = list(replies)

    def chat(self, messages, **kw):
        self.seen = messages
        name, args = self.replies.pop(0)
        return {"content": "", "thoughts": "hm", "tool_calls": [model._call(name, args)], "finish": "tool_calls", "used": 100}


class Trying(unittest.TestCase):
    def test_a_try_must_use_the_app_after_its_last_change(self):
        ws, log = project(), []
        f = "MiniMap.kt"
        fake = Fake([("Finish", {"summary": "x"}), ("Read", {"file_path": f, "name": "MiniMap"}), ("Edit", {"file_path": f, "old_string": "        Text(label)", "new_string": "        Text(label + 1)"}),
                     ("Finish", {"summary": "done"}), ("UseApp", {"steps": "[{\"do\": \"look\"}]"}), ("Finish", {"summary": "done"})])
        t = coder.Try({"request": "r", "kind": "android"}, ws, fake, log)
        shot = {"ok": True, "note": "Open.", "width": 400, "height": 600, "screen": [], "saved": {}}
        with mock.patch.object(checks, "visible", return_value=(True, "It compiles.")), mock.patch.object(app, "play", return_value=([[shot, shot]], None)):
            self.assertEqual(t.run(), "finished")
        told = [l["told"] for l in log]
        self.assertIn("Nothing is changed yet", told[0])
        self.assertIn("haven't used the app", told[3] if len(told) > 3 else "")
        self.assertEqual(t.summary, "done")

    def test_a_restart_keeps_the_code_the_note_names(self):
        t = coder.Try({"request": "x"}, project(), None, [])
        got = t.shown("PLACES\n- `ui/MiniMap.kt`: `MiniMap`\nmodel/Item.kt: lines 4-6\nPLAN\nfold it")
        self.assertIn("fun MiniMap(", got)
        self.assertIn("lines 1 to 10", got)
        self.assertNotIn("object Icons", got)
        t.do("Read", {"file_path": "Item.kt", "name": "wider"})
        self.assertIn("fun wider", t.shown("no places here"))

    def test_after_enough_looking_it_can_only_answer_with_an_edit(self):
        t = coder.Try({"request": "x"}, project(), None, [])
        t.stats["restarts"] = 1
        self.assertFalse(t.brooding())
        t.idle = 4
        self.assertTrue(t.brooding())
        edit = {"goal": "g", "file_path": "MiniMap.kt", "old_string": "        Text(label)", "new_string": "        Text(label + 1)"}
        t.llm = mock.Mock(chat=lambda *a, **k: {"content": json.dumps(edit), "thoughts": "", "tool_calls": [], "finish": "stop", "used": 1})
        call = t.act([], [])["tool_calls"][0]["function"]
        self.assertEqual(call["name"], "Edit")
        t.do("Edit", json.loads(call["arguments"]))
        self.assertIn("label + 1", t.change())

    def test_a_line_the_check_named_is_not_forgotten(self):
        t = coder.Try({"request": "x"}, project(), None, [])
        edit = lambda a, b: t.do("Edit", {"file_path": "MiniMap.kt", "old_string": a, "new_string": b})
        edit("        Text(label)", "        Text(label, Modifier.fillMaxWidth())\n        Text(label, Modifier.fillMaxSize())")
        t.named = [b.split(": ", 1)[1] for b in t.stretched()]
        self.assertEqual(len(t.named), 2)
        edit("Text(label, Modifier.fillMaxSize())", "Text(label)")
        self.assertIn("fillMaxWidth", t.nudge("Edit"))
        self.assertTrue(t.brooding())
        edit("Text(label, Modifier.fillMaxWidth())", "Text(label)")
        t.no_fill = 1
        self.assertIn("Not saved", edit("        Text(label)", "        Text(label, Modifier.fillMaxSize())"))
        t.edited = True
        with mock.patch.object(t, "do", return_value="It compiles."):
            self.assertIn("It compiles", t.nudge("Edit"))
        self.assertEqual(t.nudge("Edit"), "")

    def test_reading_on_after_a_whole_edit_checks_the_app(self):
        t = coder.Try({"request": "x"}, project(), None, [], old="old")
        t.do("Edit", {"file_path": "MiniMap.kt", "old_string": "        Text(label)", "new_string": "        Text(label + 1)"})
        self.assertEqual(t.nudge("Edit"), "")
        with mock.patch.object(t, "t_check", return_value="What he would notice: nothing") as check:
            self.assertIn("Saved", t.nudge("Read"))
            self.assertIn("What he would notice", t.nudge("Read"))
            self.assertEqual(check.call_count, 1)

    def test_calls_written_as_text(self):
        got = model.stray_calls('<tool_call>\n<function=Grep>\n<parameter=pattern>\nMini\n</parameter>\n</function>\n</tool_call>', ["Grep"])
        self.assertEqual(json.loads(got[0]["function"]["arguments"]), {"pattern": "Mini"})


class Touring(unittest.TestCase):
    def test_only_what_differs_is_told(self):
        from .. import tour

        def shot(words, ok=True, saved="1"):
            return {"ok": ok, "note": "" if ok else "nothing is called that", "width": 9, "height": 9, "saved": {"b.json": json.dumps({"v": saved})},
                    "screen": [{"kind": "button", "text": w, "desc": "", "value": "", "disabled": False, "x": 1, "y": 9 * i, "w": 2, "h": 2} for i, w in enumerate(words)]}

        def play(work, scripts, timeout=0):
            out = []
            for steps in scripts:
                shots, folded = [shot(["Map", "Fold map"] if work == "new" else ["Map"])], False
                for s in steps:
                    here = [n["text"] for n in shots[-1]["screen"]]
                    if s["do"] == "tap" and s["target"] not in here + ["Sample Board"]:
                        shots.append(shot(here, ok=False))
                        break
                    folded = folded or s.get("target") == "Fold map"
                    shots.append(shot(["Show map"] if folded else here, saved="2" if folded else "1"))
                out.append(shots)
            return out, None
        with mock.patch.object(app, "play", play):
            t = tour.run("new", "old")
            told = tour.words(t)
            same = tour.words(tour.run("old", "old"))
        self.assertNotIn('[button] "Fold map"', told)
        self.assertIn('there is no "Fold map"', told)
        self.assertRegex(told, r'tap \(target="Fold map"\): .*\n(.*\n)*.*closing the app and opening this board again: it stays like that, so it was remembered\n(.*\n)*.*tap \(target="Show map"\)')
        self.assertNotIn('. tap (target="Map")', told)
        self.assertIn("exactly the same", same)


    def test_the_two_sides_tell_only_what_parts_them(self):
        from types import SimpleNamespace
        from .. import tour
        told = tour.words(SimpleNamespace(count=1, rows=[([{"do": "tap", "target": "t1"}], ["Saved on the phone: b.json: t1.w: 1 -> 2; b.json: t1.h: 3 -> 4"],
                                                         ["Saved on the phone: b.json: t1.w: 1 -> 2; b.json: t1.font: 22 -> 28", "The drawing changed: a dot"])]))
        self.assertIn("OLD app: saved t1.font: 22 -> 28; t1.h stays 3", told)
        self.assertIn("NEW app: saved t1.h: 3 -> 4; t1.font stays 22", told)
        self.assertIn("in both: saved t1.w: 1 -> 2", told)


class Slow(unittest.TestCase):
    def test_a_slow_phone_is_no_crash(self):
        slow = [{"ok": False, "crash": True, "note": 'The app crashed: java.lang.IllegalStateException: nothing on the screen is called "Sample Board"'}]
        real = [{"ok": False, "crash": True, "note": "The app crashed: java.lang.NullPointerException"}]
        fine = [{"ok": True, "note": "", "screen": [], "saved": {}, "width": 416, "height": 657}]
        self.assertEqual(tour.differences([], slow, fine), [])
        self.assertEqual(len(tour.differences([], real, fine)), 1)


class Jumps(unittest.TestCase):
    def test_a_size_far_past_the_finger_is_said_out_loud(self):
        drag = [{"do": "tap", "target": "t1"}, {"do": "drag", "target": "t1", "dx": 40, "dy": 0}]
        self.assertIn("the finger moved only 40", tour._jump(drag, ["size of t1: it gets wider (150 -> 16149)"])[0])
        self.assertNotIn("finger", tour._jump(drag, ["size of t1: it gets wider (150 -> 190)"])[0])


class Cut(unittest.TestCase):
    def test_words_that_do_not_fit_are_told_once_and_only_when_new(self):
        tap = [{"do": "tap", "target": "Fold map"}]
        t = mock.Mock(raw=[(tap, [{"cut": [{"text": "Fold map", "seen": "Fol"}]}, {"cut": [{"text": "Map", "seen": "Ma"}, {"text": "Layers (6)", "seen": "Layer"}]}],
                            [{"cut": []}, {"cut": [{"text": "Layers (6)", "seen": "Layer"}]}])])
        got = "\n".join(tour._cut(t))
        self.assertIn('He only reads "Fol"', got)
        self.assertIn('"Map" don\'t fit', got)
        self.assertNotIn("Layers", got)


class Series(unittest.TestCase):
    def test_a_try_that_fails_its_test_is_fixed_and_seen_twice(self):
        from .. import series
        ws = project()
        start = ws.snapshot()
        f = "MiniMap.kt"
        edit = lambda a, b: ("Edit", {"file_path": f, "old_string": a, "new_string": b})
        use = ("UseApp", {"steps": [{"do": "wait"}]})
        verdict = lambda shown: {"content": json.dumps({"wanted": [{"thing": "He sees a pill.", "proof": "step 1", "shown": shown}], "broken": []})}
        plays = {
            "spec": [{"content": json.dumps({"now": "n", "after": ["He taps the map and sees a pill."], "same": []})}],
            "coder": [edit("Text(label)", "Text(label + 1)"), use, ("Finish", {"summary": "one"}), edit("Text(label + 1)", "Text(label + 2)"), use, ("Finish", {"summary": "two"})],
            "tester": [use, ("Done", {})] * 4,
            "judge": [verdict("no"), verdict("yes"), verdict("yes")],
        }
        asked = []

        class Model(Fake):
            def __init__(self, *a, **k):
                pass

            def chat(self, messages, role="coder", **kw):
                asked.append((role, str(messages[-1]["content"])[:4000] if len(messages) < 3 else ""))
                r = plays[role].pop(0)
                if isinstance(r, dict):
                    return {"thoughts": "", "tool_calls": [], "finish": "stop", "used": 10, **r}
                return {"content": "", "thoughts": "", "tool_calls": [model._call(*r)], "finish": "tool_calls", "used": 100}

        shot = {"ok": True, "note": "Open.", "width": 400, "height": 600, "screen": [], "saved": {}}

        class Server:
            models = {"a": {}, "b": {}}

            def use(self, name):
                return "http://x"

        with mock.patch.object(checks, "visible", return_value=(True, "It compiles.")), mock.patch.object(app, "play", return_value=([[shot, shot]], None)), \
                mock.patch.object(model, "Model", Model):
            out = series.run({"request": "r", "kind": "android", "id": "t"}, ws, start, Server(), ["a", "b"], 9999, 1, {"tries": 3})
        self.assertEqual(len(out["tries"]), 1)
        self.assertEqual([v["works"] for v in out["tries"][0]["verdicts"]], [False, True, True])
        self.assertIn("Text(label + 2)", out["tries"][0]["diff"])
        self.assertTrue(any("sees a pill" in text for role, text in asked if role == "coder"))


class DraftTest(unittest.TestCase):
    def test_goes_on_from_its_own_notes(self):
        from .. import draft
        ws = project()
        at = SCREEN.split("\n").index("        Text(label)") + 1
        said = [{"thoughts": "The label must grow by one", "content": json.dumps({"sees": "He sees another number.", "look": [], "edits": []})},
                {"thoughts": "", "content": json.dumps({"sees": "He sees another number.", "look": [], "edits": [{"file": "MiniMap.kt", "first_line": at + 2, "first_text": "Text(label)", "last_line": at + 2, "last_text": "Text(label)", "new_string": "Text(label + 1)"}]})},
                {"thoughts": "", "content": json.dumps({"sees": "He sees another number.", "look": [], "edits": [{"file": "MiniMap.kt", "first_line": at, "first_text": "Text(label + 1)", "last_line": at, "last_text": "Text(label + 1)", "new_string": "Text(label + 9)"}]})}]
        tries = [(True, "one", "one"), (True, "nine", "nine")]
        asked = []

        class Writer(Fake):
            def __init__(self):
                pass

            def chat(self, messages, **kw):
                asked.append(messages[-1]["content"])
                return {"finish": "stop", "used": 10, "tool_calls": [], **said.pop(0)}

        with mock.patch.object(draft, "_try_out", side_effect=tries), mock.patch.object(draft.tester, "judge_each", side_effect=[{"works": False, "problems": ["Too small."]}, {"works": True, "problems": []}]), \
                mock.patch.object(draft.tester, "look_around", return_value=("", 0)), mock.patch.object(draft.coder.Try, "check", return_value=(True, "")):
            out = {}
            v = draft.write({"request": "r", "kind": "android", "id": "t"}, ws, ws.snapshot(), Writer, Writer, ("", ""), [], None, [], out, most=1)
        self.assertTrue(v.yes)
        self.assertEqual(v.rounds, 2)
        self.assertIn("The label must grow by one", asked[1])
        self.assertIn("Too small.", asked[2])


class LinesTest(unittest.TestCase):
    def test_finds_the_line_that_is_meant(self):
        from ..draft import find_line
        rows = ["a {", "    val x = editor.picked", "}", "b {", "    val x = editor.picked", "}", ""]
        self.assertEqual(find_line(rows, 5, "val x = editor.picked"), 5)
        self.assertEqual(find_line(rows, 1, "    2\t    val x = editor.picked"), 2)
        self.assertEqual(find_line(rows, 1, "}", 4), 6)
        self.assertEqual(find_line(rows, 4, "val x = editor.pickd"), 5)
        self.assertIsNone(find_line(rows, 4, "something else entirely"))

    def test_two_small_edits_around_a_piece(self):
        p = Project(project())
        n = SCREEN.split("\n").index("        Text(label)") + 1
        ok, told = p.put("app/src/main/java/a/b/ui/MiniMap.kt", [(n, n, "        if (open) {\n        Text(label)"), (n + 1, n + 1, "        }\n" + SCREEN.split("\n")[n])])
        self.assertTrue(ok, told)
        self.assertIn("if (open) {\n        Text(label)\n        }\n", p.ws.read("app/src/main/java/a/b/ui/MiniMap.kt"))


    def test_lines_written_again_are_replaced(self):
        """It names one line, and writes that line and the two after it again, with something new behind them."""
        p, path = Project(project()), "app/src/main/java/a/b/ui/MiniMap.kt"
        rows = SCREEN.split("\n")
        n = rows.index("fun MiniMap(modifier: Modifier = Modifier) {") + 1
        new = "fun MiniMap(modifier: Modifier = Modifier, small: Boolean = false) {\n" + rows[n] + "\n" + rows[n + 1] + "\n        if (small) return@Box"
        ok, told = p.put(path, [(n, n, new)])
        self.assertTrue(ok, told)
        text = p.ws.read(path)
        self.assertEqual((text.count("val label"), text.count("Box(modifier) {")), (1, 1))
        self.assertIn("if (small) return@Box\n        // a stray", text)


    def test_one_long_line_written_twice(self):
        p, path = Project(project()), "app/src/main/java/a/b/ui/MiniMap.kt"
        rows = SCREEN.split("\n")
        n = rows.index("fun MiniMap(modifier: Modifier = Modifier) {") + 1
        ok, told = p.put(path, [(n, n, rows[n - 1] + "\n    val more = 1\n" + rows[n])])
        self.assertTrue(ok, told)
        self.assertEqual(p.ws.read(path).count("val label"), 1)
        self.assertIn("val more = 1", p.ws.read(path))


class EchoTest(unittest.TestCase):
    FILE = "fun a(x: Int): Int {\n    var n = x\n    if (x > 1) {\n        n = 2\n    } else if (x < 0) {\n        val k = 3\n        n = k * 2\n    }\n    return n\n}\n"

    def cut(self, old, new):
        at = self.FILE.index(old)
        return self.FILE[:at] + Project._no_echo(self.FILE, at, at + len(old), new) + self.FILE[at + len(old):]

    def test_lines_that_follow_anyway(self):
        old = "    if (x > 1) {\n        n = 2\n    } else if (x < 0) {"
        got = self.cut(old, "    if (x > 1) {\n        n = 5\n    } else if (x < 0) {\n        val k = 3\n        n = k * 2\n    }")
        self.assertEqual(got, self.FILE.replace("n = 2", "n = 5"))

    def test_an_if_around_something_that_goes_on(self):
        text = "fun a() {\n    for (i in 1..2) {\n        draw(\n            i,\n            2,\n        )\n    }\n}\n"
        old = "        draw(\n            i,\n"
        a = text.index(old)
        new = "        if (x) {\n            draw(\n                i,\n"
        fixed, b = Project._close_if(text, a, a + len(old), new)
        self.assertEqual(fixed[:a] + new + fixed[b:], "fun a() {\n    for (i in 1..2) {\n        if (x) {\n            draw(\n                i,\n            2,\n        )\n        }\n    }\n}\n")
        self.assertEqual(Project._close_if(text, a, a + len(old), old.replace("draw", "paint")), (text, a + len(old)))

    def test_a_real_change_stays(self):
        self.assertEqual(self.cut("        n = 2", "        n = 2\n        n += 1"), self.FILE.replace("n = 2\n", "n = 2\n        n += 1\n"))
        self.assertEqual(self.cut("    var n = x", "    var n = x\n    if (x == 0) {\n        return 0\n    }"), self.FILE.replace("var n = x\n", "var n = x\n    if (x == 0) {\n        return 0\n    }\n"))


class AtlasTest(unittest.TestCase):
    CODE = """package a.b

/** The little map. */
@Composable
fun MiniMap(x: Int) {
    draw(x)
}

fun grow(w: Int): Int {
    val f = w * 2
    return f
}

fun always() {
    tick()
}
"""

    def rows(self):
        shot = lambda ran: {"ok": True, "width": 416, "height": 657, "screen": [], "saved": {}, "picture": "", "cut": [], "ran": {"a/b/A.kt": ran}}
        tap, pull = {"do": "tap", "target": "t1"}, {"do": "drag", "target": "t1", "dx": 40, "dy": 0}
        rows = [([tap, pull], [shot([6, 14, 15]), shot([14, 15]), shot([10, 11, 14, 15])])]
        return rows + [([{"do": "tap", "target": f"b{i}"}], [shot([6]), shot([14, 15])]) for i in range(6)]

    def test_the_lines_of_one_touch(self):
        a = atlas.Atlas(self.rows(), lambda f: self.CODE, ["app/src/main/java/a/b/A.kt"])
        self.assertEqual(len(a.ways), 8)
        way = next(i for i, w in enumerate(a.ways) if len(w[0]) == 2)
        self.assertEqual([d["name"] for _, _, d, _ in a.places(way)], ["grow"])
        self.assertEqual(list(a.parts), ["MiniMap"])
        told = "".join(atlas.brief(a, {"ways": [way], "part": ""}))
        self.assertIn("val f = w * 2", told)
        self.assertNotIn("tick()", told)
        told = "".join(atlas.brief(a, {"ways": [], "part": "MiniMap"}))
        self.assertIn("draw(x)", told)
        self.assertEqual(atlas.brief(a, None), ("", ""))


class JobTestsTest(unittest.TestCase):
    """Three ways in which the tests of a planned job once would have said no to a right change."""

    def shot(self, *names, **more):
        return {"ok": True, "width": 416, "height": 657, "saved": {}, "picture": "", "note": "", "screen": [
            {"kind": "button", "text": "", "desc": n, "value": "", "x": 10 + 50 * i, "y": 600, "w": 40, "h": 40} for i, n in enumerate(names)]} | more

    def test_a_label_inside_another_word(self):
        from night import jobs
        end = self.shot("Unfold map, tap to open it")
        self.assertIsNone(jobs.check({"gone": "Fold map"}, [end], [end]))
        self.assertIsNone(jobs.check({"see": "Unfold map"}, [end], [end]))

    def test_reopen_opens_the_same_board(self):
        from night import jobs
        self.assertEqual([s["do"] for s in jobs._ways({"do": [{"do": "reopen"}]})], ["reopen", "tap"])
        self.assertEqual(len(jobs._ways({"do": [{"do": "reopen"}, {"do": "tap", "target": "Sample Board"}]})), 2)

    def test_like_before_lets_a_new_button_be(self):
        from night import jobs
        new, old = [self.shot("New", "Fit board"), self.shot("New", "Fit board")], [self.shot("Fit board"), self.shot("Fit board")]
        with unittest.mock.patch.object(jobs.tour, "_drawn", lambda a, b: ([], [])):
            self.assertIsNone(jobs.check({"like_before": True}, new, old))
            new[1]["screen"].pop()
            self.assertIn("'Fit board' is not on", jobs.check({"like_before": True}, new, old))
            new[1] = self.shot("New", "Fit board", saved={"a/cudo_prefs.xml": '<map><boolean name="new_one" value="true" /><boolean name="old" value="true" /></map>'})
            old[1] = self.shot("Fit board", saved={"a/cudo_prefs.xml": '<map><boolean name="old" value="true" /></map>'})
            self.assertIsNone(jobs.check({"like_before": True}, new, old))


class StepWordsTest(unittest.TestCase):
    CHANGE = ("Right after val colors, draw the pill: 40.dp high, with ToolIcons.Map. It calls onFold(false) and says \"Unfold map\". "
              "Don't use mapW or any fillMax: it is only as wide as its content.")

    def test_what_is_left_out(self):
        from night import planned
        gone = [n for _, names in planned.missing(self.CHANGE, "Icon(ToolIcons.Map); height(40.dp)") for n in names]
        self.assertEqual(gone, ["Unfold map", "onFold(false)"])

    def test_what_should_not_be_used(self):
        from night import planned
        old = "Row(Modifier.width(mapW))"
        self.assertEqual(planned.forbidden(self.CHANGE, old + "\nBox(Modifier.fillMaxWidth())", old), ["fillMax"])
        self.assertEqual(planned.forbidden(self.CHANGE, old + "\nBox(Modifier.height(40.dp))", old), [])

    def test_only_blocks_of_code_count(self):
        from night import planned
        self.assertEqual(planned.fenced("Here it is:\n```kotlin\na\n  b\n```\nand\n```\nc\n```"), ["a\n  b", "c"])
        self.assertEqual(planned.fenced("I can't do that."), [])


class PlannerTest(unittest.TestCase):
    def test_a_file_name_with_lines_behind_it(self):
        from night import planner

        class T:
            class ws:
                clean = staticmethod(lambda p: p)
                read = staticmethod(lambda p: "x\n" * 200)
            _path = staticmethod(lambda p: (p, "" if p == "a/B.kt" else "no"))
        plan = {"steps": [{"file": "a/B.kt, lines 3-9", "first": 3, "last": 9}, {"file": "a/C.kt", "first": 1, "last": 2}, {"file": "a/B.kt", "first": 190, "last": 400}]}
        plan["steps"].append({"file": "a/B.kt", "first": 1, "last": 2, "change": "Keep it as is. No change needed here."})
        wrong = planner.wrong_with(plan, T)
        self.assertEqual(len(plan["steps"]), 3)
        self.assertEqual(plan["steps"][0]["file"], "a/B.kt")
        self.assertEqual([w[:7] for _, w in wrong], ["Step 2:", "Step 3:"])


    def test_shows_the_code_of_a_name_and_where_it_is_set(self):
        from night import planner
        panel = "class Panel(\n    val rename: ((String) -> Unit)?,\n)\n\nfun row() {\n    a()\n    Panel(rename = { editor.setTitle(it) })\n}\n"
        files = {"ui/Panel.kt": panel, "ui/Other.kt": "fun other(p: Panel) {\n    p.rename()\n}\n"}

        class Repo:
            class ws:
                read = staticmethod(lambda f: files[f])
            kotlin = staticmethod(lambda main: list(files))
            decls = staticmethod(lambda f: [{"name": "rename", "kind": "val", "start": 2, "end": 2}] if f == "ui/Panel.kt" else [])
        text = planner.shown(Repo, ["Panel.rename"], "ui/Other.kt, lines 1-3:\n    1\tfun other(p: Panel) {\n    2>\t    p.rename()\n    3\t}\n")
        self.assertIn("ui/Panel.kt, lines 2-2:", text)
        self.assertIn("setTitle", text)
        self.assertNotIn("Other.kt", text)  # it is there already


    def test_only_the_wrong_step_is_written_again(self):
        from night import planner

        class T:
            class ws:
                clean = staticmethod(lambda p: p)
                read = staticmethod(lambda p: "x\n" * 2000)
            class repo:
                kotlin = staticmethod(lambda main: [])
            _path = staticmethod(lambda p: (p, ""))
            facts = staticmethod(lambda: "")
        one = lambda first, change: {"goal": "goal", "file": "a/B.kt", "first": first, "last": first + 1, "change": change}
        answers = [{"today": "t", "sees": "s", "steps": [one(10, "Add a state here. Add a constant after line 900."), one(50, "Hand it on.")]}, {"steps": [one(10, "Add a state here."), one(900, "Add a constant.")]}]

        class Paper:
            chat = staticmethod(lambda m, **k: {"content": json.dumps(answers.pop(0)), "thoughts": ""})
        job = planner.make(T, {"request": "wish"}, ("", ""), Paper)
        self.assertEqual([s["lines"] for s in job["steps"]], ["10-11", "900-901", "50-51"])

    def test_a_new_look_stands_in_front_of_a_long_old_one(self):
        from night import planner
        long = {"goal": "g", "file": "f", "first": 60, "last": 137, "change": "Wrap the existing Column (lines 61-136) inside a new Column. Add a condition: if folded is true, show a Row (the pill) with a Map icon and the onToggleFold click. "
                                                                            "If folded is false, show the original Column with the map. Use the pill size 40.dp height for the Row. Keep the original shape."}
        got = planner.in_front(long)
        self.assertEqual((got["first"], got["last"]), (60, 60))
        self.assertIn("if (folded) { ... return }. In there show a Row (the pill) with a Map icon and the onToggleFold click. Use the pill size 40.dp height for the Row.", got["change"])
        self.assertNotIn("Wrap", got["change"])
        self.assertEqual(planner.in_front({**long, "last": 80})["last"], 80)

    def test_what_is_made_comes_before_what_uses_it(self):
        from night import planner
        steps = [{"change": "Add var mapFolded, it starts with prefs.getBoolean(PREF_MAP, false)."}, {"change": "Hand folded = mapFolded to MiniMap, and onFold = { mapFolded = !mapFolded }."},
                 {"change": "Add folded: Boolean = false and onFold: () -> Unit = {} to the parameters."}, {"change": "Add private const val PREF_MAP."}]
        self.assertEqual([steps.index(s) for s in planner.ordered(steps)], [2, 3, 0, 1])

    def test_a_step_that_speaks_about_another_place(self):
        from night import planner

        class T:
            class ws:
                clean = staticmethod(lambda p: p)
                read = staticmethod(lambda p: "x\n" * 2000)
            _path = staticmethod(lambda p: (p, ""))
        plan = {"steps": [{"file": "a/B.kt", "first": 989, "last": 990, "change": "Add a constant after line 989. Add a state after line 458."},
                          {"file": "a/B.kt", "first": 480, "last": 490, "change": "Remove lines 480-484. Keep the final copy at line 491."}]}
        self.assertEqual([w[:7] for _, w in planner.wrong_with(plan, T)], ["Step 1:"])
        vague = {"steps": [{"file": "a/B.kt", "first": 1, "last": 9, "change": "Check if the title is empty. Use a helper property or inline check for that."}]}
        self.assertIn("leaves something open", planner.wrong_with(vague, T)[0][1])


class PlannedTest(unittest.TestCase):
    """The way through a planned job, with a model and an app made of paper."""

    def test_reading_stops_after_the_block_that_was_asked_for(self):
        import io, time
        from unittest import mock
        from night import model
        words = ["```", "kotlin\n", "val a = `b`", "\n", "```", "\n\nMore:\n", "```kotlin\n", "x\n", "```"]
        rows = "".join("data: " + json.dumps({"choices": [{"delta": {"content": w}}]}) + "\n" for w in words) + "data: [DONE]\n"
        m = model.Model("http://x", {}, "m", time.time() + 999, [])
        for blocks, end in ((1, "`b`\n```"), (2, "x\n```")):
            with mock.patch("urllib.request.urlopen", return_value=io.BytesIO(rows.encode())):
                self.assertTrue(m.chat([{"role": "user", "content": "?"}], think=0, watch=True, blocks=blocks)["content"].endswith(end))

    def test_new_code_in_front_gets_the_functions_modifier(self):
        from night import planned
        text, put = "fun Map(modifier: Modifier, folded: Boolean) {\n    val a = 1\n\n    Chrome(modifier, shape = s) {\n    }\n}", []

        class T:
            class ws:
                read = staticmethod(lambda f: text)
            put = staticmethod(lambda f, edits: put.append(edits) or (True, "Saved"))
        step = {"goal": "g", "file": "A.kt", "lines": "4-4", "insert": True, "change": "Your new lines are one block: if (folded) { ... return }. Use 40.dp for the Row."}
        said = ["    if (folded) {\n        Row(Modifier.height(40.dp)) { }\n        return\n    }", "    if (folded) {\n        Row(modifier.height(40.dp)) { }\n        return\n    }"]

        class Paper:
            chat = staticmethod(lambda m, **k: {"content": "```kotlin\n" + said.pop(0) + "\n```", "finish": "stop", "thoughts": ""})
        ask = lambda **k: k["where"]
        self.assertIn("has to get modifier", planned.one_answer(T, Paper, ask, step, text, [], strict=True))
        self.assertEqual(planned.one_answer(T, Paper, ask, step, text, [], strict=True), "")
        self.assertTrue(put[0][0][2].endswith("    }\n    Chrome(modifier, shape = s) {"))

    def test_no_more_steps_when_the_app_does_it_already(self):
        from unittest import mock
        from night import planned
        job, done, log = {"wish": "w", "steps": [{"goal": f"g{i}", "file": "A.kt", "lines": "1-1", "change": "c"} for i in range(4)]}, [], []

        class T:
            repo = None
            class ws:
                read = staticmethod(lambda f: "a\nb")
        with mock.patch.object(planned, "used", return_value=""), mock.patch.object(planned, "icons", return_value=""), \
                mock.patch.object(planned, "one_step", side_effect=lambda t, l, a, g, s, *x, **k: done.append(s["goal"]) or ("no" if s["goal"] == "g0" else "")):
            stuck, _, _ = planned.carry_out(job, T, [], log, skip=True, enough=lambda: len(done) == 3)
        self.assertEqual((stuck, done), ("", ["g0", "g1", "g2"]))
        self.assertEqual([x["tool"] for x in log], ["left out", "enough"])

    def test_a_written_out_line_needs_no_model(self):
        from night import planned
        rows = ["x"] * 987 + ['private const val PREFS = "p"', 'private const val PREF_A = "a"', "", "    var arc by remember { a() }", "    var open by b()"]
        got = planned.by_code('After line 989 (PREF_A), add private const val PREF_M = "map_folded". Keep the existing PREFS line and PREF_A line.', rows, 989, 990)
        self.assertEqual(got, 'private const val PREF_A = "a"\nprivate const val PREF_M = "map_folded"\n')
        got = planned.by_code("After line 991 (arc), add var folded by remember { mutableStateOf(prefs.getBoolean(PREF_M, false)) }. Keep the existing arc and open lines.", rows, 991, 992)
        self.assertEqual(got.split("\n")[1], "    var folded by remember { mutableStateOf(prefs.getBoolean(PREF_M, false)) }")
        self.assertIsNone(planned.by_code("After line 991 add var folded and save it in prefs.", rows, 991, 992))
        self.assertIsNone(planned.by_code("Add folded: Boolean = false to the function parameters.", rows, 991, 992))

    def test_the_lines_around_the_place_are_left_out(self):
        from night import planned
        above, below = ["    }", "}", "/** Settings. */", 'val PREFS = "p"'], ["", "/** Back. */", "@Composable", "fun Pill("]
        said = "    }\n}\n/** Settings. */\nval PREFS = \"p\"\nval A = 1\nval B = 2\n/** Back. */\n@Composable\nfun Pill("
        self.assertEqual(planned.bare(said, above, below, "val A = 1"), "val A = 1\nval B = 2")
        self.assertEqual(planned.bare("val A = 1\n    }", above, below, "val A = 1"), "val A = 1\n    }")

    def test_lines_that_go_and_lines_that_stay(self):
        from night import planned
        was = "var width = one()\nif (kind == Text) {\n    width = scale(width)\n} else if (kind == Photo) {\n    width = photo(width)\n}\nreturn copy(width)"
        change = "Remove the text part in lines 2-3. Keep the photo part in lines 4-5."
        right = "var width = one()\nif (kind == Photo) {\n    width = photo(width)\n}\nreturn copy(width)"
        self.assertEqual(planned.lines_kept(change, right.replace("if (kind == Photo)", "} else if (kind == Photo)"), was), "")
        self.assertIn("still has", planned.lines_kept(change, was, was))
        self.assertIn("are gone", planned.lines_kept(change, "var width = one()\nreturn copy(width)", was))

    def test_steps_then_tests_then_repair(self):
        from unittest import mock
        from night import planned
        path = "app/src/main/java/a/b/A.kt"
        base = "\n".join(f"line {i}" for i in range(1, 60))
        job = {"wish": "w", "commit": "c", "steps": [{"goal": "g", "file": path, "lines": "20-22", "change": "c"}], "tests": []}
        files, asked = {path: base}, []

        class Ws:
            work = "/x"
            read = staticmethod(lambda p: files[p])
            restore = staticmethod(lambda d: files.update(d))
            snapshot = staticmethod(lambda: dict(files))
            diff = staticmethod(lambda: files[path] if files[path] != base else "")

        class Paper:
            def __init__(self, *a, **k):
                self.built, self.repo = (0, 0), None
            change = staticmethod(Ws.diff)
            changed_code = staticmethod(lambda: "")
            builds = staticmethod(lambda: "compiles")
            check = staticmethod(lambda: (True, ""))
            ws = Ws

            def put(self, p, edits):
                rows = files[p].split("\n")
                for a, b, new in edits:
                    rows[a - 1:b] = new.split("\n")
                files[p] = "\n".join(rows)
                return True, "saved"

        class Me:
            def chat(self, messages, **k):
                asked.append(messages[-1]["content"])
                new = f"```kotlin\nline 20\nline 21\nnew {len(asked)}\nline 22\n```"
                said = ["It is done.", new][len(asked) > 1] if k["role"] == "step" else json.dumps({"why": "it is so", "place": 1, "change": "Do it."})
                return {"content": said, "thoughts": "", "finish": "stop"}

        def put_in(t, edits, log, within=None):
            files[path] = files[path].replace("line 21\n", f"line 21\nnew {edits[0]['n']}\n", 1)
            return []

        out = {}
        with mock.patch.object(planned.coder, "Try", Paper), mock.patch.object(planned.draft, "put_in", put_in), \
                mock.patch.object(planned.jobs, "problems", lambda j: []), mock.patch.object(planned, "used", lambda *a: ""), \
                mock.patch.object(planned.jobs, "run", side_effect=[(1, 2, "- a wrong"), (2, 2, "")]), mock.patch.object(planned.jobs, "closer", lambda *a: ""):
            self.assertTrue(planned.work(job, {}, Ws, {path: base}, [Me], "/old", [], out))
        self.assertIn("```kotlin\nline 20\nline 21\nline 22\n```", asked[0])
        self.assertIn("new 4\nline 22\nline 23", files[path])
        self.assertIn("could not be used", asked[1])
        self.assertIn("- a wrong", asked[2])
        self.assertEqual([t[:2] for t in out["rounds"][0]["tests"]], [[1, 2], [2, 2]])

    def test_neighbors_may_share_an_edge_and_things_in_a_menu_are_not_covered(self):
        from .. import jobs
        thing = lambda d, x, **k: {"kind": "button", "text": "", "desc": d, "x": x, "y": 10, "w": 50, "h": 40, **k}
        shot = {"width": 400, "height": 600, "screen": [thing("Left", 0, over=True), thing("Right", 49), thing("Wide", 20)]}
        self.assertIsNone(jobs.check({"see": "Left", "clear_of": ["Right"]}, [shot], [shot]))
        self.assertIn("lies over", jobs.check({"see": "Left", "clear_of": ["Wide"]}, [shot], [shot]))

    def test_the_brackets_of_the_old_place_say_where_the_new_one_ends(self):
        old = "Row {\n    A()\n    if (x) {\n        B()\n    }"
        self.assertEqual(("", "{"), kt.open_ends(old))
        self.assertEqual("Row {\n    A()", kt.same_ends("Row {\n    A()\n}\n  }\n}", old))
        self.assertEqual("Row {\n    A(f = {\n        1\n    })", kt.same_ends("Row {\n    A(f = {\n        1\n    })", old))
        self.assertEqual("f {\n    g(\n    )\n}", kt.same_ends("f {\n    g(", "f { }"))
        self.assertEqual("}\nA {", kt.same_ends("}\nA {", old))  # other trouble is left as it is

    def test_names_say_where_a_point_belongs_too(self):
        from night import planned
        said = ["1. Make arcLeft a plain val.", "2. Take out the onFlip argument where TopPill is called and the onFlip parameter of TopPill."]
        code = ["var arcLeft = 1", "onFlip = { arcLeft = !arcLeft }", "fun TopPill(onFlip: X)", "other()"]
        self.assertEqual({1: [1], 2: [2], 3: [2], 4: []}, planned.by_name(said, code, {1: [1], 4: []}))

    def test_a_made_up_state_gets_its_real_name(self):
        from night import planned
        self.assertEqual(["var a by mutableStateOf(true)"], planned.fenced("```kotlin\nvar a by mutableBooleanStateOf(true)\n```"))
        self.assertEqual(["K_MENU_LEFT", "menuLeftState"], planned.NAME.findall("K_MENU_LEFT and `menuLeftState`, AI, Row"))

    def test_a_name_of_another_place_is_not_made_twice(self):
        from night import planned
        self.assertEqual(["menuLeft"], planned.remade("var menuLeft: Boolean\n  x = menuLeftState", ["menuLeft", "menuLeftState"]))

    def test_code_takes_out_what_has_a_kind_and_a_name(self):
        from night import planned
        said = 'Take out the onFlip argument where TopPill is called, the onFlip parameter of TopPill, and the DropdownMenuItem "Move menu to the other side".'
        self.assertEqual([("argument", "onFlip"), ("parameter", "onFlip"), ("DropdownMenuItem", "Move menu to the other side")], planned.goes(said))
        self.assertEqual([("constant", "PREF_ARC_LEFT")], planned.goes("Take out the constant PREF_ARC_LEFT, which nothing uses any more, but keep PREFS and PREF_MAP_FOLDED."))
        self.assertEqual([], planned.goes("In MapPill, take out the percent Text and make the button that holds it an icon button."))
        self.assertEqual([], planned.goes("In PlaceHint, take out the whole line for ItemKind.Draw, both its eraser text and its pencil text."))
        self.assertEqual("    a = 1,\n    c = 2,", planned.cut("    a = 1,\n    onFlip = {\n        x()\n    },\n    c = 2,", "argument", "onFlip"))
        self.assertEqual("    a: A,", planned.cut("    a: A,\n    onFlip: () -> Unit,", "parameter", "onFlip"))
        self.assertEqual('Item(text = { Text("A") })', planned.cut('Item(text = { Text("A") })\nItem(text = { Text("B") }, onClick = { b() })', "Item", "B"))
        self.assertIsNone(planned.cut("x = 1", "constant", "PREF"))

    def test_a_lost_line_that_the_file_needs_is_noticed(self):
        from night import planned
        self.assertEqual(["val prefs = open()"], planned.lost("  val prefs = open()\n  var a = 1\n  val b = 2", "  val a = 3", "  val a = 3\n  prefs.edit()"))

    def test_lost_lines_come_back_where_they_were(self):
        from night import planned
        self.assertEqual("// c\nval p = open()\nval a = s.a\nvar m = 1", planned.put_back("// c\nval p = open()\nvar a by p\nvar m = 1", "// c\nval a = s.a\nvar m = 1", ["val p = open()"]).replace("// c\nval a = s.a\nval p = open()", "// c\nval p = open()\nval a = s.a"))
        self.assertTrue(planned.idle("2. Everything that reads arcLeft stays as it is, and so do prefs and mapFolded."))
        self.assertTrue(planned.idle("5. The other lines of the board menu keep their order."))
        self.assertTrue(planned.idle("5. Don't change Choice itself or the other settings."))
        self.assertFalse(planned.idle("1. Make arcLeft a plain val; `settings` is already there."))

    def test_a_value_that_is_there_is_not_made_again(self):
        from night import planned
        self.assertEqual("    val b = settings.x", planned.again_made("    var b = 1", "    val settings = open()\n    val b = settings.x", "fun a() {\n    val settings = remember { open() }"))
        self.assertEqual("    val c = 1", planned.again_made("    var b = 1", "    val c = 1", "            val c = 2"))

    def test_the_same_kind_of_block_shows_how_to_fill_it(self):
        from night import repo
        rows = ["    solid { moveTo(1f, 2f); close() }", "    solid { box(6f, 6f) }"]
        self.assertIn("solid { moveTo(1f, 2f); close() }", repo.Project._same_block(None, rows, 2, "Unresolved reference 'box'."))
        self.assertIn("solid { moveTo", repo.Project._same_block(None, [rows[0], "    solid {", "        box(6f)", "    }"], 3, "Unresolved reference 'box'."))
        self.assertEqual("", repo.Project._same_block(None, ["Row { box() }"], 1, "Unresolved reference 'box'."))

    def test_lines_that_were_only_shown_go_from_the_top(self):
        from night import planned
        self.assertEqual("    Row()\n    x()", planned.again_made("    Row()", "const val A = 1\n\n    onStop: X,\n    Row()\n    x()", "", ["const val A = 1", "    onStop: X,"]))
        self.assertEqual(["1. Give it `onStop: (() -> Unit)? = null` as its last one.", "2. After that, stop."], planned.points("Give it `onStop: (() -> Unit)? = null` as its last one. After that, stop.").split("\n"))

    def test_a_constant_between_parameters_goes_to_the_top(self):
        before = "/** A */\n@X\nfun a(\n    b: B,\n) {\n    c()\n}"
        self.assertEqual('internal const val S = "s"\n\n' + before, kt.hoist_consts(before, before.replace("    b: B,", '    b: B,\n    internal const val S = "s"')))
        ok = 'const val S = 1\nclass Q {\n    companion object {\n        const val T = 2\n    }\n}'
        self.assertEqual(ok, kt.hoist_consts("", ok))
        self.assertEqual('const val S = 1\nfun a() {\n}', kt.hoist_consts("", 'const val S = 1\nfun a() {\n    const val S = 1\n}'))

    def test_a_test_that_looks_for_what_the_plan_takes_away_is_outdated(self):
        import subprocess
        import tempfile
        from sema_trial import checks
        with tempfile.TemporaryDirectory() as d:
            root = pathlib.Path(d)
            (root / "app/src/main").mkdir(parents=True)
            (root / "app/src/test").mkdir(parents=True)
            (root / "app/src/main/A.kt").write_text('fun a() { say("Zoom ${z}%"); say("Lock") }\n')
            (root / "app/src/test/T.kt").write_text('class T {\n    @Test fun one() { find("Zoom 100%") }\n    @X @Test fun two() { find("Lock") }\n}\n')
            for c in (["init", "-q"], ["add", "-A"], ["-c", "user.name=a", "-c", "user.email=a@a", "commit", "-qm", "a"]):
                subprocess.run(["git", "-C", d, *c], check=True)
            (root / "app/src/main/A.kt").write_text("fun a() { }\n")
            task = {"bare": d, "start_commit": "HEAD", "takes_away": "Remove the zoom percent."}
            self.assertEqual(["x.T.one"], checks.outdated(task, d, ["x.T.one", "x.T.two"]))
            self.assertEqual([], checks.outdated({**task, "takes_away": ""}, d, ["x.T.one"]))

    RAIL = ("/** A */\nfun Rail(\n    a: B,\n    on: Boolean = true,\n) {\n    val c = 1\n    val titles = a.map { it.title }\n    Style(\n        a = a,\n    )\n}\n\n"
            'private const val P_A = "a"\n\nfun Small(x: Int, content: @Composable () -> Unit) { }')

    def test_code_writes_what_the_plan_says_word_for_word(self):
        from night import written
        def new(said):
            text, left = written.do(self.RAIL, 6, said)
            return [x for x in text.split("\n") if x not in self.RAIL.split("\n")], left
        self.assertEqual((['private const val P_B = "b"'], ""), new('Under P_A add private const val P_B = "b".'))
        self.assertEqual((["    onStop: (() -> Unit)? = null,", "        onStop = onStop,"], ""), new("Give Rail a new last parameter `onStop: (() -> Unit)? = null` and pass it to Style as `onStop = onStop`."))
        self.assertEqual((["    folded: Boolean = false,", "    onFold: (Boolean) -> Unit = {},"], ""), new("Add two parameters at the end of Rail: folded: Boolean = false and onFold: (Boolean) -> Unit = {}."))
        self.assertEqual((["    val c = settings.c"], ""), new("Make c a plain `val c = settings.c` instead of its own remembered state, so the board moves."))
        self.assertEqual((["fun Small(x: Int, y: Int = 2, content: @Composable () -> Unit) { }"], ""), new("Give Small a parameter `y: Int = 2`."))
        self.assertEqual((['internal const val R = "r"'], ""), new('Add a top-level `internal const val R = "r"`.'))
        for hard in ("Where Style is called, pass onStop: when a.on is true a function that stops, otherwise null.", "Under c add var d, done exactly like c.", "Give Nobody a parameter `y: Int = 2`."):
            self.assertEqual(([], hard), new(hard))

    def test_the_whole_piece_typed_again_is_fine_when_nothing_is_lost(self):
        rows = "a()\n// Two buttons.\nRow {\n    Box(1) {\n        x()\n    }\n}\nb()".split("\n")
        code = "// Three buttons.\nRow {\n    Box(1) {\n        x()\n    }\n    Box(2) {\n        y()\n    }\n}"
        self.assertEqual((2, 7, code), kt.typed_again(rows, 7, 5, code))
        self.assertIsNone(kt.typed_again(rows, 7, 5, code.replace("        x()\n", "")))
        self.assertIsNone(kt.typed_again(rows, 7, 5, "    Box(2) {\n        y()\n    }"))

    def test_new_lines_lose_only_what_stands_around_them(self):
        from night import planned
        above, below = ["Box(", "    Modifier", ") {", "    x()", "}"], ["}", "end()"]
        new = "Line()\nBox(\n    Modifier\n) {\n    y()\n}"
        self.assertEqual(new, planned.edges(new, above, below))
        self.assertEqual("var c = 3", planned.edges("var a = 1\nvar c = 3\nval d = 4 // it folds\nvar e = 5", ["var a = 1"], ["val d = 4", "var e = 5"]))
        self.assertEqual("new()", planned.edges("// The menu, which side it is on and if the map is folded.\nnew()", ["// The menu, which side it is on and if the map shows.", "a()"], []))
        self.assertEqual("new()", planned.edges("    x()\n}\nnew()\n}\nend()", above, below).strip())

    def test_new_lines_have_one_spot(self):
        from night import written
        text = ('fun A() {\n    val c = b(\n        1,\n    )\n    for (s in sections) {\n        Box { }\n    }\n    Heading("Board")\n    Box(\n        Modifier.x { say = "Fit" },\n    ) {\n        Icon()\n    }\n}')
        self.assertEqual((5, "    "), written.below(text, "Right after val c, if folded is true, draw the pill."))
        self.assertEqual((8, "    "), written.below(text, "After the loop over sections, still inside the Column, add a Box."))
        self.assertEqual((9, "    "), written.below(text, 'Right under Heading("Board") and above the "Grid" Choice, add another Choice.'))
        self.assertEqual((14, "    "), written.below(text, 'In the Row, after the "Fit" Box, add one more.'))
        self.assertIsNone(written.below(text, "The pill is a Row."))

    def test_a_sentence_says_its_place(self):
        from night import written
        spots = lambda s: written.spots(self.RAIL, s)
        self.assertEqual([(7, 7)], spots("Where `titles` is made from the sections, add R at its end."))
        self.assertEqual([(8, 10)], spots("Where Style is called, pass onStop: when a.on is true a function."))
        self.assertEqual([(6, 6)], spots("Under c add var d, done exactly like c."))
        self.assertEqual([(1, 11)], spots("In Rail, take out the first Box."))
        self.assertEqual([], spots("Its name is Menu side."))

    def test_a_value_that_stays_is_made_as_before(self):
        from night import planned
        was = "    var a by remember { state(1) }\n    var fold by remember { state(p) }\n    val h = 30.dp"
        new = "    val a = settings.a\n    val fold = remember { state(p) }\n    val h = 40.dp"
        good = "    val a = settings.a\n    var fold by remember { state(p) }\n    val h = 40.dp"
        self.assertEqual(good, planned.as_it_was(was, new, "Make a a plain `val a = settings.a`."))
        self.assertEqual(good, planned.as_it_was(was, new.replace("state(p)", "state(q)"), "Make a a plain value. Everything that reads a stays, and so do prefs and fold."))
        self.assertEqual(new, planned.as_it_was(was, new, "Make fold a plain state object."))

    def test_a_box_without_content_aligns_nothing(self):
        line = "Box(\n    Modifier.width(1.dp),\n    contentAlignment = Alignment.Center,\n)"
        self.assertEqual("Box(\n    Modifier.width(1.dp),\n)", kt.empty_boxes("", line))
        self.assertEqual(line + " {\n}", kt.empty_boxes("", line + " {\n}"))
        self.assertEqual(line, kt.empty_boxes(line, line))

    def test_an_argument_that_nobody_takes_goes(self):
        from night import planned
        class T:
            ws = types.SimpleNamespace(read=lambda f: "Box(\n    Modifier,\n    align = Center,\n)")
            def put(self, f, edits):
                self.edits = edits
                return True, "Saved"
        t, said = T(), "e: x/A.kt:3:5 No parameter with name 'align' found."
        self.assertTrue(planned.no_such_argument(t, {"file": "x/A.kt", "change": "Add a Box."}, said, []))
        self.assertEqual([(3, 3, "")], t.edits)
        self.assertFalse(planned.no_such_argument(t, {"file": "x/A.kt", "change": "Add a Box with align."}, said, []))

    def test_only_the_asked_value_is_turned_around(self):
        from night import planned
        was = "if (a) {\n    close()\n    open = true\n} else if (b) {\n    open = false\n}"
        now = "if (a) {\n    close()\n    open = false\n} else if (b) {\n    open = true\n}"
        self.assertEqual(now.replace("open = true", "open = false"), planned.traded(was, now, "1. When a, set open to false instead of true; the rest stays."))
        self.assertEqual(now, planned.traded(was, now, "1. Turn open around."))

    def test_what_is_left_out_is_a_small_question(self):
        from night import planned
        said = []
        class Me:
            def chat(self, m, **k):
                said.append(m[-1]["content"])
                return {"content": "```kotlin\nRow(Modifier.height(40.dp)) {\n}\n```", "finish": "stop"}
        code = "Row(Modifier.fillMaxHeight()) {\n}"
        self.assertEqual("Row(Modifier.height(40.dp)) {\n}", planned.put_in(None, Me(), code, "One Row, 40.dp high."))
        self.assertIn("Not in it yet: 40.dp", said[0])
        self.assertEqual(1, len(said))
        self.assertEqual(code, planned.put_in(None, Me(), code, "Add the same 40.dp Box again."))
        self.assertEqual(1, len(said))

    def test_a_copied_example_goes(self):
        from night import planned
        was = "LaunchedEffect(editor.drawing) {\n    close()\n}"
        block = "Chrome(Modifier.padding(12.dp)) {\n    Row(\n        Modifier\n            .clickable(role = Role.Button) {\n                editor.finishEditing()\n            }\n            .padding(horizontal = 18.dp),\n    )\n}"
        self.assertEqual(was, planned.copied(was, was + "\n" + block, "x.kt, lines 1-9:\n" + block, "1. In LaunchedEffect(editor.drawing), close it."))
        self.assertIn("Chrome", planned.copied(was, was + "\n" + block, block, "1. Put a Chrome under it."))

    def test_a_value_goes_with_its_get_and_set(self):
        from night import planned
        now = "    companion {\n    }\n\n    var left: Boolean by some(K)\n        get() = a\n\n        set(v) {\n            a = v\n        }\n    val other = 1"
        self.assertEqual("    companion {\n    }\n\n    val other = 1", planned.without_made(now, [], ["left"]))

    def test_a_constant_with_its_value_is_written_by_code(self):
        from night import written
        text = 'object A {\n    private const val K_JPG = "jpg"\n    private const val K_SNAP = "snap"\n}'
        now, left = written.do(text, 1, 'Its key is a new constant K_LEFT with the value "arc_left", and it starts as false.')
        self.assertIn('    private const val K_SNAP = "snap"\n    private const val K_LEFT = "arc_left"\n}', now)
        self.assertEqual("Its key is K_LEFT, which is made already, and it starts as false.", left)
        self.assertEqual("", written.do(text, 1, 'Add a new constant K_LEFT with the value "arc_left".')[1])

    def test_a_line_that_was_copied_wrong_is_as_it_was(self):
        from night import planned
        was = "val c = cos(r)\nval s = sin(r)\nval vx = (px - ox) * c - (py - oy) * s\nval vy = (px - ox) * s + (py - oy) * c\nnw = w * scale"
        now = was.replace("+ (py - oy) * c", "+ (py - oy) * s").replace("nw = w * scale", "nw = w")
        self.assertEqual(was.replace("nw = w * scale", "nw = w"), planned.miscopied(was, now, "Take the scaling of nw out."))
        self.assertEqual(now, planned.miscopied(was, now, "Work out vy with s, and take the scaling of nw out."))

    def test_the_name_from_the_plan(self):
        from night import planned
        class T:
            ws = types.SimpleNamespace(read=lambda f: "a\nval titles = x + listOf(STOP_TITLE)")
            def put(self, f, edits):
                self.edits = edits
                return True, "Saved"
        t, said = T(), "e: x/A.kt:2:25 Unresolved reference 'STOP_TITLE'."
        self.assertTrue(planned.misnamed(t, {"file": "x/A.kt", "change": "Add RAIL_STOP at its end when onStop is not null."}, said, []))
        self.assertEqual([(2, 2, "val titles = x + listOf(RAIL_STOP)")], t.edits)
        self.assertFalse(planned.misnamed(t, {"file": "x/A.kt", "change": "Add RAIL_STOP or RAIL_GO."}, said, []))
        self.assertEqual(["RAIL_STOP"], planned.missing("Add RAIL_STOP at its end when onStop is not null.", "x")[0][1])

    def test_the_closer_look(self):
        from night import jobs
        def shot(w, labels, **k):
            return {"ok": True, "width": 400, "height": 800, "screen": [{"desc": l, "x": 0, "y": 0, "w": 40, "h": 40} for l in labels], "saved": {}, "t1.w": w, **k}
        played = []
        def play(work, scripts, timeout=0):
            played.append((work, scripts))
            new = work == "new"
            out = [[shot(150, ["Fit", "Fit"] if new else ["Fit"])]]
            return out + [[shot(150, []), shot(150, []), shot(149 if new else 120, [])] for _ in scripts[1:]], None
        job = {"tests": [{"name": "Narrower", "do": [{"do": "tap", "target": "t1"}, {"do": "drag", "target": "t1", "dx": -30, "dy": 0}], "then": [{"saved": "t1.w", "now": "less"}]},
                         {"name": "A sticky", "do": [{"do": "drag", "target": "s1", "dx": 40, "dy": 40}], "then": [{"like_before": True}]}]}
        with mock.patch.object(jobs.app, "play", play), mock.patch.object(jobs, "_value", lambda s, n: s[n]), mock.patch.object(jobs, "_unlike", lambda n, o: ["it saves less"] if n[-1]["t1.w"] != o[-1]["t1.w"] else []):
            odd = jobs.closer(job, "new", "old")
        self.assertIn("'Fit' is on the screen 2 times", odd)
        self.assertIn("A sticky (the other way around)", odd)
        self.assertIn("t1.w went only from 150 to 149, and the finger went 30 far", odd)
        self.assertEqual(-40, played[0][1][1][0]["dx"])
        self.assertEqual((-30, 10), tuple(played[0][1][3][1][k] for k in ("dx", "dy")))

    def test_pieces_go_back_alone(self):
        from night import planned
        was, now = "a\nb\nc\nd", "a\nB\nc\n} else {\nx = 1\nd\n// only words"
        got = planned.pieces(was, now)
        self.assertEqual([["B"], ["} else {", "x = 1"]], [n for _, n in got])
        self.assertEqual([((2, 2, "b\nc"), [])], planned.pieces("a\nb\nc", "a\nc"))

    def test_a_function_from_further_down_isnt_made_again(self):
        from night import planned
        was = "    val a = 1\n    val half = 2"
        now = "    val a = 1 + x\n    val half = 2\n\n    @Composable\n    fun Rail() {\n        Style(\n            a = a,\n        )\n    }"
        self.assertEqual("    val a = 1 + x\n    val half = 2", planned.again_made(was, now, "    @Composable\n    fun Rail() {\n    }\n"))
        self.assertEqual(now, planned.again_made(was, now, "    fun Other() {\n    }\n"))

    def test_the_same_line_twice_goes_once(self):
        from night import planned
        class T:
            ws = types.SimpleNamespace(read=lambda f: "val a = 1 // new\nvar b = 2\nval a = 1\nval c = 1\nval c = 2")
            def put(self, f, edits):
                self.edits = edits
                return True, "Saved"
        t = T()
        self.assertTrue(planned.made_twice(t, {"file": "x/A.kt"}, "\n".join(f"e: x/A.kt:{n}:5 Conflicting declarations:" for n in (1, 3, 4, 5)), []))
        self.assertEqual([(3, 3, "")], t.edits)

    def test_state_that_is_set_later_is_var(self):
        from night import planned
        class T:
            text = "fun a() {\n    val open by remember { mutableStateOf(false) }\n    b { open = it }\n}"
            ws = types.SimpleNamespace(read=lambda f: T.text)
            def put(self, f, edits):
                self.edits = edits
                return True, "Saved"
        t = T()
        self.assertTrue(planned.set_later(t, {"file": "x/A.kt"}, "e: x/A.kt:3:9 'val' cannot be reassigned.", []))
        self.assertEqual([(2, 2, "    var open by remember { mutableStateOf(false) }")], t.edits)
        self.assertFalse(planned.set_later(t, {"file": "x/A.kt"}, "e: x/A.kt:3:9 Unresolved reference 'open'.", []))
        T.text = "fun a() {\n    val titles = all.map { it.title }\n    if (x) {\n        titles += STOP\n    }\n}"
        self.assertTrue(planned.set_later(t, {"file": "x/A.kt"}, "e: x/A.kt:4:9 'val' cannot be reassigned.", []))
        self.assertEqual([(2, 2, "    var titles = all.map { it.title }")], t.edits)
        self.assertTrue(planned.lazy("Box {\n    // existing icon rendering logic here\n}", ""))

    def test_a_condition_that_is_gone_is_told(self):
        from night import planned
        was = "if (a.on) {\n    open = true\n} else if (picked.isEmpty() && wide == null) {\n    open = false\n}"
        now = "if (a.on) {\n    open = false\n} else {\n    open = true\n}"
        self.assertEqual(["} else if (picked.isEmpty() && wide == null) {"], planned.dropped(was, now, "1. When it starts, set open to false."))
        self.assertEqual([], planned.dropped(was, now, "1. Forget about wide, set open to false."))
        self.assertEqual([], planned.dropped(was, was.replace("true", "false", 1), "1. Set open to false."))

    def test_a_block_that_nobody_asked_for_goes(self):
        from night import planned
        was = "fun Rail() {\n    StyleRail(\n        look = l,\n    )\n}"
        now = was.replace("        look = l,\n", "        look = l,\n        onStop = onStop,\n")
        more = now[:-1] + "    Box(\n        if (look != null) {\n            Modifier\n        }\n    )\n}"
        ask = "1. Pass `onStop: (() -> Unit)? = null` to StyleRail."
        self.assertEqual(now, planned.unasked(was, more, ask))
        self.assertEqual(more, planned.unasked(was, more, ask + " Put a Box after it."))
        self.assertEqual(now, planned.unasked(was, now, ask))

    def test_a_part_of_a_short_function_becomes_the_whole_one(self):
        text = "fun a() {\n    b()\n}\n\n/** x */\nfun c() {\n    Row {\n        d()\n    }\n    e()\n}\n"
        self.assertEqual((5, 11), kt.whole(text, 5, 9))
        self.assertEqual((5, 11), kt.whole(text, 3, 9))  # the closer of the one before is no part of it
        self.assertEqual((7, 9), kt.whole(text, 7, 9))
        self.assertEqual((5, 9), kt.whole(text, 5, 9, most=3))

    def test_copied_brackets_from_above_and_below_go(self):
        old, new = "fun c() {\n    d()", "    }\n}\n\nfun c() {\n    e()\n    f()\n}"
        self.assertEqual("fun c() {\n    e()", kt.without_copies(new, old, ["    }", "}", ""], ["    f()", "}"]))
        self.assertEqual("x(", kt.without_copies("x(", "y()", ["}"], ["}"]))

    def test_a_place_that_is_not_there_is_asked_for_again(self):
        asked = []

        class A:
            parts, board = {"FrameView": 1}, ""

            def menu(self):
                return [(4, "tap")]

            def part_menu(self):
                return ["FrameView"]

        class Me:
            def chat(self, m, **k):
                asked.append(m[0]["content"])
                return {"content": json.dumps({"about": "part", "ways": [], "part": "Frame" if len(asked) == 1 else "FrameView"})}
        self.assertEqual("FrameView", atlas.pick(A(), "x", Me())["part"])
        self.assertIn("no part with that name", asked[1])

    def test_a_plan_that_thinks_aloud_is_made_anew(self):
        from .. import planner
        step = lambda c: {"goal": "g", "file": "a.kt", "first": 1, "last": 2, "change": c}
        loud = {"steps": [step("Add a val."), step("Update it. Actually, a function is better. Best: pass onSave."), step("x")]}
        self.assertTrue(planner.muddled(loud, []))
        self.assertFalse(planner.muddled({"steps": [step("Add a val."), step("Use it as the best size: 40.dp."), step("x")]}, [(1, "a"), (1, "b")]))

    def test_a_big_step_is_split_into_small_edits(self):
        from .. import planned
        rows = ["fun a() {", "    Row {", "        Box {", "            Text(zoom)", "        }", "        Box { Fit() }", "    }", "    val b = 1", "    val c = 2", "}"]
        step = {"file": "a.kt", "lines": "2-7, 8-9", "goal": "g", "change": "Take out the zoom Box. Make b 2. Add d."}

        class Ws:
            def read(self, p):
                return "\n".join(rows)

        class T:
            ws, got = Ws(), None

            def put(self, path, edits):
                self.got = edits
                return True, "Saved."
        said = iter(["val b = 1)\n}", "    val b = 2", "val d = 3"])

        class Me:
            def chat(self, m, role="", **k):
                e = lambda do, a, b, new="": {"do": do, "first": a, "last": b, "new": new}
                return {"content": json.dumps({"edits": [e("away", 3, 4), e("change", 8, 8, "val b = f {\n        2\n    }"), e("new", 9, 9, "val d = 3"), e("away", 10, 10)]})}
        self.assertTrue(planned.worth_splitting(step))
        self.assertFalse(planned.worth_splitting({**step, "lines": "8-9", "change": "Make b 2."}))
        t = T()
        edits = planned.split(t, Me(), step, "\n".join(rows), [])
        self.assertEqual([("away", 3, 5, ""), ("change", 8, 8, "val b = f {\n        2\n    }"), ("new", 9, 9, "val d = 3")], edits)  # one line too few is put right, what lies outside isn't touched
        self.assertEqual("", planned.small_edits(t, step, edits, []))
        self.assertEqual([(3, 5, ""), (8, 8, "    val b = f {\n        2\n    }"), (9, 9, "    val c = 2\n    val d = 3")], t.got)

    def test_what_goes_away_is_not_missed(self):
        from .. import planned
        self.assertEqual([], planned.missing('Take out the Box with "Zoom, tap for 100%".', "x"))
        self.assertEqual(["Show map", "ToolIcons.Map"], planned.missing('Take out the "Zoom" Text and make it a button with "Show map" and ToolIcons.Map.', "x")[0][1])


class PhoneTest(unittest.TestCase):
    def test_slower_when_warm_and_rested_again(self):
        from night import phone
        p = phone.Phone()
        first = p.answer("qwen", 2000, 600)
        for _ in range(30):
            last = p.answer("qwen", 2000, 600)
        self.assertGreater(last, first * 1.3)
        p.wait(3600)
        self.assertLess(p.answer("qwen", 2000, 600), last * 0.75)

    def test_record_says_what_came_of_an_answer(self):
        from night import phone
        said = {"model": "qwen", "role": "step", "seconds": 60, "wrote": 100, "read": 0, "cached": 0, "letters": 3300, "finish": "stop", "asked": "x", "at": 1000}
        rows, p = phone.records({"task": "t", "log": [said, {"tool": "Edit", "args": {"edits": [[1, 2, "x"]]}, "told": "Saved a.kt."}, {"tool": "builds", "args": {}, "told": "e: a.kt:3:4 Unresolved reference 'foo'"},
                                                      {**said, "at": 1200}, {"tool": "job tests", "args": {"hold": 2, "of": 2}, "told": "all hold"}]})
        self.assertEqual([(r["came_of_it"], r["why"]) for r in rows], [("doesn't build", "a name that doesn't exist"), ("tests 2 of 2", "")])
        self.assertEqual(rows[0]["read"], 1000)
        self.assertEqual(round(p.rest), 200)

    def test_saved_things_are_not_done_twice(self):
        import os, tempfile
        from night import saved
        done = []
        with tempfile.TemporaryDirectory() as d, unittest.mock.patch.dict(os.environ, {"NIGHT_SAVED": d}):
            for _ in range(2):
                self.assertEqual(saved.once("build", "a", lambda: done.append(1) or [0, "x"]), [0, "x"])
        self.assertEqual(done, [1])


class FinderTest(unittest.TestCase):
    def setUp(self):
        from night import finder
        from night.repo import Project
        files = {"app/src/main/java/a/Fonts.kt": 'package a\n\nobject Fonts {\n    /** Fonts that match what he types. */\n    fun search(q: String): List<String> {\n        return all.filter { q in it }\n    }\n}\n',
                 "app/src/main/java/a/Board.kt": 'package a\n\nfun board() {\n    Fonts.search("x")\n}\n'}

        class Ws:
            def __init__(self): self.original = files
            def files(self): return list(files)
            def read(self, f): return files[f]
            def clean(self, f): return files.get(f)
        self.finder, self.look = finder, finder.Look(Project(Ws()))

    def test_words_find_code_that_is_on_no_screen(self):
        best = self.look.finder.search(self.finder.wish_words("Show the built in fonts first when I search fonts"))[0][1]
        self.assertEqual(best["name"], "Fonts.search")

    def test_places_have_to_be_read_first(self):
        place = [{"file": "Fonts.kt", "first": 5, "last": 7, "why": "x"}]
        self.assertIn("haven't read", self.look.good(place)[1][0])
        self.assertIn("Board.kt 4", self.look.open("Fonts.search"))
        self.assertEqual(self.look.good(place)[0][0]["file"], "app/src/main/java/a/Fonts.kt")
        self.assertTrue(self.look.known("ui/Fonts.kt 5-7"))
        self.assertFalse(self.look.known("Board.kt 1-4"))
        self.assertIn("nothing called Nothing", self.look.open("Nothing"))


class OwnFaults(unittest.TestCase):
    """What Sema's own checks got wrong in whole runs."""

    def repo(self, files):
        from night.repo import Project

        class Ws:
            def __init__(self): self.original = files
            def files(self): return list(files)
            def read(self, f): return files[f]
            def clean(self, f): return files.get(f)
        return Project(Ws())

    def test_what_was_put_in_front_belongs_to_the_step(self):
        from night import planned
        start = "fun Map() {\n    val a = 1\n\n    Chrome {\n    }\n}"
        now = "fun Map() {\n    val a = 1\n\n    if (folded) {\n        return\n    }\n    Chrome {\n    }\n}"
        ws = type("W", (), {"read": lambda self, f: now})()
        self.assertEqual(planned.places(ws, start, {"file": "A.kt", "lines": "4-5", "alone": True}), [(4, 8)])
        self.assertEqual(planned.places(ws, start, {"file": "A.kt", "lines": "4-5"}), [(7, 8)])

    def test_one_way_in_and_one_way_back_is_right(self):
        both = "fun Map(folded: Boolean, onFold: () -> Unit, onUnfold: () -> Unit) {\n    if (folded) {\n        Pill(onClick = onUnfold)\n        return\n    }\n    Button(onClick = onFold)\n}\n"
        f = "app/src/main/java/a/Map.kt"
        diff = f"+++ b/{f}\n+fun Map(folded: Boolean, onFold: () -> Unit, onUnfold: () -> Unit) {{"
        self.assertEqual(self.repo({f: both}).one_way(diff), [])
        self.assertIn("onFold", "".join(self.repo({f: both.replace("    Button(onClick = onFold)\n", "").replace("onClick = onUnfold", "onClick = onFold")}).one_way(diff)))

    def test_a_number_for_a_new_entry_of_a_list_needs_no_user(self):
        f = "app/src/main/java/a/P.kt"
        text = "object P {\n    const val RED = 0\n    const val GREEN = 1\n    val all = listOf(7, 8)\n}\nfun go() = P.all\nfun b() = go()\n"
        plain = f"+++ b/{f}\n+    const val GREEN = 1"
        self.assertIn("GREEN", "".join(self.repo({f: text}).loose_ends(plain)))
        self.assertEqual(self.repo({f: text}).loose_ends(plain + "\n-    val all = listOf(7)\n+    val all = listOf(7, 8)"), [])

    def test_the_guide_is_read_only_when_asked_for(self):
        from night import guide
        guide.use(None)
        self.assertEqual(guide.add("plan"), "")
        guide.use(["plan"])
        self.assertIn("Change only what he wrote", guide.add("plan"))
        self.assertNotIn("from:", guide.add("plan"))
        self.assertEqual(guide.add("write"), "")
        for part in ("find", "plan", "write", "mend"):
            self.assertTrue(guide.rules(part))
        guide.use(None)


if __name__ == "__main__":
    unittest.main()
