package intervals

import trial.check
import trial.same

private val three = listOf(Phase("warm up", 10, Kind.OTHER), Phase("work", 40, Kind.WORK), Phase("rest", 20, Kind.REST))

fun main() {
    check("clock basics") { val c = PlanClock(three); same(70, c.totalSeconds); same(Moment(0, three[0], 10, three[1], false), c.at(0)); same(Moment(1, three[1], 39, three[2], false), c.at(11)) }
    check("clock at the edges") { val c = PlanClock(three); same(Moment(1, three[1], 40, three[2], false), c.at(10)); same(Moment(2, three[2], 1, null, false), c.at(69)); same(Moment(3, null, 0, null, true), c.at(70)); same(c.at(70), c.at(999)); same(c.at(0), c.at(-5)) }
    check("skip forward") { val c = PlanClock(three); same(10, c.skipTo(0, 1)); same(50, c.skipTo(10, 1)); same(70, c.skipTo(55, 1)); same(70, c.skipTo(70, 1)) }
    check("skip back") { val c = PlanClock(three); same(10, c.skipTo(13, -1)); same(0, c.skipTo(12, -1)); same(0, c.skipTo(2, -1)); same(0, c.skipTo(9, -1)); same(10, c.skipTo(50, -1)) }
}
