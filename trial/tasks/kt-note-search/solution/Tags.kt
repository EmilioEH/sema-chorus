package notes

private val TAG = Regex("""(?<![^\s(])#([\p{L}][\p{L}\p{N}_-]*)""")

fun tagsIn(text: String): Set<String> = TAG.findAll(text).map { it.groupValues[1].lowercase() }.toCollection(LinkedHashSet())

fun tagCounts(notes: List<Note>): List<Pair<String, Int>> =
    notes.flatMap { tagsIn(it.title + "\n" + it.body) }.groupingBy { it }.eachCount().toList()
        .sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first })
