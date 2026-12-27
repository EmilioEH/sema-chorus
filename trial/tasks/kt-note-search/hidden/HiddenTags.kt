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

fun main() {
    check("tags found") { same(listOf("garden", "to-do"), tagsIn("#garden x #To-Do\n#garden").toList()); same(listOf("a_1", "b"), tagsIn("(#a_1)\n#b.").toList()) }
    check("not tags") { same(emptyList<String>(), tagsIn("C#sharp #1 # x mail#work ##").toList()) }
    check("tag counts") { same(listOf("garden" to 2, "gardening" to 1, "herbs" to 1, "to-do" to 1), tagCounts(all)) }
    check("a tag twice in one note counts once") { same(listOf("a" to 1), tagCounts(listOf(Note(1, "#a", "#A", 1)))) }
}
