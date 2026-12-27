package notes

private val PART = Regex("""(-?)(?:"([^"]*)(?:"|$)|(\S+))""")

fun search(notes: List<Note>, query: String): List<Note> {
    val want = mutableListOf<String>(); val not = mutableListOf<String>()
    val wantTags = mutableListOf<String>(); val notTags = mutableListOf<String>()
    for (m in PART.findAll(query)) {
        val minus = m.groupValues[1] == "-"
        val quoted = m.groupValues[2]; val word = m.groupValues[3]
        when {
            quoted.isNotBlank() -> (if (minus) not else want) += quoted
            word.startsWith("#") && word.length > 1 -> (if (minus) notTags else wantTags) += word.drop(1).lowercase()
            word.isNotEmpty() && word != "-" -> (if (minus) not else want) += word
        }
    }
    fun Note.has(w: String) = title.contains(w, true) || body.contains(w, true)
    fun Note.tags() = tagsIn(title + "\n" + body)
    return notes.filter { n -> want.all { n.has(it) } && not.none { n.has(it) } && n.tags().let { t -> t.containsAll(wantTags) && notTags.none { it in t } } }
        .sortedWith(compareByDescending<Note> { n -> want.any { n.title.contains(it, true) } }.thenByDescending { it.pinned }.thenByDescending { it.updated })
}
