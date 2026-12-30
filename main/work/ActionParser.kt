package com.emilioeh.semachorus.work

/** One structured tool tag parsed from a coding model's reply. */
sealed interface Action {
    data class Write(val path: String, val content: String) : Action
    data class Edit(val path: String, val find: String, val replace: String) : Action
    data class Delete(val path: String) : Action
    data class ListFiles(val path: String = "") : Action
    data class Search(val query: String, val path: String = "") : Action
    data class Read(val path: String, val start: Int = 1, val end: Int = 120) : Action
}

data class ParsedReply(
    val actions: List<Action>,
    val done: Boolean,
    val problems: List<String>,
    /** Edits that name no old text, only the new one. For a file that is being written for the first time, that is the whole file. */
    val whole: List<Action.Write> = emptyList(),
)

/**
 * Parses the XML-like file and lookup tags proven in `trial/sema_trial/actions.py`.
 * Never executes arbitrary shell commands.
 */
object ActionParser {
    private val tokenRegex = Regex(
        """<write\s+path="([^"]+)"\s*>\r?\n?(.*?)\r?\n?</write>""" +
            """|<edit\s+path="([^"]+)"\s*>\s*<find>(.*?)</find>\s*<replace>(.*?)</replace>\s*</edit>""" +
            """|<delete\s+path="([^"]+)"\s*/?>""" +
            """|<list(?:\s+path="([^"]*)")?\s*/?>""" +
            """|<search\s+([^>]*?)\s*/?>""" +
            """|<read\s+([^>]*?)\s*/?>""",
        setOf(RegexOption.DOT_MATCHES_ALL),
    )
    private val editWithoutFind = Regex("""<edit\s+path="([^"]+)"\s*>(.*?)</edit>""", RegexOption.DOT_MATCHES_ALL)
    private val attrRegex = Regex("""(\w+)="([^"]*)"""")
    private val unclosedRegex = Regex("""<(write|edit)\s+path=""")
    private val doneRegex = Regex("""<done\s*/?>""")
    private val fencedRegex = Regex("""^\s*```[\w+-]*\r?\n(.*?)\r?\n?```\s*$""", setOf(RegexOption.DOT_MATCHES_ALL))

    const val LOOKUP_HELP = """To explore the project (read-only):
<list/>
<list path="src"/>
<search query="total"/>
<search query="total" path="src"/>
<read path="index.html" start="1" end="120"/>"""

    const val EDIT_HELP = """You change files only with these tags:
<write path="index.html">
the full text of the file
</write>

<edit path="app.js">
<find>exact old text (must appear once)</find>
<replace>new text</replace>
</edit>

<delete path="old.js"/>

When this step is finished, write <done/>."""

    fun parse(text: String): ParsedReply {
        val actions = mutableListOf<Action>()
        for (m in tokenRegex.findAll(text)) {
            when {
                m.groups[1] != null -> {
                    val path = m.groupValues[1].trim()
                    val body = unfence(m.groupValues[2])
                    val content = if (body.endsWith("\n")) body else "$body\n"
                    actions += Action.Write(path, content)
                }
                m.groups[3] != null -> {
                    actions += Action.Edit(
                        path = m.groupValues[3].trim(),
                        find = trimOuterNewline(m.groupValues[4]),
                        replace = trimOuterNewline(m.groupValues[5]),
                    )
                }
                m.groups[6] != null -> actions += Action.Delete(m.groupValues[6].trim())
                m.groups[8] != null -> {
                    val attrs = parseAttrs(m.groupValues[8])
                    val query = attrs["query"].orEmpty()
                    if (query.isNotEmpty()) actions += Action.Search(query, attrs["path"].orEmpty())
                }
                m.groups[9] != null -> {
                    val attrs = parseAttrs(m.groupValues[9])
                    val path = attrs["path"].orEmpty()
                    if (path.isNotEmpty()) {
                        val start = attrs["start"]?.toIntOrNull()?.coerceAtLeast(1) ?: 1
                        val end = attrs["end"]?.toIntOrNull()?.coerceAtLeast(start) ?: (start + 119)
                        actions += Action.Read(path, start, end)
                    }
                }
                else -> actions += Action.ListFiles(m.groupValues[7].trim())
            }
        }
        val rest = tokenRegex.replace(text, "")
        val problems = mutableListOf<String>()
        if (unclosedRegex.containsMatchIn(rest)) {
            problems += "One write or edit tag was not closed, so that part was ignored. Send it again, complete."
        }
        val whole = editWithoutFind.findAll(rest).map { Action.Write(it.groupValues[1].trim(), unfence(it.groupValues[2].trim().removePrefix("<replace>").removeSuffix("</replace>").trim()) + "\n") }.filter { "<find>" !in it.content }.toList()
        val done = doneRegex.containsMatchIn(rest)
        return ParsedReply(actions, done, problems, whole)
    }

    private fun parseAttrs(raw: String): Map<String, String> =
        attrRegex.findAll(raw).associate { it.groupValues[1] to it.groupValues[2] }

    private fun unfence(body: String): String =
        fencedRegex.matchEntire(body)?.groupValues?.get(1) ?: body

    private fun trimOuterNewline(s: String): String {
        var out = s
        if (out.startsWith("\r\n")) out = out.substring(2)
        else if (out.startsWith("\n")) out = out.substring(1)
        if (out.endsWith("\r\n")) out = out.substring(0, out.length - 2)
        else if (out.endsWith("\n")) out = out.substring(0, out.length - 1)
        return out
    }
}
