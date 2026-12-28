package queue

import trial.check
import trial.same

fun main() {
    check("status values") { same(5, Status.values().size) }
    check("task copy") {
        val t = Task("a", "repo1", 1, Status.PENDING)
        same(Status.RUNNING, t.copy(status = Status.RUNNING).status)
    }
}
