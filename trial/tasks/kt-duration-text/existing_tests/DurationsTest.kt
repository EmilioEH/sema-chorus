package timer

import trial.check
import trial.same

fun main() {
    check("short times") { same("5:09", formatDuration(309)); same("0:07", formatDuration(7)) }
    check("one more minute") { same(120, addMinute(60)); same(86400, addMinute(86390)) }
}
