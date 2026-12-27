package notes

/** Notes that contain the query, newest first. */
fun search(notes: List<Note>, query: String): List<Note> =
    notes.filter { it.title.contains(query, ignoreCase = true) || it.body.contains(query, ignoreCase = true) }
        .sortedByDescending { it.updated }
