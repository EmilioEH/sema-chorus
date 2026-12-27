package timer

import trial.check
import trial.same

fun main() {
    check("speak") { same("1 hour 5 minutes", speakDuration(3900)); same("1 minute 1 second", speakDuration(61)); same("45 seconds", speakDuration(45)); same("2 hours", speakDuration(7200)); same("0 seconds", speakDuration(0)); same("1 hour 1 second", speakDuration(3601)) }
}
