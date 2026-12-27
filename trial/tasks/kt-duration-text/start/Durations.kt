package timer

/** Writes seconds as m:ss. */
fun formatDuration(totalSeconds: Int): String {
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "$minutes:${seconds.toString().padStart(2, '0')}"
}

/** The "+1 min" button. A timer never goes past 24 hours. */
fun addMinute(totalSeconds: Int): Int = minOf(totalSeconds + 60, 24 * 60 * 60)
