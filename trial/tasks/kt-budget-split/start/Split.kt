package budget

data class Expense(val payer: String, val totalCents: Int, val among: List<String>)

fun formatCents(cents: Int): String {
    val sign = if (cents < 0) "-" else ""
    val abs = if (cents < 0) -cents else cents
    return "$sign" + "$" + "${abs / 100}.${(abs % 100).toString().padStart(2, '0')}"
}
