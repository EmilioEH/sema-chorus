package budget

import trial.check
import trial.same
import trial.yes

fun main() {
    check("equal split exact") { same(mapOf("a" to 500, "b" to 500), equalSplit(1000, listOf("a", "b"))) }
    check("equal split remainder goes first") { same(mapOf("a" to 334, "b" to 333, "c" to 333), equalSplit(1000, listOf("a", "b", "c"))) }
    check("equal split zero and two pennies") { same(mapOf("a" to 1, "b" to 1, "c" to 0), equalSplit(2, listOf("a", "b", "c"))) }
    check("equal split invalid inputs") {
        same(emptyMap<String, Int>(), equalSplit(100, emptyList()))
        same(emptyMap<String, Int>(), equalSplit(-1, listOf("a")))
    }
    check("equal split duplicates throw") {
        var threw = false
        try { equalSplit(100, listOf("a", "a")) } catch (_: IllegalArgumentException) { threw = true }
        yes(threw, "expected IllegalArgumentException for duplicate names")
    }
    check("weighted split exact") { same(mapOf("a" to 250, "b" to 750), weightedSplit(1000, linkedMapOf("a" to 1, "b" to 3))) }
    check("weighted split largest remainder wins") {
        same(mapOf("a" to 334, "b" to 333, "c" to 333), weightedSplit(1000, linkedMapOf("a" to 1, "b" to 1, "c" to 1)))
        same(mapOf("a" to 17, "b" to 83), weightedSplit(100, linkedMapOf("a" to 1, "b" to 5)))
        same(mapOf("a" to 14, "b" to 29, "c" to 57), weightedSplit(100, linkedMapOf("a" to 1, "b" to 2, "c" to 4)))
    }
    check("weighted split invalid") {
        same(emptyMap<String, Int>(), weightedSplit(100, emptyMap()))
        same(emptyMap<String, Int>(), weightedSplit(100, mapOf("a" to 0, "b" to 2)))
        same(emptyMap<String, Int>(), weightedSplit(-5, mapOf("a" to 1)))
    }
    check("net balances sum to zero") {
        val people = listOf("a", "b", "c")
        val bal = netBalances(listOf(Expense("a", 1000, people), Expense("b", 400, listOf("a", "b"))), people)
        same(mapOf("a" to 466, "b" to -133, "c" to -333), bal)
        same(0, bal.values.sum())
    }
    check("net balances skips bad expenses") {
        val people = listOf("a", "b")
        val bal = netBalances(listOf(Expense("x", 500, people), Expense("a", 0, people), Expense("a", 500, emptyList()), Expense("a", 500, listOf("a", "z"))), people)
        same(mapOf("a" to 0, "b" to 0), bal)
        same(true, formatCents(1205) == "$12.05")
    }
}
