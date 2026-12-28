package habits

/** Day 0 is Monday, so mod 7 == 5 is Saturday and 6 is Sunday. */
fun isWeekend(day: Int): Boolean {
    if (day < 0) return false
    val dow = day % 7
    return dow == 5 || dow == 6
}

fun currentStreak(completedDays: Set<Int>, today: Int, pauseWeekends: Boolean = false): Int {
    if (completedDays.isEmpty() || today < 0) return 0
    val days = completedDays.filter { it in 0..today }.toSet()
    if (days.isEmpty()) return 0
    var d = today
    if (d !in days) {
        if (!pauseWeekends || !isWeekend(d)) return 0
        while (d >= 0 && isWeekend(d) && d !in days) d--
    }
    var count = 0
    while (d >= 0) {
        if (d in days) {
            count++
            d--
        } else if (pauseWeekends && isWeekend(d)) {
            d--
        } else {
            break
        }
    }
    return count
}

fun longestStreak(completedDays: List<Int>, pauseWeekends: Boolean = false): Int {
    val days = completedDays.filter { it >= 0 }.toSortedSet()
    if (days.isEmpty()) return 0
    var best = 0
    var run = 0
    var prev = -1
    for (d in days) {
        if (prev < 0) {
            run = 1
        } else {
            var bridged = true
            for (gap in (prev + 1) until d) {
                if (!(pauseWeekends && isWeekend(gap))) {
                    bridged = false
                    break
                }
            }
            run = if (bridged) run + 1 else 1
        }
        if (run > best) best = run
        prev = d
    }
    return best
}
