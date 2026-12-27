package notes

import trial.check
import trial.same

fun main() {
    val a = Note(1, "Paint the fence", "white, two coats", 10)
    val b = Note(2, "Shopping", "milk and paint", 20)
    check("one word") { same(listOf(1), search(listOf(a, b), "fence").map { it.id }) }
    check("nothing found") { same(emptyList<Int>(), search(listOf(a, b), "zebra").map { it.id }) }
}
