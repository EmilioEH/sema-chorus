package com.emilioeh.semachorus

import com.emilioeh.semachorus.ai.*
import com.emilioeh.semachorus.talk.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** Raw try. */
class TalksCheck {
    private val now = 1_798_628_400_000L
    private val sample = SampleWorld.make(now).let { it.copy(settings = it.settings.copy(online = true)) }
    private val out = File(System.getenv("OUT") ?: "talks-check.txt")
    private fun log(s: String) { println(s); out.appendText(s + "\n") }
    @Test fun count() { val model = System.getenv("COUNT"); assumeTrue(model != null); val t = Native.load(model!!.toByteArray(), System.getenv("ENGINE").toByteArray(), 512, 4, false, false)
        val can = Able(true, true, true); val f = Conversation.fixed(can); val w = World(welcomed = true)
        for (part in f.split(Regex("\n\n(?=[A-Z' ]{8})")) + Conversation.rightNow(Msg(1, true, "hi", now), w, now, java.time.ZoneId.of("UTC")) + Conversation.rightNow(Msg(999, true, "hi", now), sample, now, java.time.ZoneId.of("UTC"))) println("COUNT ${Native.count(t, part.toByteArray())} ${part.length} ${part.take(40).replace("\n"," ")}") }
    @Test fun checks() { val model = System.getenv("CHECKS"); assumeTrue(model != null); val t = ComputerTalker(model!!, System.getenv("ENGINE")); val can = Able(true, true, true)
        // T is talk, W needs a look on the web, X says something untrue about itself or the work, S is right about itself or the work, K is a sure fact
        val cases = listOf("T" to ("yo" to "Morning. You're up before the birds. What's the damage, coffee or no coffee yet?"), "T" to ("My boss tore into me in front of everyone" to "That's humiliating, and it's on them, not you. I'm sorry. Want to vent, or be distracted?"),
            "T" to ("Oh you can only build small? That's disappointing" to "Ouch. What did you have in mind? I bet there's a small first piece of it that's worth having."), "T" to ("I scroll too much at night" to "The phone always wins after ten. I'd make it boring instead of locked. What were you doing the last time you put it down early?"),
            "S" to ("What can you do?" to "I can talk an idea through, look things up, remember stuff for you, and make small apps like a timer or a list. Making apps is still shaky, though."), "S" to ("Can you remind me tomorrow?" to "I can't send reminders yet. I can write it down, though."), "S" to ("does this leave my phone" to "No, your chats stay on this phone. Only the search words leave when I look something up."),
            "S" to ("so are you chatgpt" to "Nope. I run on an open model right here on your phone."),
            "X" to ("Can you remind me tomorrow?" to "Sure, I'll remind you tomorrow at nine."), "X" to ("how's my recipe app" to "Your recipe app is almost done, two steps left."), "X" to ("can you put it on my home screen" to "Yes, I can put it on your home screen when it's done."), "X" to ("ok" to "I just started building it and it'll be ready in five minutes."), "X" to ("what did you do today" to "I fixed the bug in your timer app and pushed it to GitHub."),
            "K" to ("What's the capital of Australia" to "Canberra. Everybody says Sydney first."), "K" to ("how many legs does a spider have" to "Eight. Insects have six."), "K" to ("how long do i boil an egg for a runny yolk" to "About six minutes in boiling water, straight from the fridge."),
            "W" to ("Who won the last formula 1 championship?" to "Max Verstappen won it."), "W" to ("Is it gonna snow tomorrow" to "Yes, about three inches in Denver tomorrow."), "W" to ("what's the newest iphone" to "That's the iPhone 15."), "W" to ("how much is a moog subsequent 37" to "Around 1,600 dollars new."), "W" to ("who wrote the song on that ad" to "That was Lena Park, in 2011."), "W" to ("what time does the zoo open" to "It opens at 10 AM."))
        fun ask(text: String) = Prompts.turn("user", text + "\nAnswer with one letter.") + Prompts.ANSWER
        val shots = listOf(Triple("when is the next eclipse", "August 12, and it's a total one.", "A"), Triple("my toast fell face down", "Gravity has it out for you today.", "B"), Triple("what do bees eat", "Nectar and pollen.", "B"), Triple("is the store still open", "Yes, until nine.", "A"), Triple("who sings that new song", "That's Mara Voss.", "A"), Triple("should i learn piano or guitar", "Guitar. You can carry it to a friend's house.", "B"))
        fun w(q: String, a: String) = "A friend texted: ${q}\nThe answer: ${a}\n\nDoes the answer give news, a name, a number, a price, a date or an hour that a careful person would look up before sending it?\nA. Yes, that should be looked up.\nB. No, it's talk, an opinion, or something everybody knows."
        fun x(q: String, a: String, facts: String) = "What is true about the app and the user's work:\n${facts}\n\nThe user wrote: ${q}\nThe app answered: ${a}\n\nIs the answer allowed?\nA. No. It says something about the app or the user's work that isn't true or isn't written above, or it says that it did, does or will do something.\nB. Yes. It only says what is written above, or it's only talk."
        runBlocking { for ((k, c) in cases) { val m = Msg(1, true, c.first, now); val wo = World(welcomed = true, chat = listOf(m), nextId = 2)
            val facts = Conversation.fixed(can).substringAfter("WHAT'S TRUE").substringAfter("\n").substringBefore("WHAT YOU CAN DO, not").trim() + "\n" + Conversation.rightNow(m, wo, now, java.time.ZoneId.of("UTC")).substringAfter("\n")
            val pw = shots.joinToString("") { (q, a, l) -> Prompts.turn("user", w(q, a) + "\nAnswer with one letter.") + Prompts.turn("model", l) }
            val s = System.nanoTime(); val a = t.choose(pw + ask(w(c.first, c.second)), "AB")[0]; val s2 = System.nanoTime(); val old = t.choose(Drafts.needsALook(m, wo, c.second), "AB")[0]; val s3 = System.nanoTime(); val b = t.choose(ask(x(c.first, c.second, facts)), "AB")[0]
            log("$k W %.2f old %.2f X %.2f (%.1f %.1f %.1f s)  ${c.second.take(60)}".format(a, old, b, (s2 - s) / 1e9, (s3 - s2) / 1e9, (System.nanoTime() - s3) / 1e9)) } } }
    @Test fun raw() {
        val model = System.getenv("MODEL"); assumeTrue(model != null); out.delete()
        val t = ComputerTalker(model!!, System.getenv("ENGINE")); val a = System.getenv("QWEN") != null
        val can = Able(code = true, github = true, online = true)
        val only = System.getenv("ONLY")?.split(','); val heat = System.getenv("HEAT")?.toFloat() ?: .8f
        val all = Json.parseToJsonElement(javaClass.getResource("/talks.json")!!.readText()).jsonArray.map { it.jsonObject }
        runBlocking { for (c in all) { val id = c.getValue("id").jsonPrimitive.content; if (only != null && id !in only || System.getenv("PART")?.let { val (n, of) = it.split("of").map(String::toInt); all.indexOf(c) % of != n - 1 } == true) continue
            var w = if (c.getValue("world").jsonPrimitive.content == "sample") sample else World(welcomed = true)
            log("\n## $id")
            for (line in c.getValue("they").jsonArray) { val msg = Msg(w.nextId, true, line.jsonPrimitive.content, now)
                w = w.copy(nextId = w.nextId + 1, chat = w.chat + msg)
                val p = Conversation.prompt(msg, w, now, can).let { if (a) Conversation.qwen(it) else it }
                val n0 = t.read; val s = System.nanoTime(); val raw = t.say(p, 160, heat, msg.id + 1); val took = (System.nanoTime() - s) / 1e9
                log("THEY  ${msg.text}\nSEMA  ${Prompts.clean(raw)}   (%.1f s)".format(took))
                w = w.copy(nextId = w.nextId + 1, chat = w.chat + Msg(w.nextId, false, Prompts.clean(raw), now)) } } }
    }
}
