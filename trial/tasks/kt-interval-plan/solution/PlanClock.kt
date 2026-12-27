package intervals

data class Moment(val index: Int, val phase: Phase?, val left: Int, val next: Phase?, val done: Boolean)

class PlanClock(private val phases: List<Phase>) {
    private val starts = phases.runningFold(0) { sum, p -> sum + p.seconds }
    val totalSeconds: Int = starts.last()

    fun at(second: Int): Moment {
        val s = maxOf(0, second)
        val i = phases.indices.firstOrNull { s < starts[it + 1] } ?: return Moment(phases.size, null, 0, null, true)
        return Moment(i, phases[i], starts[i + 1] - s, phases.getOrNull(i + 1), false)
    }

    fun skipTo(second: Int, by: Int): Int {
        val s = second.coerceIn(0, totalSeconds); val i = at(s).index
        if (by > 0) return starts[minOf(i + 1, phases.size)]
        return if (s - starts[i] < 3) starts[maxOf(0, i - 1)] else starts[i]
    }
}
