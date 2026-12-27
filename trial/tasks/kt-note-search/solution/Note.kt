package notes

data class Note(
    val id: Int,
    val title: String,
    val body: String,
    val updated: Long,
    val pinned: Boolean = false,
)
