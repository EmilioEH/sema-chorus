"""The guide: short rules from Sema's own mistakes, read before each kind of work. The text is guide.md, so that he can change it without code."""
import pathlib
import re

ON = set()  # which parts are read


def use(what):
    """what: True for all of it, a list of parts, or nothing."""
    ON.clear()
    ON.update({"find", "plan", "write", "mend"} if what is True else what or ())


def rules(part, text=None):
    text = text if text is not None else (pathlib.Path(__file__).parent / "guide.md").read_text()
    m = re.search(rf"^## {part}\n(.*?)(?=^## |\Z)", text, re.M | re.S)
    return [re.sub(r"\s*\bfrom: [^\n]*$", "", r).strip() for r in re.findall(r"^- (.+)$", m[1], re.M)] if m else []


def add(part):
    got = rules(part) if part in ON else []
    return "\n\nThese rules come from mistakes that were made before. Keep to them every time:\n" + "\n".join("- " + r for r in got) if got else ""
