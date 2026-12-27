package notes

import trial.check
import trial.same

private val all = listOf(
    Note(1, "Fence", "Buy red paint and a brush #garden #to-do", 10),
    Note(2, "Paint colours", "The red one, not the paint from last year", 20),
    Note(3, "Garden plan", "Tomatoes (#garden) and #Herbs", 30, pinned = true),
    Note(4, "C#sharp course", "chapter #1 and #2, see mail#work", 40),
    Note(5, "Weekend", "paint red chairs #gardening", 50),
)

private fun ids(q: String) = search(all, q).map { it.id }

fun main() {
    check("all words, any order") { same(setOf(1, 2, 5), ids("paint RED").toSet()) }
    check("part of a word") { same(listOf(3), ids("tomat")) }
    check("quoted words") { same(listOf(1), ids("\"red paint\"")); same(listOf(1), ids("brush \"RED paint\"")) }
    check("open quote") { same(listOf(5), ids("\"paint red")) }
    check("exact tag") { same(setOf(1, 3), ids("#garden").toSet()); same(listOf(3), ids("#HERBS")) }
    check("leave out") { same(setOf(2, 5), ids("paint -#garden").toSet()); same(setOf(2, 5), ids("red -\"red paint\"").toSet()); same(setOf(3, 4), ids("-paint").toSet()); same(5, ids("-").size) }
    check("empty query, order") { same(listOf(3, 5, 4, 2, 1), ids("  ")) }
    check("title matches first") { same(listOf(2, 5, 1), ids("paint")); same(listOf(3, 5, 1), ids("garden")) }
    check("tag words do not count as title") { same(listOf(3, 1), ids("#garden")) }
}
