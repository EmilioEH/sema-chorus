"""A second pair of eyes: reads the request, the change and what the app really showed, and says what is missing."""
from . import model as M

SCHEMA = {"type": "object", "additionalProperties": False, "required": ["he_would_see", "missing"], "properties": {
    "he_would_see": {"type": "string"},
    "missing": {"type": "array", "maxItems": 4, "items": {"type": "string"}}}}

ASK = """Emilio asked for a change to his Android app, in his own words:
{request}

A programmer says it is done: {summary}

The whole change:
{diff}

What the app showed when it was used after the change:
{seen}

Go through it as Emilio. What would he try first, and what would he see? Then: is each thing he asked for really there, and was it seen working above? Look also for what the change broke.
Answer as JSON. In "he_would_see", say in two sentences what happens when he tries it. In "missing", list only real problems: something he asked for that is absent, doesn't work, or was never tried in the app. Leave it empty when everything he asked for was seen working. Don't ask for extras he didn't mention."""


def reviewer(llm):
    def look(t, summary):
        r = llm.chat([{"role": "user", "content": ASK.format(request=t.task["request"], summary=summary[:600], diff=t.change()[:12000],
                                                             seen=(t.used_app or ("", "(it was never used)"))[1][:9000])}],
                     max_tokens=900, think=3000, schema=SCHEMA, role="reviewer", temperature=0.6)
        d = M.load(r["content"]) or {}
        return "\n".join("- " + str(m) for m in (d.get("missing") or []) if str(m).strip())
    return look
