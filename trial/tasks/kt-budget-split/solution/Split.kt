package budget

data class Expense(val payer: String, val totalCents: Int, val among: List<String>)

fun formatCents(cents: Int): String {
    val sign = if (cents < 0) "-" else ""
    val abs = if (cents < 0) -cents else cents
    return "$sign" + "$" + "${abs / 100}.${(abs % 100).toString().padStart(2, '0')}"
}

fun equalSplit(totalCents: Int, people: List<String>): Map<String, Int> {
    if (people.isEmpty() || totalCents < 0) return emptyMap()
    if (people.toSet().size != people.size) throw IllegalArgumentException("duplicate people")
    val base = totalCents / people.size
    val rem = totalCents % people.size
    val out = linkedMapOf<String, Int>()
    people.forEachIndexed { i, name ->
        out[name] = base + if (i < rem) 1 else 0
    }
    return out
}

fun weightedSplit(totalCents: Int, weights: Map<String, Int>): Map<String, Int> {
    if (weights.isEmpty() || totalCents < 0 || weights.values.any { it <= 0 }) return emptyMap()
    val sumW = weights.values.sumOf { it.toLong() }
    val entries = weights.entries.toList()
    val shares = LongArray(entries.size)
    val rems = LongArray(entries.size)
    var assigned = 0L
    entries.forEachIndexed { i, (_, w) ->
        val num = totalCents.toLong() * w.toLong()
        shares[i] = num / sumW
        rems[i] = num % sumW
        assigned += shares[i]
    }
    val leftover = (totalCents.toLong() - assigned).toInt()
    val order = entries.indices.sortedWith(compareByDescending<Int> { rems[it] }.thenBy { it })
    for (k in 0 until leftover) {
        shares[order[k]] += 1L
    }
    val out = linkedMapOf<String, Int>()
    entries.forEachIndexed { i, (name, _) -> out[name] = shares[i].toInt() }
    return out
}

fun netBalances(expenses: List<Expense>, people: List<String>): Map<String, Int> {
    val allowed = people.toSet()
    val balances = linkedMapOf<String, Int>()
    for (p in people) balances[p] = 0
    for (e in expenses) {
        if (e.totalCents <= 0 || e.among.isEmpty()) continue
        if (e.payer !in allowed || e.among.any { it !in allowed }) continue
        val shares = equalSplit(e.totalCents, e.among)
        balances[e.payer] = balances.getValue(e.payer) + e.totalCents
        for ((person, owe) in shares) {
            balances[person] = balances.getValue(person) - owe
        }
    }
    return balances
}
