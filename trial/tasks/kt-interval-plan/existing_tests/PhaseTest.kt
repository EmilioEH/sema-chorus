package intervals

import trial.check
import trial.same

fun main() {
    check("default plan") { same(60, defaultPhases.sumOf { it.seconds }) }
}
