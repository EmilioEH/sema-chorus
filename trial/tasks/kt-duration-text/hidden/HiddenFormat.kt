package timer

import trial.check
import trial.same

fun main() {
    check("format below an hour") { same("0:00", formatDuration(0)); same("59:59", formatDuration(3599)); same("5:09", formatDuration(309)) }
    check("format from an hour") { same("1:00:00", formatDuration(3600)); same("1:05:09", formatDuration(3909)); same("26:00:01", formatDuration(93601)) }
    check("format negative") { same("-0:07", formatDuration(-7)); same("-1:01:01", formatDuration(-3661)) }
    check("one more minute still works") { same(120, addMinute(60)); same(86400, addMinute(86390)) }
}
