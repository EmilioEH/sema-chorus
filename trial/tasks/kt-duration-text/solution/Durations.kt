package timer

private fun two(n: Int) = n.toString().padStart(2, '0')

fun formatDuration(totalSeconds: Int): String {
    val t = kotlin.math.abs(totalSeconds)
    val h = t / 3600; val m = t / 60 % 60; val s = t % 60
    return (if (totalSeconds < 0) "-" else "") + if (h > 0) "$h:${two(m)}:${two(s)}" else "$m:${two(s)}"
}

private val clock = Regex("""(?:(\d+):([0-5]\d)|(\d+)):([0-5]\d)""")
private val letters = Regex("""(?:(\d+)\s*h)?\s*(?:(\d+)\s*m)?\s*(?:(\d+)\s*s)?""", RegexOption.IGNORE_CASE)

fun parseDuration(text: String): Int? {
    val t = text.trim()
    if (t.isEmpty()) return null
    if (t.all { it in '0'..'9' }) return t.toIntOrNull()?.times(60)
    fun MatchResult.n(i: Int) = groupValues[i].toIntOrNull() ?: 0
    clock.matchEntire(t)?.let { return it.n(1) * 3600 + it.n(2) * 60 + it.n(3) * 60 + it.n(4) }
    letters.matchEntire(t)?.let { return it.n(1) * 3600 + it.n(2) * 60 + it.n(3) }
    return null
}

fun speakDuration(totalSeconds: Int): String {
    fun part(n: Int, word: String) = if (n == 0) null else "$n $word${if (n == 1) "" else "s"}"
    return listOfNotNull(part(totalSeconds / 3600, "hour"), part(totalSeconds / 60 % 60, "minute"), part(totalSeconds % 60, "second"))
        .joinToString(" ").ifEmpty { "0 seconds" }
}

fun addMinute(totalSeconds: Int): Int = minOf(totalSeconds + 60, 24 * 60 * 60)
