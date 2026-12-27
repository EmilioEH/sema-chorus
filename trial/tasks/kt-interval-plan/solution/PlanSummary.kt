package intervals

private fun time(s: Int): String {
    fun two(n: Int) = n.toString().padStart(2, '0')
    return if (s >= 3600) "${s / 3600}:${two(s / 60 % 60)}:${two(s % 60)}" else "${s / 60}:${two(s % 60)}"
}

fun summary(phases: List<Phase>): String {
    fun of(kind: Kind) = phases.filter { it.kind == kind }.sumOf { it.seconds }
    val parts = mutableListOf(if (phases.size == 1) "1 phase" else "${phases.size} phases", "${time(phases.sumOf { it.seconds })} in total")
    if (of(Kind.WORK) > 0) parts += "${time(of(Kind.WORK))} work"
    if (of(Kind.REST) > 0) parts += "${time(of(Kind.REST))} rest"
    return parts.joinToString(", ")
}
