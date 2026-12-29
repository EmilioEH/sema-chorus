package habits

import trial.check
import trial.same

fun main() {
    check("monday is weekday") { same(false, isWeekend(0)) }
    check("sat and sun are weekend") { same(true, isWeekend(5)); same(true, isWeekend(6)); same(true, isWeekend(12)) }
}
