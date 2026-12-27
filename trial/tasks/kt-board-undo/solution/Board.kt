package board

sealed interface Item { val id: String }
data class Note(override val id: String, val x: Int, val y: Int, val text: String = "") : Item
data class Arrow(override val id: String, val from: String, val to: String) : Item

sealed interface Edit
data class Add(val item: Item) : Edit
data class Move(val id: String, val x: Int, val y: Int) : Edit
data class Write(val id: String, val text: String) : Edit
data class Delete(val id: String) : Edit

/** A board never changes. An edit gives a new board. The last item is drawn on top. */
data class Board(val items: List<Item> = emptyList()) {
    fun find(id: String): Item? = items.firstOrNull { it.id == id }

    fun with(edit: Edit): Board = when (edit) {
        is Add -> if (find(edit.item.id) != null) this else copy(items = items + edit.item)
        is Move -> change(edit.id) { it.copy(x = edit.x, y = edit.y) }
        is Write -> change(edit.id) { it.copy(text = edit.text) }
        is Delete -> copy(items = items.filter { it.id != edit.id && !(it is Arrow && (it.from == edit.id || it.to == edit.id)) })
    }

    private fun change(id: String, how: (Note) -> Note): Board =
        copy(items = items.map { if (it is Note && it.id == id) how(it) else it })
}
