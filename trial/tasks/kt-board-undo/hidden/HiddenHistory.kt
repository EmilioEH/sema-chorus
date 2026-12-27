package board

import trial.check
import trial.same

private val a = Note("a", 0, 0)
private val b = Note("b", 5, 5)
private fun start() = Board(listOf(a, b, Arrow("ab", "a", "b"), Note("c", 9, 9), Arrow("ca", "c", "a"), Arrow("cb", "c", "b")))
private fun History.at(id: String) = (board.find(id) as Note).let { it.x to it.y }

fun main() {
    check("undo and redo") { val h = History(Board()); h.apply(Add(a), 0); h.apply(Add(b), 10); same(Board(listOf(a)), h.undo()); same(Board(), h.undo()); same(Board(listOf(a)), h.redo()); same(Board(listOf(a, b)), h.redo()) }
    check("can undo and can redo") { val h = History(Board()); same(false to false, h.canUndo to h.canRedo); h.apply(Add(a), 0); same(true to false, h.canUndo to h.canRedo); h.undo(); same(false to true, h.canUndo to h.canRedo) }
    check("nothing to undo") { val h = History(start()); same(start(), h.undo()); same(start(), h.redo()) }
    check("a new edit forgets redo") { val h = History(Board()); h.apply(Add(a), 0); h.undo(); h.apply(Add(b), 1); same(false, h.canRedo); same(Board(listOf(b)), h.redo()) }
    check("an edit without effect") { val h = History(Board()); h.apply(Add(a), 0); h.apply(Add(b), 1); h.undo(); h.apply(Move("zzz", 1, 1), 2); h.apply(Write("a", ""), 3); same(true, h.canRedo); h.undo(); same(false, h.canUndo) }
    check("a drag is one step") { val h = History(start()); for (i in 1..10) h.apply(Move("a", i, i), i * 400L); same(10 to 10, h.at("a")); h.undo(); same(0 to 0, h.at("a")); same(false, h.canUndo); h.redo(); same(10 to 10, h.at("a")) }
    check("a pause makes two steps") { val h = History(start()); h.apply(Move("a", 1, 1), 0); h.apply(Move("a", 2, 2), 501); h.undo(); same(1 to 1, h.at("a")); h.undo(); same(0 to 0, h.at("a")) }
    check("exactly 500 is still one step") { val h = History(start()); h.apply(Move("a", 1, 1), 0); h.apply(Move("a", 2, 2), 500); h.undo(); same(0 to 0, h.at("a")) }
    check("two items are two steps") { val h = History(start()); h.apply(Move("a", 1, 1), 0); h.apply(Move("b", 2, 2), 10); h.apply(Move("a", 3, 3), 20); h.undo(); same(1 to 1, h.at("a")); same(2 to 2, h.at("b")) }
    check("other edits end a drag") { val h = History(start()); h.apply(Move("a", 1, 1), 0); h.apply(Write("a", "hi"), 10); h.apply(Move("a", 2, 2), 20); h.undo(); same(1 to 1, h.at("a")); h.undo(); h.undo(); same(0 to 0, h.at("a")) }
    check("undo ends a drag") { val h = History(start()); h.apply(Move("a", 1, 1), 0); h.apply(Move("b", 1, 1), 10); h.undo(); h.apply(Move("a", 2, 2), 20); h.undo(); same(1 to 1, h.at("a")) }
    check("a drag back to the start") { val h = History(start()); h.apply(Move("a", 1, 1), 0); h.apply(Move("a", 0, 0), 100); same(false, h.canUndo); same(start(), h.board) }
    check("limit") { val h = History(Board(), 3); for (i in 1..5) h.apply(Add(Note("n$i", i, i)), i * 1000L); repeat(9) { h.undo() }; same(listOf("n1", "n2"), h.board.items.map { it.id }); same(false, h.canUndo); repeat(3) { h.redo() }; same(5, h.board.items.size) }
    check("undo a delete keeps the order") { val h = History(start()); h.apply(Delete("a"), 0); h.undo(); same(start(), h.board) }
}
