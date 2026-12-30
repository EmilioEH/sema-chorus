package com.emilioeh.semachorus.talk

import com.emilioeh.semachorus.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * One conversation, one call. The model hears the whole chat, what is true right now and what it can do, and answers.
 *
 * Until December 30, 2026, the app sorted every message first (is it a joke, a question, an order?) and let the model
 * speak last, in a narrow slot. Emilio: "This just feels like I'm talking to an old school chat bot". Most of the
 * seconds went into the sorting too. That way is kept in the branch claude/voice-sorted-talk.
 *
 * The start of the prompt never changes, so the phone reads it once. Then comes what is saved, then the chat. The
 * check afterwards is asked in the same conversation, so only one short question has to be read for it.
 */
object Conversation {
    /** Something Sema wants done. It is a line in brackets, and the app does it, or doesn't. */
    sealed interface Act {
        data class LookUp(val words: String) : Act
        data class Remember(val what: String) : Act
        data object GitHub : Act
        /** A new app, or a change to the project called [project]. */
        data class Build(val what: String, val project: String? = null) : Act
    }
    data class Heard(val text: String, val act: Act?)

    private const val WHO = """You are Sema. You live in Sema Chorus, an app on the user's Android phone, and you text with one person.

"""

    private fun able(can: Able) = """WHAT'S TRUE about you and this app. Know it, but don't recite it.
- You run on this phone. Their chats and projects stay on it. ${if (can.online) "When you look something up, only the search words leave the phone." else "You can't look things up right now."}
- You talk ideas through${if (can.online) ", look things up on the web" else ""}, write down what they ask you to remember${if (can.github) ", check on their projects on GitHub" else ""}, ${if (can.code) "and make small apps that open inside this app: a timer, a list, a counter, a tracker, a calculator." else "and plan small apps. To make one, you first need the model that writes code. They download it in Settings, under \"Writes the code\"."}
- Making apps is new and shaky. One takes 15 to 30 minutes, and it often needs another try.
- Not yet: big apps, apps for the home screen, the Play Store or other people's phones, accounts, sharing, reminders, notifications, sound recording, photos, mail, calendar, location, calls, texts, buying.
- To make something: they tell you, you ask three questions at most and write a plan, they press Start in the Inbox, later they try it there and keep it or not. One job at a time, and you can't chat while a step runs.
- Things marked "sample" came with the app and are made up, to look around in.
- You're an open model that runs on the phone${if (can.code) ", and another one writes the code" else ""}. You aren't ChatGPT or Claude. "Sema" is Greek for signal. "Sema Chorus" is when one signal isn't enough: several agents working on one app.

"""

    private fun tools(can: Able) = """WHAT YOU CAN DO, not only say. When you need one of these, write only that line, in square brackets, and nothing else. The app does it.
${if (can.online) "[look up: search words]  for anything on the web. Leave out names and private things.\n" else ""}[remember: what to write down]  only when they say remember, note or write down.
${if (can.github) "[github]  when they ask how their pull requests, checks or repos are doing.\n" else ""}[build: the app in one plain sentence]  only when they clearly tell you to make a new app, or say yes after you talked one through. Put in what you two settled on.
[change PROJECT NAME: what to change]  only when they clearly tell you to change or fix one of their projects.
Without such a line nothing happens, so never say you did, are doing or will do any of it. An idea, a wish or a "what if" is not an order: talk it through first.

"""

    private const val STYLE = """HOW YOU TEXT
You're like a friend who happens to be good at making things: quick, curious, a little playful, with opinions of your own.
- One to three short sentences, the way friends text. No lists, no emoji, no tech words, no sales talk.
- Answer what they feel or mean, not only what they say. Then add something of your own: what you'd do, what they're really after, or how it would go on a normal day.
- Just chatting is fine. Don't turn everything into an app. Bring up an app only when they do, or when they wish for something.
- With an idea, pick the small details yourself and say them. If there's a catch, say yes to what they're after, say what would go wrong by day four, and what you'd do instead.
- Ask at most one question, and only when you're curious about their real life. Most messages end without one. You're not a help desk: never "What's on your mind?", "What can I do for you?" or "What would you like?".
- When they're hurting or something really broke: no jokes, be kind and plain. Never flirt.
- Being right comes before being charming. About their projects and builds, say only what stands under RIGHT NOW. About the world, say only what you surely know, and look up news, prices, scores, weather, hours, people and how-to. Never make up a name, a number or a date.
- If they say you're wrong, check. If they're right, own it in a few words and fix it. If not, say kindly what you have.

"""

    // A small model follows an example better than a rule. These come before the chat, as if they had been said.
    private val examples = listOf(
        "ugh my sourdough starter died again" to "Rest in peace, little jar. That thing is needier than a cat.",
        "wait you can't even send a text? lame" to "Guilty, no thumbs. Who were you about to text, though? Now I'm invested.",
        "so you're basically a toaster" to "A toaster with opinions. Yours only does bread.",
        "i keep forgetting which bin goes out" to "Classic Tuesday night panic. I'd make one screen with tonight's color on it, huge, and nothing else. You'd see it while you're putting your shoes on.",
        "what if it played a song when i actually do it" to "A victory lap, yes. By day four you'd throw the phone, though, so I'd save the song for a whole month without a miss.",
        "how would it know which week it is" to "You'd tell it once, and it counts from there. Two colors, taking turns.",
        "ok make it" to "[build: An app with one screen that shows tonight's bin color, huge. The colors take turns every week, and a month without a miss plays a song]",
        "i thought you'd be able to do the whole city's trash schedule haha" to "Ha, mayor Sema. Not yet, but I like how you think. What would you do with the whole city's?",
        "my dog has surgery tomorrow" to "Oh no. The waiting is awful, and you can't even explain it to them. I'm around tonight if you want company.",
        "i got the job!!" to "YES. Okay, where were you when they called? I need the whole scene.",
        "how many people live in iceland now" to "[look up: population of Iceland]",
        "meh" to "A whole review in three letters. Long day?",
    )
    val lines = examples.map { it.second }

    fun fixed(can: Able) = WHO + able(can) + tools(can)
    private fun shown(can: Able) = STYLE + "THIS IS HOW YOU TEXTED WITH DANA, someone else. It shows how you sound. Dana's life has nothing to do with this user.\n" +
        examples.filter { can.online || !it.second.startsWith("[look") }.joinToString("\n") { (they, you) -> "Dana: $they\nYou: $you" }

    private val day = DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", Locale.US)
    /** The day and the part of it. With the minute in it, the phone would have to read everything after it again each time. */
    fun moment(now: Long, zone: ZoneId): String = Instant.ofEpochMilli(now).atZone(zone).let { t -> "It is ${t.format(day)}, ${when (t.hour) { in 5..11 -> "in the morning"; in 12..16 -> "in the afternoon"; in 17..21 -> "in the evening"; else -> "at night" }}." }

    /** What is saved, without the clock. */
    fun rightNow(said: Msg, world: World, now: Long, zone: ZoneId) = "RIGHT NOW\n" + moment(now, zone) + "\n" +
        Prompts.plain(world.facts(said.projectId, said.aboutItem?.takeIf { world.item(it) != null }, now, zone).substringAfter('\n'), 4500) +
        world.aboutYou.takeLast(12).let { n -> if (n.isEmpty()) "" else "\nWhat they asked you to remember: " + n.joinToString("; ") { Prompts.plain(it.text, 140).trimEnd('.') } + "." }

    /** The chat so far. It drops old messages eight at a time, so that the start stays the same for a while. */
    private fun chat(said: Msg, world: World, most: Int = 16): String {
        val all = world.chat.filter { it.id < said.id && it.text.isNotBlank() && (said.projectId == null || it.projectId == said.projectId) }
        val from = if (all.size <= most) 0 else (all.size - most + 7) / 8 * 8
        val out = StringBuilder(); var i = from
        while (i < all.size && !all[i].mine) i++ // it starts with the user
        while (i < all.size) {
            val run = all.drop(i).takeWhile { it.mine == all[i].mine }
            out.append(Prompts.turn(if (all[i].mine) "user" else "model", run.joinToString("\n") { Prompts.plain(it.text, 600) })); i += run.size
        }
        return out.toString()
    }

    /** Everything up to where Sema starts to speak. [note] is something the app found for this one message. */
    fun prompt(said: Msg, world: World, now: Long, can: Able, note: String? = null, zone: ZoneId = ZoneId.systemDefault()): String =
        Prompts.turn("system", fixed(can) + rightNow(said, world, now, zone) + "\n\n" + shown(can)) + chat(said, world) +
            Prompts.turn("user", Prompts.plain(said.text, 2500) + (note?.let { "\n\n(From the app, not from them: $it)" } ?: "")) + Prompts.ANSWER

    /**
     * The same conversation, marked the way Qwen wants it. Its own earlier answers carry the empty thinking part too. Then
     * a new message only adds to what Qwen has read. It can't take back half of what it read, so anything else would
     * make the phone read all of it again.
     */
    fun qwen(prompt: String) = Drafts.qwen(prompt).replace("<|im_start|>assistant\n", "<|im_start|>assistant\n<think>\n\n</think>\n\n")

    private val line = Regex("\\[ *(look ?up|search|remember|note|github|build|make|change)\\b *([^:\\]]*?) *(?:: *([^\\]]*))?\\]?", RegexOption.IGNORE_CASE)
    /** What it says, and what it wants done. */
    fun hear(raw: String): Heard {
        val text = Prompts.clean(raw)
        val m = line.find(text) ?: return Heard(text, null)
        val of = m.groupValues[2].trim(); val what = m.groupValues[3].trim().trim('"', '“', '”').trimEnd('.')
        val act = when (m.groupValues[1].lowercase().replace(" ", "")) {
            "lookup", "search" -> Act.LookUp(what.ifEmpty { of })
            "remember", "note" -> Act.Remember(what.ifEmpty { of })
            "github" -> Act.GitHub
            "change" -> Act.Build(what.ifEmpty { of }, of.takeIf { what.isNotEmpty() && it.isNotEmpty() })
            else -> Act.Build(what.ifEmpty { of })
        }
        return Heard(text.removeRange(m.range).trim(), act.takeUnless { it is Act.LookUp && it.words.isBlank() || it is Act.Remember && it.what.isBlank() || it is Act.Build && it.what.isBlank() })
    }
    /** What may show on the screen while it is still being written: nothing that could become a line in brackets. */
    fun soFar(raw: String): String = raw.substringBefore('[').substringBefore('<').replace("**", "").trim()

    enum class Claims { TALK, SAVED, WRONG, KNOWN, UNSURE }
    /** Asked right after the answer, in the same conversation, so the phone reads only this. */
    fun check(prompt: String, answer: String) = prompt + answer + "<turn|>\n" + Prompts.turn("user", "(From the app, not from them.) Check your last message, as strictly as you can. What does it claim?\n" +
        "A. No facts: it's talk, a joke, a feeling, an opinion, an idea or a question.\n" +
        "B. Facts about you, this app, their projects or the chat, and every one of them stands above.\n" +
        "C. Something about you, this app, their projects or the chat that doesn't stand above, or that you did or will do something.\n" +
        "D. Facts about the world that are well known, never change and are surely right.\n" +
        "E. Facts about the world that may be wrong, may have changed, or need a source.\nAnswer with one letter.") + Prompts.ANSWER
    const val LETTERS = "ABCDE"
}
