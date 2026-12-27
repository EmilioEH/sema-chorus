My whiteboard app needs undo and redo. Keep the package `board`. `Board.kt` has the items and the edits. Please add a class `History` in a new file `History.kt`:

```kotlin
class History(start: Board, private val limit: Int = 50) {
    val board: Board          // the board as it is now
    val canUndo: Boolean
    val canRedo: Boolean
    fun apply(edit: Edit, atMillis: Long): Board
    fun undo(): Board
    fun redo(): Board
}
```

- `apply` changes the board with `board.with(edit)` and remembers it for undo. A new edit forgets everything that could be redone.
- An edit that changes nothing (the new board is equal to the old one) is not remembered and does not clear redo.
- **Dragging counts as one step.** A `Move` of the same item within 500 milliseconds of the last `Move` of that item is joined with it, so one undo puts the item back where the drag began. The 500 milliseconds count from the last move, so a long drag is still one step. Any other edit, an undo or a redo in between ends the drag.
- If a drag ends exactly where it began, it leaves nothing to undo.
- At most `limit` steps are kept. The oldest are forgotten first.
- `undo` and `redo` do nothing when there is nothing to undo or redo.

Also fix a bug in `Board.kt`: `Delete` leaves behind the arrows (`Arrow`) that point from or to the deleted item. They must go too. Undoing the delete brings back the item and its arrows in the same order as before.
