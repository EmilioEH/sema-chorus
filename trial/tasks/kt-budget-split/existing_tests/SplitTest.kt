package budget

import trial.check
import trial.same

fun main() {
    check("format cents positive") { same("$12.05", formatCents(1205)) }
    check("format cents negative") { same("-$0.07", formatCents(-7)) }
}
