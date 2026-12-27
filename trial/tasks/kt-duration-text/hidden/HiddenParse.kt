package timer

import trial.check
import trial.same

fun main() {
    check("parse clock") { same(309, parseDuration("5:09")); same(3909, parseDuration("1:05:09")); same(5400, parseDuration(" 90:00 ")); same(7, parseDuration("0:07")) }
    check("parse bad clock") { for (t in listOf("5:9", "5:60", "1:5:09", "1:60:00", ":30", "5:", "1:2:3:4", "5:009")) same(null, parseDuration(t), t) }
    check("parse letters") { same(3909, parseDuration("1h 5m 9s")); same(3909, parseDuration("1H5M9S")); same(5400, parseDuration("90m")); same(7200, parseDuration("2 h")); same(45, parseDuration("45s")); same(3605, parseDuration("1h 5s")) }
    check("parse bad letters") { for (t in listOf("5m 1h", "5m 5m", "h", "5x", "5m9", "m5", "1h, 5m")) same(null, parseDuration(t), t) }
    check("parse plain number") { same(1500, parseDuration("25")); same(0, parseDuration("0")) }
    check("parse nonsense") { for (t in listOf("", "   ", "-5", "-5:00", "abc", "1.5", "5 5")) same(null, parseDuration(t), "'$t'") }
}
