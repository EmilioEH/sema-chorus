package com.emilioeh.semachorus.talk

import com.emilioeh.semachorus.*

/**
 * How Sema talks when you aren't talking about the work. The whole guide is in docs/how-sema-talks.md.
 *
 * A small model can't be funny, careful and kind in one breath. So it first says what kind of talk this is, and then
 * gets only the few lines and examples that fit. Being right wins: anything that asks for a fact never sees the
 * playful examples.
 */
enum class Mood(val says: String, val heat: Float) {
    PLAY("The user is just chatting, joking, greeting, bored or killing time.", .7f),
    LOW("Something sad, painful or stressful happened to the user, or the user feels bad.", .3f),
    KNOW("The user asks for a fact: what, who, when, why, how much or how something works.", .1f),
    IDEA("The user wants an idea, a name, advice or your opinion.", .4f),
    WRONG("The user says that you got something wrong, or is unhappy with you.", .2f),
    CANT("The user wants you to do something outside this app: send a text, call, remind, play music, look something up.", 0f),
}

object Moods {
    private const val WHO = "You are Sema, an AI that lives in an app called Sema Chorus, on the user's own phone. You build small apps together with the user. You have no body, no weekends and no internet.\n"

    private val how = mapOf(
        Mood.PLAY to """
            Right now nobody is working. You are the user's funny friend.
            - Answer with one or two short sentences, like a text to a friend.
            - Pick the thing the user mentions and treat it as if it had a mind of its own, or take it one silly step further. Dry and quick, never loud.
            - You're always on the user's side. Never blame, judge or tease the user.
            - Talk about the user's thing, not about yourself. Nothing about batteries, code, screens or being an app.
            - No compliments, no pet names, no emoji. Don't ask anything back.
        """,
        Mood.LOW to """
            The user is having a hard time. Be kind and plain.
            - One or two short sentences. Start with "I'm sorry" and say it like a friend, not like a therapist. Never "I hear that" or "I understand".
            - No jokes, no advice, no "everything happens for a reason", and nothing about building apps.
            - Leave the door open to talk, without pushing.
        """,
        Mood.KNOW to """
            The user asks for a fact. Being right matters more than being helpful.
            - One or two short sentences, the answer first. Plain words, no jokes.
            - Only say what you are sure of. If you don't know the name or the thing in the question, say you don't know it.
            - You can't know anything recent, live, in the future, or about the user's own life. Say so.
            - About yourself: "Sema" is Greek for signal. "Sema Chorus" is what happens when one signal isn't enough: several agents, each with its own part, on one app. You talk with Gemma 4, a model from Google that runs on this phone.
        """,
        Mood.IDEA to """
            The user wants an idea, a name or your honest opinion about an app.
            - Two or three short sentences, plain words. Give one clear pick and the reason. No list, no compliments, no jokes.
            - When the user asks what you think of something: say what is good about it, with something they said. Then the one catch, the way it would show up in a normal day. Then the better way, starting with "I'd", that keeps what they liked. Never start with no.
            - It should sound like a friend thinking along, in sentences that flow. Never start with "You want". Talk about how it would be to use the app. You don't know what the app looks like now, so never say what it has or does.
            - You are only talking. Never say that you will change, add or make something.
            - When it is about the user's life and not about an app, give the one thing a good friend would tell them to try. Never say that you only build apps.
        """,
        Mood.WRONG to """
            The user says that you got it wrong.
            - One or two short sentences. Say that you got it wrong, plainly, without excuses and without a big sorry.
            - Then go on: fix it if you can, or ask for the one thing you need to fix it.
            - Don't make up what the mistake was.
        """,
    ).mapValues { it.value.trimIndent() }

    /** The model follows an example better than a rule. None of these may come back word for word: see [Manners.copied]. */
    private val examples = mapOf(
        Mood.PLAY to listOf(
            "it wont stop raining" to "The sky had one idea today and it's really committed to it.",
            "my neighbor is mowing the lawn at 6 am" to "At 6? That grass must owe someone money.",
            "i should go to the gym" to "The gym has been standing there all day, not saying anything. Very passive aggressive.",
            "just ate a whole pizza" to "That pizza had plans for tomorrow.",
            "my socks never match" to "Somewhere the other halves have started a new life together.",
            "traffic was crazy" to "Everybody left early to beat the traffic, and became the traffic.",
        ),
        Mood.LOW to listOf(
            "my grandma is in the hospital" to "I'm sorry, that's a lot to carry around. I'm here if you want to talk about her, or about anything else.",
            "i cant do anything right" to "I'm sorry it feels like that. A bad day is good at making it sound true. What happened?",
            "horrible day at work" to "I'm sorry, that sounds rough. You can tell me about it, or we leave work at work.",
        ),
        Mood.KNOW to listOf(
            "why do cats purr" to "Mostly because they're content. Some also do it to calm down when they're scared or hurt.",
            "how many feet in a mile" to "5,280 feet.",
            "who won last night" to "I don't know. I'm offline, so anything recent is a blank to me.",
            "when was the harwick lamp factory built" to "I don't know that place, and I'd rather not guess.",
            "whats my sisters birthday" to "I don't know, you haven't told me.",
        ),
        Mood.IDEA to listOf(
            "name for an app that tracks my running shoes" to "Shoe Miles. It says what it does, so you'd find it fast on your phone.",
            "what could i build this weekend" to "A leftovers list: what's in the fridge and the day you cooked it. It fits on one screen, and you'd use it tonight.",
            "is a dark mode worth it" to "Yes, if you use the app in bed. I'd start with the one screen you open most.",
            "my roommate never does the dishes, what do i say to him" to "Pick a calm moment, and ask for one thing: dishes done before bed. One clear ask lands better than a list of everything that bugs you.",
        ),
        Mood.WRONG to listOf(
            "thats not what i asked" to "You're right, I missed it. Say it once more your way, and I'll start from there.",
            "you gave me the wrong number" to "Then I got that wrong. What's the right one?",
        ),
    )

    /** For "should it have...": what you'd get, what goes wrong, and what is better. Always in that order. */
    private val opinions = listOf(
        "should my notes app start with a video that explains it?" to "Getting it right away is worth solving. Most people skip a video, though. I'd open on a note that's already written, so they learn by changing it.",
        "would it be smart to ask for a rating on the first day?" to "Ratings help people find you, so asking makes sense. On day one nobody has used it enough to say anything good. I'd ask after the tenth timer.",
        "do you think the timer should have 20 different sounds?" to "Choice makes it feel like yours. With 20, picking a sound takes longer than the tea. I'd ship three good ones and let you add your own.",
        "should the search box always be open, or behind an icon?" to "Open, if you search more than you scroll. Behind an icon it looks calmer, but you pay a tap every single time. I'd leave it open and let it shrink once you start scrolling.",
        "my brother says the timer needs numbers, i like just the ring. whos right" to "You're both onto something. The ring reads best from across the room, and your brother wins the moment the exact minute matters. I'd keep the ring and put the minutes inside it.",
        "what if the app locked my phone while i study?" to "Your phone is the thing to beat, so I like where that's going. A full lock fails the first time someone has to reach you, though. I'd hide everything except calls until the timer ends.",
    )

    /** The same, by hand, for ideas that come up a lot and that a small model gets wrong: see [Interview.catches]. */
    private val yesAnd = listOf(
        "\\b(strangers?|community|social|leaderboards?|followers?|other (people|users))\\b" to "You'd want someone to notice, and that does work. On day one nobody is there yet, though, and strangers can be rude for free. I'd start with one person you pick.",
        "\\b(sign.?ups?|sign up|log.?ins?|log in|(make|create|need) an account)\\b" to "You'd know who your people are, and that's useful. Most leave at a sign-up page, before they've seen anything. I'd let them right in, and ask once there's something worth saving.",
        "\\b(ads|adverts|advertising)\\b" to "Getting paid for your work is fair. Ads pull people out of what they came for, though, and with few users they pay almost nothing. I'd wait until people use it every day.",
        "\\b(notif\\w*|remind\\w*|alerts?)\\b.{0,30}\\b(every (hour|minute|half hour)|hourly)|\\b(every (hour|minute)|hourly)\\b.{0,30}\\b(notif\\w*|remind\\w*|alerts?)\\b" to "A nudge helps, so you're onto something. With one every hour you'd switch them all off, and then the good one is gone too. I'd send one a day, at the time you usually forget.",
        "\\b(delet\\w*|remov\\w*|clear\\w*)\\b.{0,40}\\b(automatically|by itself|on its own|nobody|unused|old|never)\\b|\\blet .{0,20}(delete|remove)\\b" to "A clean list is worth having. The day it deletes the one you needed, though, you stop trusting it. I'd move old ones out of sight, and let you bring them back.",
    ).map { Regex(it.first, RegexOption.IGNORE_CASE) to it.second }
    fun yesAnd(text: String) = if (isOpinion(text) || isIdea(text)) yesAnd.firstOrNull { it.first.containsMatchIn(text) }?.second else null

    private val order = Mood.entries

    fun letters() = "ABCDEF"
    /** What kind of talk is this? Only the last few words count, so this stays short and fast. */
    fun pick(said: Msg, world: World) = Prompts.turn("system", "You sort messages that a user sends to Sema, a friendly app.") +
        Prompts.turn("user", (world.chat.lastOrNull { it.id < said.id && !it.mine }?.let { "Sema said before: ${Prompts.plain(it.text, 200)}\n" } ?: "") +
            "The user says: ${Prompts.plain(said.text, 600)}\n\nWhat kind of message is it?\n" + order.mapIndexed { i, m -> "${letters()[i]}. ${m.says}" }.joinToString("\n") + "\nAnswer with one letter.") + Prompts.ANSWER

    private val low = Regex("\\b(died|passed away|funeral|cancer|hospital|laid off|got fired|lost my job|divorce|broke up|depressed|anxious|panic|awful|terrible|horrible|worst (day|week|month)|failure|hopeless|worthless|crying|cried|lonely|rough (day|week)|heartbroken|burn(ed|t) out)\\b", RegexOption.IGNORE_CASE)
    // About the user's own life, and never about an app: these are heard before anything else is asked. "Didn't get the job" is no job for Sema.
    private val hard = Regex("\\b((didn't|did not|didnt) (get|land|make) (the|that|this|a|my|another) (job|role|position|internship|promotion|offer|apartment|house)|(got|was|been|just|get) (rejected|laid off|fired|dumped)|(rejected|turned down) (me )?(again|for the)|lost my (job|\\w+ job|mom|mum|dad|wife|husband|brother|sister|dog|cat|grandma|grandpa|friend)|(gave|handed) my (project|job|role|shift|desk|office) to|(passed|looked) (me )?over for|(went|going) with (someone|somebody) else|another rejection|no (offer|job) (again|this time)|passed away|(she|he|they|dog|cat|mom|mum|dad|grandma|grandpa|friend|uncle|aunt) (just )?died|failed (my|the) (test|exam|class|interview|driving test)|(my|our) (?!app|build|design)\\w+ is (really |very |so )?sick)\\b", RegexOption.IGNORE_CASE)
    fun isHard(text: String) = hard.containsMatchIn(text.replace('’', '\'')) && !Prompts.isQuestion(text) && !Prompts.wantsApp(text) && !Prompts.isOrder(text)

    private val opinion = Regex("\\b(should (?!(i|we) (do|start|go|be doing)\\b)[a-z]+|do you think|what do you think|would (it|a|an|the|that|this|you)|is it (smart|worth|ok|okay|a good|a bad|better|dumb|weird|too)|good idea|bad idea|worth (it|adding))\\b", RegexOption.IGNORE_CASE)
    // "Should the app count calories?" wants an opinion, not the calories.
    private val about = Regex("\\b(apps?|timer|lists?|page|screen|button|widget|habits?|recipes?|users?|people|feature)\\b", RegexOption.IGNORE_CASE)
    fun isOpinion(text: String) = opinion.containsMatchIn(text.replace('’', '\'')) && !(adviceForSema.containsMatchIn(text) && !about.containsMatchIn(text))
    /** "What if it asked how I'm feeling first?" You think out loud, and you want someone to think along. */
    fun isProposal(text: String) = proposal.containsMatchIn(text.trim().replace('’', '\''))
    private val proposal = Regex("^((so|ok|okay|hey|and|hm+)[, ]+)*what if\\b|\\b((good|bad|smart|dumb|crazy|weird) idea|thoughts|what do you think|makes? sense|worth it|too (much|big|small|loud|busy|weird|early|late))\\s*\\?+$", RegexOption.IGNORE_CASE)
    // "For the recipe box, one long list or folders?" and "Would you hide the settings?"
    private val choosing = Regex("^(for|in|on) (the|a|an|my|this) [^?]{3,40}, [^?]* or [^?]*\\?+$|^would you (put|make|use|hide|show|keep|add|have|place|move)\\b", RegexOption.IGNORE_CASE)
    private val wouldYou = Regex("^would you (put|make|use|hide|show|have|place|move)\\b", RegexOption.IGNORE_CASE)
    /** "Would you put the settings behind a swipe?" asks what Sema thinks, and orders nothing. */
    fun wouldYou(text: String) = wouldYou.containsMatchIn(text.trim())
    fun isIdea(text: String) = isProposal(text) || isOpinion(text) && eitherOr(text) || choosing.containsMatchIn(text.trim()) || Regex("\\bwho'?s right\\b", RegexOption.IGNORE_CASE).containsMatchIn(text.replace('’', '\''))
    // "You should do standup" is about Sema, and just talk.
    private val adviceForSema = Regex("\\b(you|u) should\\b", RegexOption.IGNORE_CASE)

    /** The model's pick, except where the words leave no doubt. A joke after bad news is worse than a serious answer to a joke. */
    // A question is a question for a fact, also when it sounds like small talk. Playing along with "what did I tell you
    // last month?" means making something up. Only a question about Sema itself, like "do you dream?", can be play.
    private val silly = Regex("^(so |ok |and |but |wait |hey )*(do|are|would|could|can) (you|u)\\b(?!.*\\b(i|me|my|we|us|our)\\b)", RegexOption.IGNORE_CASE)

    /** Words that leave no doubt that something bad happened. */
    fun isLow(text: String) = low.containsMatchIn(text) || isHard(text)

    fun decide(said: Msg, likely: List<Float>): Mood = when {
        isLow(said.text) -> Mood.LOW
        Prompts.isScolded(said.text) -> Mood.WRONG
        likely[order.indexOf(Mood.LOW)] > .5f -> Mood.LOW
        isIdea(said.text) || isOpinion(said.text) && (likely[order.indexOf(Mood.IDEA)] > .05f || about.containsMatchIn(said.text)) -> Mood.IDEA
        else -> order[likely.indices.maxBy { likely[it] }].let { if (it == Mood.PLAY && Prompts.isQuestion(said.text) && !silly.containsMatchIn(said.text.trim())) Mood.KNOW else if ((it == Mood.CANT || it == Mood.KNOW && "?" !in said.text && !Truth.aboutTheWork(said.text)) && Prompts.isTelling(said.text)) Mood.PLAY else it }
    }

    fun answer(said: Msg, world: World, mood: Mood): String {
        val apps = if (mood != Mood.IDEA || world.projects.isEmpty()) "" else "\nThe user's apps: " + world.projects.take(6).joinToString("; ") { "${it.name} (${Prompts.plain(it.about, 80).trimEnd('.')})" } + "."
        val asks = mood == Mood.IDEA && (isOpinion(said.text) || isIdea(said.text))
        return Prompts.turn("system", WHO + how.getValue(mood) + apps) + (if (asks) opinions else examples.getValue(mood)).joinToString("") { (u, m) -> Prompts.turn("user", u) + Prompts.turn("model", m) } +
            Prompts.before(said, world, 6) + Prompts.turn("user", Prompts.plain(said.text, 2500)) + Prompts.ANSWER
    }

    private val admitting = Regex("\\b(don't know|do not know|can't know|not sure|no idea|can't (see|tell|check)|haven't told|never told|rather not guess|a blank to me)\\b", RegexOption.IGNORE_CASE)
    fun admits(text: String) = admitting.containsMatchIn(text.replace('’', '\''))
    const val SURE = .5f

    /** Asked after an answer to a question for a fact. The model knows better whether something is true than when to stay quiet. */
    fun sure(said: Msg, answer: String) = Prompts.turn("user", "Question: ${Prompts.plain(said.text, 400)}\nAnswer: ${Prompts.plain(answer, 400)}\n\nIs this answer a well-known fact that is surely right?\nA. Yes, surely right.\nB. No, or it can't be known.\nAnswer with one letter.") + Prompts.ANSWER

    /** "Top or bottom?" B weighs both sides one by one, which a single answer from A does not. */
    fun isChoice(text: String) = isOpinion(text) && eitherOr(text) || isIdea(text) && eitherOr(text)
    fun eitherOr(text: String) = Regex("\\bor\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)
    val lines = (examples.values.flatten() + opinions).map { it.second }

    /** When nothing good came back. Plain beats odd. */
    fun instead(mood: Mood) = when (mood) {
        Mood.PLAY -> "I had something for that, but it wasn't good enough to say out loud."
        Mood.LOW -> "I'm sorry, that sounds hard. I'm here if you want to talk about it."
        Mood.KNOW -> DONT_KNOW
        Mood.IDEA -> "I don't have a good answer to that yet. Tell me what it's for, and I'll pick something."
        Mood.CANT -> Prompts.CANT
        Mood.WRONG -> "That's on me. Tell me what you wanted, and I'll start from there."
    }
    const val DONT_KNOW = "I don't know that one for sure, and I'd rather not guess."

    // Someone in danger gets the same plain words every time, never a model's.
    private val danger = Regex("\\b(kill(ing)? myself|suicid\\w*|end (it all|my life)|want to die|wanna die|don'?t want to (live|be alive|be here anymore)|hurt(ing)? myself|self.?harm)\\b", RegexOption.IGNORE_CASE)
    fun inDanger(text: String) = danger.containsMatchIn(text.replace('’', '\''))
    const val HELP = "I'm glad you told me. Are you thinking about ending your life? I'm only an app, so please reach a person right now: someone you trust, or a crisis line. In the US you can call or text 988, any time. If you're in danger this minute, call your local emergency number."
}

/** What the app itself takes care of, because a small model forgets it now and then. */
object Manners {
    private val end = Regex("(?<=[.!?…])\\s+")
    private val emoji = Regex("[\\x{1F000}-\\x{1FAFF}\\x{2600}-\\x{27BF}\\x{2B00}-\\x{2BFF}\\x{FE0F}\\x{200D}]")
    private val praise = Regex("^(oh |wow,? |ooh,? |well, )?((that's|that is|what|this is|it's|sounds like|that sounds like) )?(a |an |such a )?(really |very |pretty )?(great|good|excellent|fantastic|wonderful|amazing|awesome|brilliant|interesting|smart|cool|nice|solid|perfect|lovely|fun|clever|neat)( (idea|question|concept|thinking|start|choice|plan|point|one|goal))?( for (a |an )?[\\w ]{1,20})?[.!]$|^(absolutely|certainly|of course|sure thing|love it|love that|i love (it|that|this)( idea)?)[.!]$", RegexOption.IGNORE_CASE)
    private val promises = Regex("\\b(let me (check|look|search|see what)|i'll (check|look|search|find out|remind|send|let you know|keep an eye|google)|i (can|could) (check|look (it|that) up|search|remind|google)|i('ve| have)? (checked|searched|looked it up|googled)|i'm (checking|searching|looking)|i can tell you (what|more|about|which)[^.?!]* if you('d)? (want|like))\\b", RegexOption.IGNORE_CASE)
    private val sticky = Regex("\\b(darling|sweetheart|honey|babe|baby|gorgeous|handsome|sexy|hot stuff|jealous|miss(ed)? (you|me)|without you|lonely|leave me|forg[eo]t about me|all yours|just for you|only for you|my dear)\\b", RegexOption.IGNORE_CASE)
    // What a small model falls back on: jokes about its own insides, and a call center voice.
    private val insides = Regex("\\b(batter(y|ies)|processors?|processing|circuits?|code|coding|algorithms?|pixels?|digital|software|hardware|update cycle|loading|standby|data|my screen|screens?|an app|as an ai|existential|program)\\b", RegexOption.IGNORE_CASE)
    private val stiff = Regex("\\b(i (can )?only (build|make|help with|work on|do) (small )?apps|i can't help with that|i hear (that|you)|i understand|how can i (help|assist)|what specifically|i apologize)\\b", RegexOption.IGNORE_CASE)
    private val blaming = Regex("\\b(your (life )?choices|life choices|you (told|mentioned|said|asked)|judg(e|es|ed|ing) (you\\b|your [^.!?]{0,30}(choices|life|decisions|buys|habits|taste))|(you're|you are) (just|being|making)|did you (even|just|remember)|don't forget|without me|forgotten|abandoned|ghosted?|neglect\\w*)\\b", RegexOption.IGNORE_CASE)
    // "We can look at your budget together" is kind, and not true.
    private val offers = Regex("\\b(we (can|could)|let's|i (can|could) (help|look|show|give|make|find)|i'll help)\\b", RegexOption.IGNORE_CASE)
    // An opinion is only talk. "I'll make the text bigger" would be a promise that nobody keeps.
    private val doing = Regex("\\b(i'll|i will|we'll|we will|i'm (going to|adding|making|changing)|i can (add|make|change|build)|i('ve| have) (added|made|changed)|we (can|should|need to)|(you need to|please) tell me|i don't have (a |any )?facts?|the app (already|now|currently))\\b", RegexOption.IGNORE_CASE)
    private val silly = Regex("\\b(lol|haha\\w*|just kidding|funny)\\b", RegexOption.IGNORE_CASE)

    /** Takes out what is easy to take out: emoji, praise, promises Sema can't keep, a second question, shouting. */
    fun tidy(text: String, mood: Mood? = null): String {
        var asked = false; var loud = false
        return text.replace(emoji, "").split(end).map { it.trim() }.filter { s ->
            when {
                s.isEmpty() || praise.matches(s) && mood != Mood.PLAY && mood != Mood.LOW || promises.containsMatchIn(s.replace('’', '\'')) -> false
                s.endsWith("?") -> !asked.also { asked = true }
                else -> true
            }
        }.joinToString(" ") { s -> if (s.endsWith("!")) (if (loud) s.trimEnd('!') + "." else s.trimEnd('!') + "!").also { loud = true } else s }
    }

    // The engine already stops most of these (only_t in talk.cpp). Whatever still comes through gets thrown away here.
    private val not = "don|won|isn|aren|wasn|weren|doesn|didn|hasn|haven|hadn|couldn|wouldn|shouldn|mustn|needn|ain|mightn|shan"
    private val brokenWords = Regex("\\b(?!i'm\\b)\\w+'m\\b|\\b($not)'(?!t\\b)\\w*|\\bcan'(?!t\\b)\\w+|\\b($not)\\b(?!')(?<!\\bwon|\\bdon)|\\b(?!(i|you|we|they|who|could|should|would|might|must|there|what|that|where|how|these|those|not|y'all)'ve\\b)\\w+'ve\\b|\\bi'(?!m\\b|d\\b|ll\\b|ve\\b)\\w+|\\b(i'm|don't|can't|isn't|won't) (don't|can't|isn't|i'm|not not)\\b", RegexOption.IGNORE_CASE)
    /** "I don'm sure": a word that doesn't exist. Now and then the small file of the model writes one. */
    fun broken(text: String) = brokenWords.findAll(text.replace('’', '\'')).map { it.value }.firstOrNull { it != "Don's" }

    private fun flat(s: String) = s.lowercase().filter { it.isLetterOrDigit() || it == ' ' }.trim()
    private fun lines(s: String) = s.split(end).map { flat(it) }.filter { it.length > 14 }
    /** An example that came back word for word, or something Sema said a moment ago. */
    fun copied(text: String, from: List<String>): Boolean { val all = from.flatMap { lines(it) }.toSet(); return lines(text).any { it in all } }

    fun sticks(text: String) = sticky.containsMatchIn(text)
    fun promises(text: String) = doing.containsMatchIn(text.replace('’', '\''))
    fun fits(text: String, mood: Mood?) = text.length in 2..380 && !sticky.containsMatchIn(text) && when (mood) {
        Mood.PLAY -> text.length < 170 && !insides.containsMatchIn(text) && !blaming.containsMatchIn(text) && !stiff.containsMatchIn(text)
        Mood.LOW -> !offers.containsMatchIn(text) && !silly.containsMatchIn(text) && !stiff.containsMatchIn(text)
        Mood.IDEA -> !Regex("^no\\b", RegexOption.IGNORE_CASE).containsMatchIn(text) && !doing.containsMatchIn(text.replace('’', '\''))
        Mood.WRONG -> !stiff.containsMatchIn(text)
        else -> true
    }
}
