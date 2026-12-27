package board

import trial.check
import trial.same

fun main() {
    val b = Board().with(Add(Note("a", 0, 0))).with(Add(Note("b", 5, 5)))
    check("add and move") { same(Note("a", 3, 4), b.with(Move("a", 3, 4)).find("a")) }
    check("no doubles") { same(b, b.with(Add(Note("a", 9, 9)))) }
    check("delete") { same(listOf("b"), b.with(Delete("a")).items.map { it.id }) }
}
