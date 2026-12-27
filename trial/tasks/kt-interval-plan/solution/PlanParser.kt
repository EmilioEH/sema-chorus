package intervals

sealed interface PlanResult
data class Plan(val phases: List<Phase>) : PlanResult
data class PlanError(val line: Int, val message: String) : PlanResult

private val LINE = Regex("""(.*\S)\s+(?:(\d+)m)?(?:(\d+)s)?""")

fun parsePlan(text: String): PlanResult {
    class Block(val times: Int, val line: Int) { val phases = mutableListOf<Phase>() }
    val stack = ArrayDeque(listOf(Block(1, 0)))
    text.lines().forEachIndexed { i, raw ->
        val n = i + 1; val t = raw.trim()
        if (t.isEmpty() || t.startsWith("//")) return@forEachIndexed
        val words = t.split(Regex("\\s+"))
        when {
            words[0] == "repeat" && (words.size == 1 || LINE.matchEntire(t)?.let { it.groupValues[2] + it.groupValues[3] }.isNullOrEmpty()) -> {
                val times = words.getOrNull(1)?.toIntOrNull()
                if (words.size != 2 || times == null || times !in 1..99) return PlanError(n, "bad repeat")
                stack.addLast(Block(times, n))
            }
            t == "end" -> {
                if (stack.size == 1) return PlanError(n, "end without repeat")
                val b = stack.removeLast(); repeat(b.times) { stack.last().phases += b.phases }
            }
            else -> {
                val m = LINE.matchEntire(t)
                if (m == null || (m.groupValues[2] + m.groupValues[3]).isEmpty()) return PlanError(n, "no time")
                val seconds = (m.groupValues[2].toIntOrNull() ?: 0) * 60 + (m.groupValues[3].toIntOrNull() ?: 0)
                if (seconds == 0) return PlanError(n, "time is zero")
                val name = m.groupValues[1]; val low = name.lowercase().split(Regex("[^\\p{L}\\p{N}]+"))
                stack.last().phases += Phase(name, seconds, if ("rest" in low) Kind.REST else if ("work" in low) Kind.WORK else Kind.OTHER)
            }
        }
    }
    if (stack.size > 1) return PlanError(stack.last().line, "repeat without end")
    return if (stack.last().phases.isEmpty()) PlanError(1, "empty plan") else Plan(stack.last().phases)
}
