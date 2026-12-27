package intervals

import trial.check
import trial.same

private fun phases(t: String) = (parsePlan(t) as? Plan ?: throw AssertionError("not a plan: ${parsePlan(t)}")).phases
private fun bad(t: String, line: Int, message: String) = same<PlanResult>(PlanError(line, message), parsePlan(t), t.replace("\n", " / "))

fun main() {
    check("simple lines") { same(listOf(Phase("warm up", 300, Kind.OTHER), Phase("work", 40, Kind.WORK), Phase("Long Rest", 90, Kind.REST)), phases("warm up 5m\nwork 40s\n  Long Rest 1m30s  ")) }
    check("kind needs the whole word") { same(listOf(Kind.OTHER, Kind.OTHER, Kind.WORK), phases("wrestle 5s\nhomework 5s\nhard WORK set 5s").map { it.kind }) }
    check("comments and empty lines") { same(1, phases("// my plan\n\n   \nwork 5s\n  // done").size) }
    check("repeat") { same(listOf("work", "rest", "work", "rest", "cool down"), phases("repeat 2\n  work 40s\n  rest 20s\nend\ncool down 1m").map { it.name }) }
    check("repeat inside repeat") { same("aabaabc".map { it.toString() }, phases("repeat 2\nrepeat 2\na 1s\nend\nb 1s\nend\nc 1s").map { it.name }) }
    check("no time") { bad("work 40s\nrest", 2, "no time"); bad("work 40", 1, "no time"); bad("40s", 1, "no time") }
    check("time is zero") { bad("work 0s", 1, "time is zero"); bad("work 1s\nrest 0m0s", 2, "time is zero") }
    check("bad repeat") { for (r in listOf("repeat", "repeat x", "repeat 0", "repeat 100", "repeat -1")) bad("$r\nwork 1s\nend", 1, "bad repeat") }
    check("end without repeat") { bad("work 1s\nend", 2, "end without repeat") }
    check("repeat without end") { bad("repeat 2\nwork 1s", 1, "repeat without end"); bad("repeat 2\nrepeat 3\nwork 1s\n", 2, "repeat without end") }
    check("empty plan") { bad("", 1, "empty plan"); bad("// nothing\n", 1, "empty plan"); bad("repeat 2\nend", 1, "empty plan") }
    check("first mistake wins") { bad("work\nend", 1, "no time"); bad("end\nwork", 1, "end without repeat") }
}
