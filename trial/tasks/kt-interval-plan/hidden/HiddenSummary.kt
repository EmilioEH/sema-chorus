package intervals

import trial.check
import trial.same

private fun phases(t: String) = (parsePlan(t) as? Plan ?: throw AssertionError("not a plan: ${parsePlan(t)}")).phases
private val three = listOf(Phase("warm up", 10, Kind.OTHER), Phase("work", 40, Kind.WORK), Phase("rest", 20, Kind.REST))

fun main() {
    check("summary") { same("3 phases, 1:10 in total, 0:40 work, 0:20 rest", summary(three)); same("1 phase, 1:00:05 in total", summary(listOf(Phase("walk", 3605, Kind.OTHER)))); same("2 phases, 1:30 in total, 1:30 work", summary(listOf(Phase("work", 30, Kind.WORK), Phase("work", 60, Kind.WORK)))) }
}
