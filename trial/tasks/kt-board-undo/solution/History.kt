package board

class History(start: Board, private val limit: Int = 50) {
    var board: Board = start
        private set
    private val past = ArrayDeque<Board>()
    private val future = ArrayDeque<Board>()
    private var drag: Pair<String, Long>? = null
    val canUndo get() = past.isNotEmpty()
    val canRedo get() = future.isNotEmpty()

    fun apply(edit: Edit, atMillis: Long): Board {
        val next = board.with(edit)
        if (next == board) return board
        future.clear()
        val d = drag
        if (edit is Move && d != null && d.first == edit.id && atMillis - d.second <= 500) {
            if (next == past.last()) { past.removeLast(); drag = null } else drag = edit.id to atMillis
        } else {
            past.addLast(board)
            if (past.size > limit) past.removeFirst()
            drag = if (edit is Move) edit.id to atMillis else null
        }
        board = next
        return board
    }

    fun undo(): Board { drag = null; if (canUndo) { future.addLast(board); board = past.removeLast() }; return board }
    fun redo(): Board { drag = null; if (canRedo) { past.addLast(board); board = future.removeLast() }; return board }
}
