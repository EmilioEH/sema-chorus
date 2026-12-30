"""What everyday words for screens mean, and how this app does the usual things. Facts, looked up by code, so no model has to guess.
Written for apps in general. Nothing here comes from a test."""
import re

WORDS = [
    (r"\bpills?\b", "pill: a very small bar with round ends, about 40 dp high, that shows only a short text or an icon. A tap on it does something"),
    (r"\b(?:fold(?:s|ed|ing)?|collapse[sd]?|collapsing|minimi[sz]e[sd]?|tuck(?:s|ed)?) (?!phone|7|8)|\bfold(?:s|ed)? (?:it|up|away|into|down)\b", "fold, collapse, minimize a part of the screen: a button on it hides what is inside and leaves only something small in its place. A tap on the small thing brings everything back. Nothing is lost"),
    (r"\bremember|\bkeeps? (?:it|that|my)|\bnext time\b", "remember: it is still like that after the app was closed and opened again, so it has to be saved on the phone, not only kept in memory"),
    (r"\bchips?\b", "chip: a small rounded button in a row of choices"),
    (r"\bhandles?\b", "handle: the small dot or bar on the edge of a picked thing that is dragged to change it"),
    (r"\bsheets?\b", "sheet: a panel that slides up from the bottom"),
    (r"\b(?:toggle|switch)\b", "toggle, switch: one control that turns something on and off, and shows which it is"),
    (r"\btoast|\bsnackbar", "toast: a short message at the bottom that goes away by itself"),
    (r"\bbadge", "badge: a tiny mark or number on the corner of an icon"),
    (r"\bdrawer\b", "drawer: a panel that slides in from the side"),
    (r"\bplaceholder|\bhint\b", "placeholder, hint: the pale text in an empty box that says what to write"),
    (r"\bswatch", "swatch: a small spot of color to pick"),
    (r"\bpopup|\bpop[- ]up|\bdialog", "dialog, pop-up: a small window on top of the screen"),
    (r"\bdouble[- ]tap", "double tap: two quick taps on the same spot"),
    (r"\blong[- ]press|\bhold down\b|\bpress and hold", "long press: a finger that stays down about half a second"),
    (r"\bsnap", "snap: a dragged thing jumps to the nearest line or edge when it comes close"),
    (r"\bfaded?\b|\bdim(?:med)?\b", "faded, dimmed: still there, but paler"),
    (r"\bgr[ae]y(?:ed)? out", "grayed out: visible but can't be pressed"),
    (r"\bfull[- ]screen", "full screen: it fills the whole screen, without bars"),
]


def words(request):
    got = [m for rx, m in WORDS if re.search(rx, request, re.I)]
    return "What such words mean in apps:\n" + "\n".join(f"- {m}." for m in got) + "\n" if got else ""


def saving(project, request):
    """One whole example of how this app keeps a setting, when his request is about keeping one."""
    if not re.search(r"\bremember|\bnext time\b|\bkeeps? (?:it|that|my)|\bstays?\b.*\b(?:open|clos|again)|\bsetting", request, re.I):
        return ""
    best = None
    for f in project.kotlin():
        text = project.ws.read(f)
        for m in re.finditer(r"\.put(?:Boolean|String|Int|Float|Long)\(\s*(\w+)\s*,", text):
            lines = text.split("\n")
            at = [n for n, l in enumerate(lines) if re.search(r"\b" + m.group(1) + r"\b", l)]
            if len(at) >= 3 and (best is None or len(at) < len(best[2])):
                best = (f, m.group(1), at, lines)
    if not best:
        return ""
    f, key, at, lines = best
    show = sorted({n for k in at[:4] for n in range(max(0, k - 3), min(len(lines), k + 3))})
    out, last = [], None
    for n in show:
        if last is not None and n != last + 1:
            out.append("  ...")
        out.append(f"{n + 1:>5}\t{lines[n]}")
        last = n
    return f"How this app already keeps a setting, all of it, in {f}:\n" + "\n".join(out[:32]) + "\n"


def icons(project):
    """The names of the icons the app has, so nobody has to look for one."""
    for f in project.kotlin(True):
        m = re.search(r"^(?:internal )?object (\w*Icons?)\b", project.ws.read(f), re.M)
        if m:
            names = [d["name"] for d in project.decls(f) if d["kind"] in ("val", "var") and d["in"].split(".")[-1:] == [m.group(1)]]
            if len(names) >= 5:
                return f"Icons this app has, in {f}, used like {m.group(1)}.{names[0]}: {', '.join(names)}"[:900] + "\n"
    return ""
