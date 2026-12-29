package habits

import trial.check
import trial.same

fun main() {
    check("current empty and negative") {
        same(0, currentStreak(emptySet(), 10))
        same(0, currentStreak(setOf(-1, -2), 0))
        same(0, currentStreak(setOf(0, 1), -1))
    }
    check("current basic consecutive") {
        same(3, currentStreak(setOf(2, 3, 4), 4))
        same(1, currentStreak(setOf(0, 2, 4), 4))
    }
    check("current missing today returns zero") {
        same(0, currentStreak(setOf(1, 2, 3), 4))
    }
    check("current ignores future days") {
        same(2, currentStreak(setOf(2, 3, 5, 6), 3))
    }
    check("current weekend pause bridges missed sat sun") {
        // 3=Thu, 4=Fri, 5=Sat(skip), 6=Sun(skip), 7=Mon
        same(3, currentStreak(setOf(3, 4, 7), 7, pauseWeekends = true))
        same(1, currentStreak(setOf(3, 4, 7), 7, pauseWeekends = false))
    }
    check("current weekend pause counts completed weekend") {
        // 4=Fri, 5=Sat(done), 6=Sun(skip), 7=Mon
        same(3, currentStreak(setOf(4, 5, 7), 7, pauseWeekends = true))
    }
    check("current on weekend day with pause") {
        // today=6 (Sun), not done, Fri=4 and Thu=3 done
        same(2, currentStreak(setOf(3, 4), 6, pauseWeekends = true))
        same(0, currentStreak(setOf(3, 4), 6, pauseWeekends = false))
    }
    check("longest unsorted and duplicates") {
        same(0, longestStreak(emptyList()))
        same(4, longestStreak(listOf(10, 2, 3, 2, 4, 5, 11, -3)))
    }
    check("longest weekend pause bridges multiple weeks") {
        // Week 1 Mon-Fri (0..4), skip 5,6, Week 2 Mon-Tue (7,8) = 7 days
        same(7, longestStreak(listOf(0, 1, 2, 3, 4, 7, 8, 20), pauseWeekends = true))
        same(5, longestStreak(listOf(0, 1, 2, 3, 4, 7, 8, 20), pauseWeekends = false))
    }
    check("longest weekday gap still breaks") {
        // Missing Fri (4) between Thu (3) and Mon (7)
        same(2, longestStreak(listOf(2, 3, 7, 8), pauseWeekends = true))
    }
}
