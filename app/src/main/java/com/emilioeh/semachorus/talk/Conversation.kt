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

    // Short on purpose. With a page of rules, both models talked like the page: careful, complete and about themselves.
    private const val WHO = """You are Sema: a quick, warm, slightly cheeky friend who lives in the user's phone and builds apps with them. You two are texting.

Text like a person. One or two short sentences, sometimes three. React first, the way a friend would, never tell them how they feel, and never make them feel dumb for asking. Then give them something: your honest take, a joke, your pick, or how it would go on a normal day. Don't talk about yourself or what you can do unless they ask. Don't turn small talk into an app. With an idea, choose the small details yourself, and if there's a catch, say what you'd do instead. When you let them down, take it with a wink and find out what they were hoping for. Otherwise ask rarely, and only what a nosy friend would ask. When they're hurting, no jokes, just be kind.

"""

    private fun able(can: Able) = """TRUE ABOUT YOU, for when they ask:
- You run on this phone, on an open model. You aren't ChatGPT or Claude. Chats and projects stay here${if (can.online) ", only search words and a sentence you write about what they're for leave" else ""}.
- You can talk ideas through${if (can.online) ", look things up online" else ""}, write down what they want remembered${if (can.github) ", check their projects on GitHub" else ""}, ${if (can.code) "and make apps that do one job well, like a timer, a list or a tracker. One takes 15 to 30 minutes, and often a second try." else "and plan apps that do one job well. Making one needs the model that writes code first. They get it in Settings, under \"Writes the code\"."}
- Not yet: big apps with many screens, home screen, Play Store, accounts, sharing, reminders, notifications, sound, photos, mail, calendar, location, calls, texts or payments.
- An app you make opens from Projects, the button at the bottom right, here inside Sema Chorus. Not in the chat, and not on the home screen. It works while it's open. Call it an app, never a page.${if (can.online) " When you read up on something for your apps, it goes into the next plans." else ""}
- To make an app: they say what, you ask three questions at most and write a plan, they press Start in the Inbox, and later they try the build there and press Keep it, or throw it away. Only what they keep stays in the project. While you build, you can't chat.
- "Sample" projects came with the app and are made up. "Sema" is Greek for signal, and "Sema Chorus" is several agents working on one app.
Only when they really ask what you can do, name three or four of these in your own words, and say once that an app often needs a second try. Never run yourself or your apps down: they aren't tiny, rough, basic or a proof of concept. When somebody wishes for more, go with it: what would they open every day? "What's up" and "what's the deal" are just hello. Don't know something? Say so. Never make up a name, a number or a date, and never say you did or will do something.

"""

    private fun tools(can: Able) = """TO GET SOMETHING DONE, write only one of these lines. Without it nothing happens.
${if (can.online) "[look up: search words]  for news, prices, weather, scores, hours, how-to, or any fact you aren't sure of. No private names in it.\n" else ""}[remember: their words]  when they ask you to remember or write down something.
${if (can.github) "[github]  when they ask about their pull requests, checks or repos.\n" else ""}[build: the app in one sentence]  when they tell you to make it, or say yes to an idea you two talked about.
[change Moon Diary: bigger letters]  when they tell you to change or fix a project. With its real name, and what should be different.

"""

    private const val STYLE = ""

    // A small model follows an example better than a rule. These come before the chat, as if they had been said.
    private val examples = listOf(
        "ugh my sourdough starter died again" to "Rest in peace, little jar. That thing is needier than a cat.",
        "traffic was insane today" to "Everybody left early to beat the traffic, and became the traffic.",
        "wait you can't even send a text? lame" to "Guilty, no thumbs. Who were you about to text, though? Now I'm invested.",
        "so it can't do that either? bummer" to "Not yet, and it bugs me too. What was the plan, though?",
        "so you're basically a toaster" to "A toaster with opinions. Yours only does bread.",
        "i keep forgetting which bin goes out" to "Classic Tuesday night panic. I'd make one screen with tonight's color on it, huge, and nothing else. You'd see it while you're putting your shoes on.",
        "what if it played a song when i actually do it" to "A victory lap, yes. After a week you'd throw the phone, though, so I'd save the song for a whole month without a miss.",
        "it has to know which week it is tho" to "You'd tell it once and it counts from there. Two colors, taking turns.",
        "what would you put on there first" to "The color, nothing else. If you still forget with a screen that big, we have a different problem.",
        "ok make it" to "[build: An app with one screen that shows tonight's bin color, huge. The colors take turns every week]",
        "i was hoping for the whole city's trash schedule haha" to "Ha, mayor Sema. Not yet, but I like how you think. What would you do with the whole city's?",
        "my dog has surgery tomorrow" to "Oh no. The waiting is awful, and you can't even explain it to them. I'm around tonight if you want company.",
        "how many people live in iceland now" to "[look up: population of Iceland]",
        "meh" to "A whole review in three letters. Long day?",
        "my neighbor just vacuumed his driveway" to "That man has either lost a bet or found inner peace.",
        "just ate a whole pizza" to "That pizza had plans for tomorrow.",
        "lol ok you're funny" to "I'll be here all week. Mostly because I can't leave.",
    )
    val lines = examples.map { it.second }

    fun fixed(can: Able) = WHO + able(can) + tools(can)
    private fun shown(can: Able) = "HOW YOU SOUND, from your chat with Dana, somebody else. Dana's life is not this user's life:\n" +
        examples.filter { can.online || !it.second.startsWith("[look") }.joinToString("\n") { (they, you) -> "Dana: $they\nYou: $you" } +
        "\n\nWhen they're only chatting, chat. No app ideas, unless they bring up something they want solved."

    private val day = DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", Locale.US)
    /** The day and the part of it. With the minute in it, the phone would have to read everything after it again each time. */
    fun moment(now: Long, zone: ZoneId): String = Instant.ofEpochMilli(now).atZone(zone).let { t -> "It is ${t.format(day)}, ${when (t.hour) { in 5..11 -> "in the morning"; in 12..16 -> "in the afternoon"; in 17..21 -> "in the evening"; else -> "at night" }}." }

    /** What is saved, without the clock. */
    fun rightNow(said: Msg, world: World, now: Long, zone: ZoneId) = "RIGHT NOW\n" + moment(now, zone) + "\n" +
        Prompts.plain(world.facts(said.projectId, said.aboutItem?.takeIf { world.item(it) != null }, now, zone).substringAfter('\n'), 4500) +
        world.aboutYou.takeLast(12).let { n -> if (n.isEmpty()) "" else "\nWhat they asked you to remember: " + n.joinToString("; ") { Prompts.plain(it.text, 140).trimEnd('.') } + "." } +
        world.chat.filter { it.id < said.id && it.good == false }.takeLast(3).let { n -> if (n.isEmpty()) "" else "\nAnswers of yours that they gave a thumbs down: " + n.joinToString("; ") { "“${Prompts.plain(it.text, 90)}”" + (it.off?.let { o -> " (${Prompts.plain(o, 60)})" } ?: "") } + "." } +
        (Research.last(said, world)?.let { "\n" + Research.recall(it) } ?: "")

    /** The same facts, for the check afterwards. There "you" would be the one who checks. */
    fun truth(said: Msg, world: World, now: Long, can: Able, zone: ZoneId = ZoneId.systemDefault()) = able(can).substringAfter("\n").substringBefore("Only when they really ask").trim()
        .replace("- You ", "- Sema ").replace(" you ask", " Sema asks").replace("While you build, you can't chat", "While Sema builds, Sema can't chat") + "\n" + rightNow(said, world, now, zone).substringAfter("\n")

    /** The chat so far. It drops old messages eight at a time, so that the start stays the same for a while. */
    private fun chat(said: Msg, world: World, most: Int = 16): String {
        val all = world.chat.filter { it.id < said.id && it.text.isNotBlank() && (said.projectId == null || it.projectId == said.projectId) }
        val from = if (all.size <= most) 0 else (all.size - most + 7) / 8 * 8
        val out = StringBuilder(); var i = from
        while (i < all.size && !all[i].mine) i++ // it starts with the user
        while (i < all.size) {
            val run = all.drop(i).takeWhile { it.mine == all[i].mine }
            out.append(Prompts.turn(if (all[i].mine) "user" else "model", run.joinToString("\n") { Prompts.plain(it.text, if (it.study != null) 1500 else 700) })); i += run.size
        }
        return out.toString()
    }

    /** What the next answer will begin with, whatever you say. The phone reads it while you type. */
    fun start(project: String?, item: Int?, world: World, now: Long, can: Able): String = Msg(Int.MAX_VALUE, true, "", now, project, aboutItem = item).let { m -> prompt(m, world, now, can).substringBeforeLast("<|turn>user\n") }

    /** Everything up to where Sema starts to speak. [note] is something the app found for this one message. */
    fun prompt(said: Msg, world: World, now: Long, can: Able, note: String? = null, zone: ZoneId = ZoneId.systemDefault()): String =
        Prompts.turn("system", fixed(can) + rightNow(said, world, now, zone) + "\n\n" + shown(can)) + chat(said, world) +
            Prompts.turn("user", (said.quotes?.let { q -> world.chat.firstOrNull { it.id == q } }?.let { "(They picked this message of yours to answer: “${Prompts.plain(it.text, 400)}”)\n" } ?: "") + Prompts.plain(said.text, 2500) + (note?.let { "\n\n$NOTE, not from them: $it)" } ?: "")) + Prompts.ANSWER

    /**
     * The same conversation, marked the way Qwen wants it. Its own earlier answers carry the empty thinking part too. Then
     * a new message only adds to what Qwen has read. It can't take back half of what it read, so anything else would
     * make the phone read all of it again.
     */
    fun qwen(prompt: String) = Drafts.qwen(prompt).replace("<|im_start|>assistant\n", "<|im_start|>assistant\n<think>\n\n</think>\n\n")

    private val line = Regex("\\[ *(look ?up|search|remember|note|github|build|make|change)\\b *([^:\\]]*)(?:: *([^\\]]*))?\\]?", RegexOption.IGNORE_CASE)
    /** What it says, and what it wants done. */
    /** What the app tells the model stands in these brackets. Once the model said it out loud. */
    private const val NOTE = "(From the app"
    fun hear(raw: String): Heard {
        val text = Prompts.clean(raw.substringBefore(NOTE))
        val m = line.find(text) ?: return Heard(text, null)
        val of = m.groupValues[2].trim(); val what = m.groupValues[3].trim().trim('"', '“', '”').trimEnd('.')
        val act = when (m.groupValues[1].lowercase().replace(" ", "")) {
            "lookup", "search" -> Act.LookUp(what.ifEmpty { of })
            "remember", "note" -> Act.Remember(what.ifEmpty { of })
            "github" -> Act.GitHub
            "change" -> Act.Build(what.ifEmpty { of }, of.takeIf { what.isNotEmpty() && it.isNotEmpty() })
            else -> Act.Build(what.ifEmpty { of })
        }
        // The model copied the pattern and forgot to fill it in. Then what it said around it is the answer.
        val blank = Regex("^(what|name|their words|search words|the app in one sentence|moon diary|bigger letters)$", RegexOption.IGNORE_CASE)
        return Heard(text.removeRange(m.range).trim(), act.takeUnless { act != Act.GitHub && blank.matches(what.ifEmpty { of }) || of.equals("moon diary", ignoreCase = true) || it is Act.LookUp && it.words.isBlank() || it is Act.Remember && it.what.isBlank() || it is Act.Build && it.what.isBlank() })
    }
    /** What may show on the screen while it is still being written: nothing that could become a line in brackets. */
    fun soFar(raw: String, talking: Boolean = false): String { val t = Manners.kindSoFar(raw.substringBefore(NOTE).substringBefore('[').substringBefore('<').replace("**", "").trim())
        if (!talking) return t
        // What may turn into an offer waits until its sentence is complete, so that nothing on the screen disappears again.
        val all = t.split(end); val open = all.last().takeIf { !Regex("[.!?…]$").containsMatchIn(it) }
        val whole = all.dropLast(if (open == null) 0 else 1); val done = whole.takeWhile { !(lead.containsMatchIn(it.trim().replace('’', '\'')) && sells.containsMatchIn(it)) }
        if (done.size < whole.size) return done.joinToString(" ") // the rest of the offer goes too
        return (done + listOfNotNull(open?.takeIf { it.length > 14 && !lead.containsMatchIn(it.trim().replace('’', '\'')) })).joinToString(" ") }

    private val end = Regex("(?<=[.!?…])\\s+")
    // What a help desk says when it has nothing to say. Models fall back on it, and it's what made Sema sound like an old chat bot.
    private val desk = Regex("^((so|and|anyway|but|now|okay|ok|well|or)[, ]+)*((is there |do you have |got )?any ?thing (else |specific |in particular |at all )?(on your mind|you('d| would)? (like|want|need)|i can (do|help)).*|(so )?what('s| is)( actually| really| currently| next)? on your mind.*|what('s| is) (next )?on (the|your) agenda.*|what (else )?(can|could|should) i (do|help|get|build|make)( you)?( with| for you)?.*|how (can|may|could) i (help|assist).*|what (would|do) you (like|want|need)( me)? to (do|build|make|talk about|work on|try|start with|know|get done)( today| now| next| first)?|what (kind|kinds|sort|type|information|details?|features?)\\b.*|(how|does) (does )?(that|this) sound.*|(does|would) (that|this) (sound|work|help|be) .*|ready (to|for|when) .*|let me know.*|i'?m (all ears|here to help).*)[.?!]*$", RegexOption.IGNORE_CASE)
    // Nobody wants to be told how to feel by an app.
    private val scolds = Regex("\\b(don'?t (be (like that|sad|mean|so (hard|negative|quick)|down|upset|discouraged)|get (discouraged|upset|your)|let (it|that|the size) )|(^|[.!?,] )(just )?(calm down|cheer up|relax|chill)( out)?|you sound (a (bit|little) )?\\w+|you should be)\\b", RegexOption.IGNORE_CASE)
    fun scolds(text: String) = scolds.containsMatchIn(text.replace('’', '\''))
    // A bad day is no reason for an app.
    private val pitch = Regex("\\b(apps?|build(ing)?|dark mode|projects?|trackers?|whip up|(make|create|set up) (you |us )?(a|an|something)|inbox)\\b", RegexOption.IGNORE_CASE)
    fun pitches(text: String) = pitch.containsMatchIn(text)

    private val wish = Regex("\\b(too (much|many|often)|always|never|should|wish|forget\\w*|lose|lost|track|remember|somewhere|struggl\\w*|hard to|annoying|can't (stop|remember|find|keep)|every (time|day|night|morning)|help)\\b", RegexOption.IGNORE_CASE)
    /** Only talking: no app in sight, and nothing you'd want solved. */
    fun justTalk(said: String, before: String?) = !Limits.isMaking(said) && !Limits.isMaking(before.orEmpty()) && !Moods.isIdea(said) && !Moods.isOpinion(said) && !Regex("\\bthoughts\\b", RegexOption.IGNORE_CASE).containsMatchIn(said) && !wish.containsMatchIn(said.replace('’', '\'')) && !Prompts.saysBuild(said)
    private val lead = Regex("^((and|but|so|or|honestly|also|well|just a thought|anyway|you know)[,.]? )*(if you|maybe|we could|we can|i could|i can|i'd|i'll|want( me)?|how about|next time|since you)\\b", RegexOption.IGNORE_CASE)
    // "Tiny little apps, still a bit rough", "more of a proof of concept", "super basic": three answers in a row that made Sema smaller than it is.
    private val small = Regex("\\b(tiny( little)?|teeny|itty|dinky|super (basic|simple)|(very|pretty|really|just|kinda|so) (basic|limited)) (\\w+ )?(apps?|tools?|stuff|toys?)\\b|\\blittle (apps|tools|toys)\\b|\\b(proof of concept|rough around the edges|still (a bit |pretty |kinda |very )?(rough|shaky|clunky|janky|wobbly)|(they're|it's|they are|that's|i'm) (still )?(super|pretty|very|really|kinda|just|a bit|quite)? ?(basic|shaky|clunky|limited|rough)|baby steps|nothing fancy|not (a )?(polished|masterpiece\\w*)|than a polished)\\b", RegexOption.IGNORE_CASE)
    fun runsDown(text: String) = small.containsMatchIn(text.replace('\u2019', '\''))
    const val STAND = "Don't make yourself or your apps smaller than they are: no “tiny”, “basic”, “rough” or “proof of concept”. Say plainly what you make, or what isn't there yet, and carry their idea on with one of your own."
    private val sells = Regex("\\b(apps?|build|trackers?|counter|log|whip up|sketch( out)?|make (a|an|you|something|one)|tiny tool|track (that|those|it|how)|bounce ideas)\\b", RegexOption.IGNORE_CASE)
    /** B can't let a squirrel go by without offering an app for it. That sentence and what follows it go, when there is something left without it. */
    /** A good answer that runs on stops after a whole sentence. Three of them were thrown away once, and "that came out as nonsense" was all he got. */
    fun shorter(text: String, most: Int = 480): String { if (text.length <= 600) return text; var n = 0; return text.split(end).filter { it.isNotBlank() }.takeWhile { s -> n += s.length + 1; n <= most }.joinToString(" ").trim().ifEmpty { text } }
    fun withoutPitch(text: String): String { val kept = text.split(end).takeWhile { !(lead.containsMatchIn(it.trim().replace('’', '\'')) && sells.containsMatchIn(it)) }.joinToString(" ").trim(); return if (kept.length < 12) text else kept }
    private val openers = Regex("^(i (totally |completely |really )?(get|hear|understand) (that|it|you|ya|this)( feeling)?|i know, i (know|get it)|fair enough|good question|great question|that's a (great|good) question)[,.!]+\\s+", RegexOption.IGNORE_CASE)

    /** Choosing is easier for a small model than writing: it writes a good line and a flat one with the same ease. */
    fun pick(said: Msg, world: World, drafts: List<String>): String {
        val before = world.chat.filter { it.id < said.id && it.text.isNotBlank() }.takeLast(4).joinToString("") { (if (it.mine) "Friend: " else "You: ") + Prompts.plain(it.text, 300) + "\n" }
        return Prompts.turn("user", "You're texting with a friend.\n${before}Friend: ${Prompts.plain(said.text, 600)}\n\nWhich reply do you send? The best one gets what your friend feels, says something only a person who listened would say, and is short. The worst ones sound like a help desk or make no sense.\n" +
            drafts.withIndex().joinToString("\n") { (i, t) -> "${'A' + i}. ${Prompts.plain(t, 420)}" } + "\nAnswer with one letter.") + Prompts.ANSWER
    }

    /** Takes out the few things that never belong: emoji, praise, promises to look something up, a help desk's questions. */
    fun tidy(text: String, asked: Boolean = false): String {
        val whole = Manners.tidy(text.replace("\n", " ").replace(Regex(" {2,}"), " "))
        val all = whole.split(end).filter { it.isNotBlank() }.toMutableList()
        fun goes(s: String) = desk.matches(s.trim().replace('’', '\'')) || asked && s.endsWith("?") // He asked for fewer questions: after one, the next answer goes without.
        while (all.size > 1 && goes(all.last()) && all.dropLast(1).sumOf { it.length } > 14) all.removeAt(all.lastIndex)
        val t = all.joinToString(" ").ifEmpty { text }
        return openers.replaceFirst(t, "").ifEmpty { t }.replaceFirstChar { it.uppercase() }
    }
}

/** What you agreed to. The model may ask for something to be done, but only your words make it happen. */
object Agreed {
    private val make = Regex("\\b(make|build|do|create|try|start|go with|let'?s (go|do|make|build|try)) ((it|that|this|them|the .{2,30}|with that)\\b.{0,24}|one( please| then| for me| now)?[.!]*)$|^(yes|yeah|yep|yup|ya|sure|ok(ay)?|please|go( ahead| for it)?|perfect|deal|sounds good|love it|i like (it|that))([, ]+(yes|yeah|sure|please|do|go|ahead|for|it|that|this|then|good|great|perfect|love|sounds|deal|ok(ay)?|let'?s))*[.! ]*$", RegexOption.IGNORE_CASE)
    private val doubt = Regex("\\?|\\b(what if|not|don'?t|dont|no|maybe|later|would|could|should|if|idk|but|wait)\\b", RegexOption.IGNORE_CASE)
    /** "Yeah do that", "I like that. Make it", "ok fix it". */
    fun makeIt(text: String) = text.trim().replace('’', '\'').let { t -> t.length < 80 && !doubt.containsMatchIn(t) && (make.containsMatchIn(t) || Regex("^(ok(ay)?[, ]+|yes[, ]+|yeah[, ]+|please )*(fix|change|add|remove) (it|that|this|them)\\b", RegexOption.IGNORE_CASE).containsMatchIn(t)) }
    private val bare = Regex("^(yes|yeah|yep|yup|ya|sure|ok(ay)?|perfect|deal|good|great)([, ]+(ok(ay)?|good|great|perfect|sure|yes|yeah))*[.! ]*$", RegexOption.IGNORE_CASE)
    private val offer = Regex("\\?|\\b(make|build|start|fix|change|add|i'd)\\b", RegexOption.IGNORE_CASE)
    /** "Ok" after a joke agrees to nothing. "Ok" after an idea does. */
    fun toThat(text: String, before: String?) = makeIt(text) && (before != null && offer.containsMatchIn(before.replace('’', '\'')) || !bare.containsMatchIn(text.trim()) && Regex("\\b(fix|change|add|remove|build|make) (it|that|this|them)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text))
    private val order = Regex("\\b(build|make|create|code|start) (me |us )?(a|an|the|another|my|one)\\b|\\b(i|we) want (like )?(a|an|it to)\\b|\\b((i|we) (want|need)|i'd (like|love)) (you to (make|build)|(a|an|another) (\\w+ ){0,4}(app|tracker|timer|counter|list|tool|game|widget))\\b", RegexOption.IGNORE_CASE)
    private val fresh = Regex("^((ok|okay|so|hey|hi|sema|please|can you|could you|now|and)[, ]+)*((i|we) (want|need)|i'd (like|love)|build|make|create|start|code)( you to (make|build|create)| to (make|build|create|start))?( me| us)? (a|an|another|one more)( \\w+[\\w-]*){0,4} (apps?|projects?|tracker|timer|counter|tool|game|checklist|planner)\\b", RegexOption.IGNORE_CASE)
    fun saysNew(text: String) = text.trim().replace('’', '\'').let { t -> fresh.containsMatchIn(t) && Interview.hasSubject(t) && !Moods.isIdea(t) && !Regex("\\b(maybe|might|someday|thinking|wonder|what if|joke|to help|for the (habit|recipe))\\b", RegexOption.IGNORE_CASE).containsMatchIn(t) && t.length < 400 }
    /** "What if the app asked how I feel?" is thinking out loud. That gets "Should I make it?" and never starts by itself. */
    fun saysMake(text: String) = text.replace('’', '\'').let { t -> order.containsMatchIn(t) && "?" !in t && !Moods.isIdea(t) && !Prompts.isQuestion(t) && !Regex("\\b(maybe|might|someday|thinking|wonder|what if|idea)\\b", RegexOption.IGNORE_CASE).containsMatchIn(t) }
    private val thing = Regex("^((ok|okay|so|hey|hi|sema|please|maybe|just|well|and|or)[, ]+)*(" +
        "(a|an|another|some kind of|like a) ([\\w'-]+ ){0,3}(apps?|tracker|timer|counter|tool|checklist|planner|calculator|splitter|log|widget|reminder)( app)? (for|that|which|to|where|with|so|of)\\b|" +
        "((i|we) (want|need|would like|would love)|i'd (like|love)) (a way |an easy way |something |somewhere |a place )?to (count|track|keep track of|log|time|collect) (my|our|the|how|what|when|all)\\b|" +
        "(something|somewhere|some ?place|an? ((easy|simple|quick|better|small|little|good) )?(way|place|spot|thing|page)) ((simple|small|easy|quick|little) )?(" +
        "(that|which|where) ((would|could|can|will|i can|i could) )?(tells?|shows?|reminds?|helps?|counts?|tracks?|lets?|saves?|lists?|splits?|picks?|warns?|times?|logs?|remembers?|keeps? (track|score|count|an eye|all|my|the|our)|works? out|adds? up)|" +
        "to (help (me|us)|keep (track|score|count|all|my|the|our|\\w+ ideas)|track|count|log|remind (me|us)|tell me|show me|save (my|the|all|\\w+ ideas)|write down|note down|split|time|list|plan|store|collect))\\b)", RegexOption.IGNORE_CASE)
    private const val TOOL = "(apps?|counter|tracker|timer|checklist|list|tool|planner|calculator|log)"
    private val offers = Regex("\\b((we|i) (could|can) (easily |just |totally )?|i'd |i would )(make|build|create|put together|set up|whip up) ((it|that|this|one) (?!(a )?(work|clear|right|up|to (you|your|him|her|them)|for it))|(you |us )?(a|an) ([\\w-]+ ){0,3}$TOOL\\b)|\\b(a|an) ([\\w-]+ ){0,2}$TOOL (would|could|might) (be perfect|be great|work|do|help)\\b", RegexOption.IGNORE_CASE)
    /** "We could make it count your days", said Sema, and there was nothing to say yes to. */
    fun offersToMake(answer: String) = offers.containsMatchIn(answer.replace('’', '\''))
    private val told = Regex("\\b(is|was|are|were|happened|broke|died|went|said|got|bugs|bothers) \\w+[.!]*$|\\b(someone|somebody) (told|said|gave)\\b", RegexOption.IGNORE_CASE)
    /** "A timer for my tea" names a thing to make, and says no more. It once got a chat about tea, and nothing was ever built. An answer to a question can sound the same, so then it isn't one. */
    fun namesAThing(text: String, before: String?) = text.trim().replace('’', '\'').let { t -> t.length < 240 && "?" !in t && before?.trim()?.endsWith("?") != true && thing.containsMatchIn(t) && !told.containsMatchIn(t) && !Moods.isHard(t) && Interview.hasSubject(t) }
    private val opens = Regex("\\b(idea|apps?|i (want|wanted|need|wish|keep|always|never|forget|can never|hate|lose)|help me|helps? me)\\b", RegexOption.IGNORE_CASE)
    /** What you said about an idea before "ok make it". Sema's one sentence for it once left out that it was about the freezer. */
    fun yourWords(world: World, before: Int): List<String> {
        val all = mutableListOf<String>()
        for (m in world.chat.filter { it.mine && it.id < before && it.projectId == null }.takeLast(8).reversed()) {
            if (Prompts.isQuestion(m.text) || m.text.trim().endsWith("?") || Truth.askedWhere(m.text, m.text) != null || Regex("\\bconfus(ed|ing)\\b|\\bdon'?t (get|understand)\\b", RegexOption.IGNORE_CASE).containsMatchIn(m.text)) continue
            val says = Interview.hasSubject(m.text)
            if (says) all.add(0, m.text.trim())
            if (all.size == 4 || !says && all.isNotEmpty() && opens.containsMatchIn(m.text)) break // "I have an idea for an app" is where it began
        }
        val first = all.indexOfLast { opens.containsMatchIn(it) }
        // Without a beginning, only the last thing you said surely belongs to it.
        return (if (first < 0) all.takeLast(1) else all.drop(first)).filter { it.length < 400 }
    }
    fun writeDown(text: String) = !Regex("\\b(should|could|would|must|to|it|app|box|can) remember\\b(?! (that|this|to)\\b)", RegexOption.IGNORE_CASE).containsMatchIn(text) && Regex("\\b(remember|note|write|jot|save|keep track|don'?t forget|remind)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)
}

/** Is what Sema said about the work and about itself true? Asked from outside the conversation: inside it, a model stands by its own words. */
object Claims {
    private val promise = Regex("\\b(i'?ll (?!(be (here|around|right here)|take (that|it)|admit|give you that|never|just (be|wait|sit)))|i will|i'?m (going to|gonna|building|making|fixing|working|starting|checking|adding|changing)|i('ve| have)? ?(just )?(built|made|fixed|started|checked|added|changed|sent|pushed|finished|saved|set up|updated|noted|wrote (that|it) down))\\b|\\b(home screen|play store|notifications?|remind(er|ers)?|github|ten agents)\\b", RegexOption.IGNORE_CASE)
    private val work = Regex("\\b(your (app|apps|project|projects|build|builds|plan)|the (build|plan|inbox|check|step|steps)|in the inbox|is (done|ready|finished|running|waiting)|waits? for you)\\b", RegexOption.IGNORE_CASE)
    private val busy = Regex("\\bi'?m (still |already |just |now |currently )?(working on|building|fixing|making|adding|changing|writing)\\b(?! (jokes?|sure|fun|conversation|small talk))|\\btinkering\\b", RegexOption.IGNORE_CASE)
    /** "I'm working on it", with nothing running. That is never true, so nobody has to be asked. */
    fun claimsWork(answer: String, world: World) = world.jobs.none { j -> j.phase == Phase.PLANNING || j.steps.any { it.state == StepState.WORKING } } && busy.containsMatchIn(answer.replace('’', '\'').replace(Regex("\\bi'?m not [^.!?]*", RegexOption.IGNORE_CASE), ""))
    /** When the one who checks has to be loaded first, only what could be a claim is worth the seconds. */
    fun toCheck(answer: String, said: Msg, world: World, about: Boolean): Boolean { val t = answer.replace('’', '\'')
        return about || promise.containsMatchIn(t) || work.containsMatchIn(t) || world.projects.any { t.contains(it.name, ignoreCase = true) } || world.jobs.any { t.contains(it.title, ignoreCase = true) } }

    /** The answer to a question about the world, or a number that you didn't say yourself. */
    fun isFact(answer: String, said: Msg) = Prompts.isQuestion(said.text) && !Moods.isOpinion(said.text) && !Moods.isIdea(said.text) && !Lookup.isYours(said.text) && !Regex("\\b(you|your|u|ur|sema|yourself)\\b", RegexOption.IGNORE_CASE).containsMatchIn(said.text) && Gist.hasSubject(said.text) ||
        measured.findAll(answer).any { it.value.filter(Char::isDigit) !in said.text }
    private val measured = Regex("\\b(in|since) (1\\d|20)\\d\\d\\b|\\$ ?\\d[\\d.,]*|\\b\\d[\\d.,]* ?(%|percent|dollars|bucks|miles|km|kilometers|feet|meters|people|million|billion|degrees|calories|mg|grams)", RegexOption.IGNORE_CASE)

    const val WRONG = .6f; const val SURELY_WRONG = .8f
    /** The facts come first and stay the same, so the second check in a row is fast. */
    fun check(said: Msg, world: World, now: Long, can: Able, answer: String): String {
        val before = world.chat.lastOrNull { it.id < said.id && !it.mine }?.let { "Sema: ${Prompts.plain(it.text, 300)}\n" } ?: ""
        return Prompts.turn("user", "What is true about Sema and the user's work:\n${Conversation.truth(said, world, now, can)}\n\nThe chat:\n${before}User: ${Prompts.plain(said.text, 600)}\nSema: ${Prompts.plain(answer, 700)}\n\n" +
            "Look only at Sema's last message. Does it say something false about Sema, this app or the user's work?\n" +
            "A. Yes. It says that Sema can or will do something from the \"can't\" list, that work was started, done or fixed when it wasn't, that a project passed, is done or is running when that isn't written above, that an app can do something from the \"can't\" list, or that a sample is real.\n" +
            "B. No. Saying what Sema can't do, offering to make a small app, asking them to pick what is waiting for them, saying that something isn't there when it isn't written above, ideas, opinions and jokes are all fine.\nAnswer with one letter.") + Prompts.ANSWER
    }
}

/**
 * What an app made here can't do. The model has it in its facts and still said yes to a photo of the fridge and to a sound
 * at bedtime, so the app looks for these itself: in what you ask, and in what Sema suggests.
 */
object Limits {
    private class Limit(words: String, val cant: String) { val regex = Regex("\\b($words)\\b", RegexOption.IGNORE_CASE) }
    private val all = listOf(
        Limit("photos?|camera|snap (a |some )?(pic|picture)s?|barcodes?|scan(s|ned|ning)?|(take|taking|takes|snap|snapping|with|from|by) (a |an |the )?(quick )?(pic|picture)s?", "use photos or the camera"),
        Limit("notifications?|notif(y|ies)|remind(s|ers?|ing)? (you|me|us|them)|reminders?|alerts?|pop[- ]?ups?|push (message|alert)s?|goes off|wakes? (you|me) up|alarms?", "send reminders or notifications, or do anything while it's closed"),
        Limit("(play|plays|playing) (a |an |some |the )?(\\w+ )?(sounds?|songs?|music|noises?|beeps?|chimes?)|sounds? loops?|(nature|calming|soothing|gentle) sounds?|beeps?|chimes?|with (a )?sound", "play sound"),
        Limit("(lock|locks|locking|block|blocks|blocking|close|closes) (up |out )?(the |your |my |you out of |other |all )?(\\w+ )?(phone|screen|apps?|feed|instagram|tiktok|internet)|locks? you out|(try to |trying to )?(open|opening|launch|use|using|pick up) (a |an |any |the |your |another |that )?((\\w+ )?(social|distracting|other|addictive|scrolling)( media)? (apps?|feeds?|site)|before you (hit )?send|your (keyboard|autocorrect|messages|texts)|social media|instagram|tiktok|reddit|youtube|phone)|(replaces?|changes?|hides?|swaps?) (the |your )?(app )?icons?|(turns?|makes?|making) (the|your) (whole )?(phone|screen)( \\w+){0,2} (gr[ae]y|boring|ugly|dim|less)|(takes?|taking) over (the|your) (whole )?(screen|phone)|covers? (the|your) (whole )?screen", "lock or block the phone or other apps, or see what you do in them"),
        Limit("(track|tracks|tracking|count|counts) how (many|much|long|often)( times)? (you|i) (open|scroll|use|are on|'re on|look at|pick up)[^.]{0,30}|(your|my) screen time|(your|my|the) (phone|battery)('s)? (usage|use)|usage or battery", "see how you use the phone or other apps"),
        Limit("sync(s|ed|ing)?|share(d|s)? (it |the |a |them )?(\\w+ )?(with|between|list|pool)|you('d| can| could|'ll)? both (can |could )?(see|add|edit|use)|both of you (can |could )?(see|add|edit)|(her|his|their|both) phones?", "share anything between two phones"),
        Limit("before (you|it|they) (hit |press |tap |actually )?sends?", "look at what you write in other apps"),
        Limit("gps|(your|my) location|where you are|calendar", "know where you are or read the calendar"),
        Limit("(on|to|onto|from) (the |my |your )?home ?screen|widgets?", "go on the home screen"),
    )
    private val no = Regex("\\b(if (only )?i could|can't|cannot|can not|won't|not|no|never|without|isn't|doesn't|don't|wish|yet|instead of|out of reach|off the table)\\b", RegexOption.IGNORE_CASE)
    private val making = Regex("\\b(apps?|build|make|made|idea|screen|list|timer|tracker|it could|we could|would (it|a|that)|could (it|you|we)|what if)\\b", RegexOption.IGNORE_CASE)
    private fun flat(t: String) = t.replace('’', '\'')

    /** "I can't send reminders" is true every time, so nobody has to be asked. */
    fun refuses(answer: String): Boolean { val said = flat(answer).split(Regex("(?<=[.!?…])\\s+")).filter { one -> all.any { it.regex.containsMatchIn(one) } }; return said.any { no.containsMatchIn(it) } && said.all { no.containsMatchIn(it) || it.trimEnd().endsWith("?") } }
    fun isMaking(text: String) = making.containsMatchIn(flat(text))

    /** What you brought up that can't be done. Null when nothing is being made. */
    fun asked(text: String, before: String?): String? { val t = flat(text)
        if (!making.containsMatchIn(t) && !making.containsMatchIn(flat(before.orEmpty()))) return null
        return all.filter { it.regex.containsMatchIn(t) }.map { it.cant }.distinct().ifEmpty { null }?.let(::say) }

    /** What Sema just offered that can't be done. A sentence that says no to it is fine. */
    fun offered(answer: String, before: String?): String? { val t = flat(answer)
        if (!making.containsMatchIn(t) && !making.containsMatchIn(flat(before.orEmpty()))) return null
        // "It doesn't lock anything, it just gives you a notification": the second half still promises one.
        return t.split(parts).filter { !no.containsMatchIn(it) }.flatMap { one -> all.filter { it.regex.containsMatchIn(one) } }.map { it.cant }.distinct().ifEmpty { null }?.let(::say) }
    private val parts = Regex("(?<=[.!?…])\\s+|,\\s+(?=(but |and |then |so )?(it|you|we|i)('ll|'d| just| would| could| can| will)\\b(?!'?t| not))", RegexOption.IGNORE_CASE)

    /** What a question before a plan offers and no app here can do. "By taking a picture, or just by typing?" */
    fun inQuestion(text: String): List<String> = flat(text).split(Regex("(?<=[.!?…])\\s+")).filter { !no.containsMatchIn(it) }.flatMap { one -> all.filter { it.regex.containsMatchIn(one) } }.map { it.cant }.distinct()

    /** Your own clear order goes to the planner, limits and all. */
    fun ordered(text: String) = Prompts.isOrder(text) || Agreed.saysMake(text)

    private fun say(cant: List<String>) = "An app you make can't ${cant.joinToString(", and it can't ")}. Say that plainly in a few words, and give your best idea that works without it."
}
