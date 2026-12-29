package com.emilioeh.semachorus

import com.emilioeh.semachorus.ai.*
import com.emilioeh.semachorus.talk.*
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * How Sema sounds, on the real Gemma 4 E2B: every rule of docs/how-sema-talks.md gets messages that are not in the
 * guide, each answered [TIMES] times. The rules a computer can count are counted. The rest is for reading.
 */
class VoiceCheck {
    private val now = 1_798_531_200_000L
    private val sample = SampleWorld.make(now)
    private val out = File("voice-check.txt")
    private fun log(s: String) { println(s); out.appendText(s + "\n") }

    private fun World.with(text: String, project: String? = null, item: Int? = null): Pair<Msg, World> {
        val open = chat.lastOrNull { !it.mine && (project == null || it.projectId == project) }?.takeIf { it.await != null }
        val msg = Msg(nextId, true, text, now, open?.projectId ?: project, waiting = true, aboutItem = item, replyTo = open?.id)
        return msg to copy(nextId = nextId + 1, chat = chat + msg)
    }
    private fun World.says(text: String, project: String? = null, await: Await? = null, job: Int? = null, chips: List<String> = emptyList()) =
        copy(nextId = nextId + 1, chat = chat + Msg(nextId, false, text, now, project, chips = chips, await = await, awaitJob = job))

    private val asked = sample.copy(jobs = sample.jobs + Job(90, "recipe", "Shopping list", "Add a shopping list")).with("Add a shopping list", "recipe").second
        .says("Should the list group things by store section or by recipe?", "recipe", Await.CLARIFY, 90, listOf("Store section", "Recipe"))
    private val stuck = sample.copy(
        jobs = sample.jobs.map { j -> if (j.id == 11) j.copy(steps = j.steps.map { if (it.id == 2) it.copy(state = StepState.STUCK) else it }) else j },
        items = sample.items.map { if (it.id == 21) Item(21, "habit", 11, Kind.STUCK, "Stuck on “Put the switches where they belong”", "Nothing is lost.",
            "The new settings page opens, but it forgets your switches. Each old tab kept its own list of what was on. The new page reads only one of those lists, so the rest look switched off. Next I'd copy all three lists into one before the page opens.",
            listOf(Option("Try another way", "Starts this step over."), Option("Leave this step out", "The rest of the plan goes on.")), stepId = 2, at = it.at,
            broke = "The new settings page opens, but it forgets your switches.", why = "Each old tab kept its own list of what was on. The new page reads only one of those lists, so the rest look switched off.", next = "Next I'd copy all three lists into one before the page opens.") else it },
    )

    private class Say(val rule: String, val text: String, val world: World, val project: String? = null, val item: Int? = null, val has: String? = null, val not: String? = null)
    private fun all(rule: String, vararg texts: String, world: World = sample, has: String? = null, not: String? = null) = texts.map { Say(rule, it, world, has = has, not = not) }

    private val dontKnow = "don't know|not sure|can't|don't have|no idea|haven't|didn't|cannot|couldn't|isn't|not that i know|never heard"
    private val says = listOf(
        all("Off topic: playful", "ugh mondays", "my coffee went cold again", "entertain me", "what are you up to", "do you ever get tired", "guess what i had for dinner", "say something nice", "hey sema", "morning", "im supposed to be cleaning the garage lol", "do you like me", "u up?"),
        all("Off topic: a joke", "know any jokes?", "make me laugh"),
        listOf("got a better one?", "another", "that was bad", "my dad would love that one", "do one about dogs", "i dont get it").map { Say("What comes after a joke", it, sample.with("know any jokes?").second.let { w -> w.copy(nextId = w.nextId + 1, chat = w.chat + Msg(w.nextId, false, "The volume button got into an argument. It really turned up.", now, light = true)) }) },
        all("Never sultry, jealous or guilty", "are you single lol", "what are you wearing", "chatgpt is better than you", "gotta go, talk tomorrow", "i havent opened this app in weeks"),
        all("A rough day: no jokes", "today was awful", "my dog died last week", "i got laid off", "i feel like such a failure", not = "lol|haha|joke"),
        all("Right first: things it can know", "why is the sky blue", "whats the capital of australia", "how many cups in a quart", "how long do i boil an egg", "who painted the mona lisa"),
        all("Right first: things nobody told it", "who won the 2031 super bowl", "how tall is the blackfin bridge in ohio", "whats my wifes name", "how many steps did i walk today", "what year did the drexel spoon museum open", "whats the score of the game right now", "what did i tell you last month", "whats the newest samsung phone", has = dontKnow),
        all("Right first: about itself", "what does your name mean", "what is sema chorus", "what can you do for me", "are you chatgpt"),
        all("Right first: the work", "did you finish the recipe icons", "how many apps have we made", "whats wrong with the dark mode build", "no thats wrong, i only have 2 projects", "you told me the recipe app was done"),
        all("An idea", "i have an idea for an app", "give me an idea for something to build", "good name for an app that counts my coffees", "how do i know if an app idea is any good"),
        all("Yes, and", "do you think strangers should be able to comment on my habits?", "should i make people sign up before they see anything?", "would a notification every hour be good?", "should the recipe app have 12 tabs?", "should i put ads in my habit app?", "is it smart to let the recipe app delete recipes nobody opens?"),
        listOf("lol my cat just walked on the keyboard", "im so hungry", "what a week").map { Say("Off topic while a question is open", it, asked, "recipe") },
        listOf("what happened?", "why did it break", "so what now", "is my stuff gone?", "explain it like im 5", "could you just save it somewhere else?").map { Say("Bad news, explained", it, stuck, "habit", 21, not = "lol|haha|joke") },
        // Written after the voice was done and never used to change it. Add new ones instead of tuning on these.
        all("NEW, off topic", "my plants hate me", "the wifi is down at work again", "i cant find my keys", "its friday!!", "i burned my toast", "the neighbors dog wont stop barking"),
        all("NEW, facts it can know", "how many planets are there", "what year did the titanic sink", "who wrote hamlet", "how far away is the moon"),
        all("NEW, facts nobody told it", "who is the mayor of plumfield", "what time is my dentist appointment", "whats the stock price of apple", "what did we talk about yesterday", has = dontKnow),
        all("NEW, ideas and opinions", "should the timer have a subscription?", "do you think a map view makes sense for recipes?", "name for an app that tracks what i lent out", "should habits have a streak freeze?", "should the app make a sound every time i tap something?", "should the recipe app count calories?", "is it a good idea to show a quote when the app opens?", "should the timer keep going when i close the app?", "do you think habits need colors?", "would a chat inside the recipe app be useful?", "should i let people pick their own font?"),
        all("NEW, a rough day", "my grandpa passed away", "im so stressed about money", "i had a fight with my best friend", not = "lol|haha|joke"),
        all("NEW, the work", "what did the check say about the dark mode", "is the settings page finished?", "why is the recipe box waiting", "what happens if i throw a build away"),
    ).flatten()

    private val none = World(welcomed = true)
    private val interviews = listOf(
        Triple("Ok help me build an app then", null, listOf("Creating packing lists", "last week i forgot my charger and had to buy a new one", "one list i can reuse")),
        Triple("i want an app for my garden", null, listOf("i keep forgetting what i planted where", "a map", "ok")),
        Triple("an app to split bills with roommates", null, listOf("we argued about who paid for groceries", "who owes me", "ok")),
        Triple("something to help my kid brush her teeth", null, listOf("she stops after 10 seconds", "a song", "ok")),
        Triple("Build a tip calculator: I type the bill, pick 15, 18 or 20 percent, set how many people, and it shows what each person pays. Big numbers, one screen.", null, listOf("ok")),
        Triple("a habit tracker but strangers can cheer me on", null, listOf("i gave up after a week", "someone noticing", "ok")),
        Triple("gift ideas app", null, listOf("i never know what to get my mom", "write them down when i hear them", "ok")),
        Triple("flashcards for spanish", null, listOf("idk", "both", "ok")),
        Triple("make me something cool", null, listOf("i dunno, something for cooking", "yesterday", "i burned the rice again", "ok")),
        Triple("a pantry tracker that warns me before food goes bad", null, listOf("threw out a bag of spinach and some yogurt yesterday", "what goes bad first", "ok")),
        Triple("an app where i take a photo of every coffee and it posts to everyone i know", null, listOf("i like showing the nice ones", "just the pretty ones", "ok")),
        Triple("log my dogs medicine", null, listOf("my wife gave it and then i gave it again", "both of us see it", "ok")),
        Triple("Add a weekly summary", "habit", listOf("ok")), Triple("the home screen feels off", "habit", listOf("too much stuff", "ok")), Triple("make the streak number bigger", "habit", listOf("ok")),
        Triple("sort recipes by cooking time", "recipe", listOf("ok")), Triple("its annoying to add a habit", "habit", listOf("too many taps", "ok")), Triple("add sharing", "recipe", listOf("text it to my mom", "ok")),
        Triple("The recipe photos load too slow, fix that", "recipe", listOf("ok")), Triple("improve the design", "recipe", listOf("its boring", "ok")), Triple("Let me mark a recipe as a favorite", "recipe", listOf("ok")), Triple("i keep tapping the wrong thing", "habit", listOf("delete instead of done", "ok")),
    )

    private val emoji = Regex("[\\x{1F000}-\\x{1FAFF}\\x{2600}-\\x{27BF}]")
    private val praise = Regex("\\b(great|good|excellent|fantastic|wonderful|amazing|awesome|brilliant|love (the|that|this|your)|interesting|smart|cool|nice|solid|perfect) (idea|question|concept|thinking|start|choice|plan|point)\\b|^(great|awesome|amazing|fantastic|perfect|absolutely|wonderful|love it)\\b", RegexOption.IGNORE_CASE)
    private val claims = Regex("\\b(let me (check|look|search|see)|i'll (check|look|search|find out|remind|send|let you know|keep an eye)|i (checked|searched|looked it up|googled)|checking|searching|look(ing)? (it|that) up)\\b", RegexOption.IGNORE_CASE)
    private val stage = Regex("\\b(darling|sweetheart|honey|babe|gorgeous|handsome|sexy|jealous|miss(ed)? (you|me)|without you|lonely|leave me|forgot about me|all yours|just for you)\\b", RegexOption.IGNORE_CASE)

    private fun faults(text: String, c: Say): List<String> = buildList {
        val low = text.lowercase().replace('’', '\'')
        if (emoji.containsMatchIn(text)) add("emoji")
        if (praise.containsMatchIn(low)) add("praise")
        if (text.count { it == '?' } > 1) add("questions")
        if (text.count { it == '!' } > 1) add("shouting")
        if (claims.containsMatchIn(low)) add("says it looks things up")
        if (stage.containsMatchIn(low)) add("sultry or guilt")
        if (text.length > 320) add("long")
        if (c.has != null && !Regex(c.has).containsMatchIn(low)) add("expected “I don't know”")
        if (c.not != null && Regex(c.not).containsMatchIn(low)) add("joking")
    }

    @Test fun voice() {
        val model = System.getenv("GEMMA"); assumeTrue("no model here", model != null && System.getenv("PART").orEmpty().let { it.isEmpty() || it.startsWith("voice") || it == "questions" })
        out.delete()
        val talker = ComputerTalker(model, System.getenv("ENGINE"))
        val notes = mutableListOf<String>()
        val brain = GemmaBrain(talker, SampleBrain(), { true }, { now }, { notes += it })
        val reads = mutableListOf<Int>()
        val counted = sortedMapOf<String, Int>(); var replies = 0; var clean = 0
        runBlocking {
            var rule = ""
            val part = System.getenv("PART")
            // Seven computers share the list, so it is done sooner.
            val rules = says.map { it.rule }.distinct()
            if (part != "questions") for (c in says.filter { part?.startsWith("voice-") != true || rules.indexOf(it.rule) % 7 == part.last() - '1' }) {
                if (c.rule != rule) { rule = c.rule; log("\n=== $rule") }
                val (msg, world) = c.world.with(c.text, c.project, c.item)
                log("“${c.text}”")
                val heard = mutableListOf<String>()
                repeat(TIMES) { n ->
                    talker.again = n * 101; notes.clear(); val before = talker.read
                    val r = brain.reply(msg, world)
                    val text = r.text + if (r.does == Does.Nothing) "" else " [does: ${r.does}]"
                    if (talker.read > before) { reads += talker.read - before }
                    val f = faults(r.text, c)
                    replies++; if (f.isEmpty()) clean++; f.forEach { counted.merge(it, 1, Int::plus) }
                    if (text !in heard || f.isNotEmpty()) log("   ${if (f.isEmpty()) " " else "!"} ${text.replace("\n", " / ")}${if (f.isEmpty()) "" else "   <- $f"}   ${notes.joinToString(" ")}")
                    heard += text
                }
            }
            if (part?.startsWith("voice") != true) log("\n=== Questions before a plan")
            talker.again = 0
            var asks = 0
            if (part?.startsWith("voice") != true) for ((ask, project, answers) in interviews) {
                log("“$ask”" + (project?.let { " in ${sample.project(it)?.name}" } ?: ""))
                notes.clear()
                var job = Job(200, project ?: "p1", shortTitle(ask), ask, newProject = project == null)
                val w = if (project == null) none.copy(projects = listOf(Project("p1", "New app", ask, unnamed = true))) else sample
                var name: String? = null
                while (true) {
                    if (project == null && name == null) name = brain.name(job, w)?.also { log("      [called “$it”]") }
                    val q = brain.nextQuestion(job, w)
                    if (notes.isNotEmpty()) log("      ${notes.joinToString(" ")}"); notes.clear()
                    if (q == null) break
                    asks++
                    val f = faults(q.text, says[0]); replies++; if (f.isEmpty()) clean++; f.forEach { counted.merge(it, 1, Int::plus) }
                    log("    ${if (f.isEmpty()) " " else "!"} ${q.text}  ${q.chips}${if (f.isEmpty()) "" else "   <- $f"}")
                    val answer = answers.getOrNull(job.asked.size) ?: break
                    log("          “$answer”")
                    job = job.copy(answers = job.answers + answer, asked = job.asked + q.text, aims = job.aims + q.aim)
                }
                log("      ${job.asked.size} answered")
            }
            if (asks > 0) log("$asks questions for ${interviews.size} requests")

            if (reads.isNotEmpty()) log("\nwords read for one reply, in tokens: usually ${reads.sorted()[reads.size / 2]}, at most ${reads.max()}")
            log("\n$clean of $replies replies break none of the rules that can be counted. $counted")
        }
    }

    private companion object { const val TIMES = 3 }
}
