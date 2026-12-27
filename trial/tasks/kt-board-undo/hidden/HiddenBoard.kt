package board

import trial.check
import trial.same

private val a = Note("a", 0, 0)
private val b = Note("b", 5, 5)
private fun start() = Board(listOf(a, b, Arrow("ab", "a", "b"), Note("c", 9, 9), Arrow("ca", "c", "a"), Arrow("cb", "c", "b")))

fun main() {
    check("delete takes its arrows") { same(listOf("b", "c", "cb"), start().with(Delete("a")).items.map { it.id }) }
}
