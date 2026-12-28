package habits

/** Day 0 is Monday, so mod 7 == 5 is Saturday and 6 is Sunday. */
fun isWeekend(day: Int): Boolean {
    if (day < 0) return false
    val dow = day % 7
    return dow == 5 || dow == 6
}
