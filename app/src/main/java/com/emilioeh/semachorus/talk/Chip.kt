package com.emilioeh.semachorus.talk

/**
 * Where the model runs. The AI chip reads about ten times as fast as the processor, but it is the newest and least
 * tried part of the engine. So it first has to get a few questions right, and when it fails, the processor takes over:
 * slower, and it always worked on the Fold 8.
 *
 * [notes] outlives the app. The key holds the build and the model, so a new build tries the chip again.
 */
class Chip(private val key: String, private val notes: Notes) {
    interface Notes { fun get(key: String): String?; fun set(key: String, value: String?) }

    /** Why the processor does it now, in words for the user. Null when the chip may do it. */
    val why get() = notes.get("$key why")
    val tested get() = notes.get("$key tested") != null
    private var falls get() = notes.get("$key falls")?.toIntOrNull() ?: 0; set(v) = notes.set("$key falls", v.takeIf { it > 0 }?.toString())

    fun passed() = notes.set("$key tested", "yes")
    fun off(why: String) = notes.set("$key why", why)
    /** The model was closed while the chip was working. Once can be bad luck with memory. Twice in a row is not. */
    fun fell() { falls++; if (falls >= 2) off("the model got closed twice while the AI chip was working") }
    fun worked() { if (falls > 0) falls = 0 }
    fun tryAgain() { notes.set("$key why", null); notes.set("$key tested", null); falls = 0 }

    companion object {
        private val things = listOf("red paint", "old maps", "spare keys", "bird seed", "wool socks", "tea cups", "bike lights", "garden gloves", "board games", "candles", "light bulbs", "picture frames", "jam jars", "rope", "umbrellas", "batteries", "stamps", "door handles", "paper plates", "tennis balls")
        private val places = listOf("next to the window", "behind the green box", "close to the door", "under the lamp", "in the dry corner")
        private const val SHELVES = 60
        private fun on(shelf: Int) = things[(shelf * 7 + shelf / 20) % things.size]
        /** Long, because a chip that goes wrong does it on long texts first. Each question starts the same, so only the first takes time. */
        private val list = (1..SHELVES).joinToString("\n") { "Shelf $it holds the ${on(it)}, ${places[it % places.size]}." }

        /** The questions, and the letter that is right, in plain words. */
        val plain: List<Pair<String, Char>> = listOf(4, 23, 37, 58).mapIndexed { n, shelf ->
            val right = on(shelf); val wrong = things.filter { it != right }.let { l -> List(3) { l[(shelf + it * 5) % l.size] } }
            val shown = wrong.toMutableList().apply { add((n * 3 + 1) % 4, right) }
            "This is what a storage room holds.\n$list\n\nWhat does shelf $shelf hold?\n" + shown.mapIndexed { i, t -> "${"ABCD"[i]}. The $t" }.joinToString("\n") + "\nAnswer with one letter." to "ABCD"[shown.indexOf(right)]
        }
        /** The same, formatted for the model's chat template. */
        fun questionsFor(style: ChatStyle): List<Pair<String, Char>> = plain.map { (body, right) -> when (style) {
            ChatStyle.GEMMA4 -> Prompts.turn("user", body) + Prompts.ANSWER
            ChatStyle.QWEN -> "<|im_start|>user\n$body<|im_end|>\n<|im_start|>assistant\n<think>\n\n</think>\n"
        } to right }

        /** The questions, and the letter that is right. The computer check makes sure that the model knows them on a processor. */
        val questions: List<Pair<String, Char>> = questionsFor(ChatStyle.GEMMA4)

        fun right(answers: List<List<Float>>, qs: List<Pair<String, Char>> = questions) = answers.size == qs.size && answers.zip(qs).all { (likely, q) -> likely.size == 4 && likely.none { it.isNaN() } && "ABCD"[likely.indices.maxBy { likely[it] }] == q.second }
    }
}
