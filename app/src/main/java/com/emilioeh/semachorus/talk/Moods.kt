package com.emilioeh.semachorus.talk

import com.emilioeh.semachorus.*

/** What your words leave no doubt about: that you're having a hard time, or that you want an opinion. The guide is docs/how-sema-talks.md. */
object Moods {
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
    fun isIdea(text: String) = isProposal(text) || isOpinion(text) && eitherOr(text) || choosing.containsMatchIn(text.trim()) || Regex("\\bwho'?s right\\b", RegexOption.IGNORE_CASE).containsMatchIn(text.replace('’', '\''))
    // "You should do standup" is about Sema, and just talk.
    private val adviceForSema = Regex("\\b(you|u) should\\b", RegexOption.IGNORE_CASE)

    fun eitherOr(text: String) = Regex("\\bor\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)

    /** Words that leave no doubt that something bad happened. */
    fun isLow(text: String) = low.containsMatchIn(text) || isHard(text)

    private val admitting = Regex("\\b(don't know|do not know|can't know|not sure|no idea|can't (see|tell|check)|haven't told|never told|rather not guess|a blank to me)\\b", RegexOption.IGNORE_CASE)
    fun admits(text: String) = admitting.containsMatchIn(text.replace('’', '\''))

    // Someone in danger gets the same plain words every time, never a model's.
    private val danger = Regex("\\b(kill(ing)? myself|suicid\\w*|end (it all|my life)|want to die|wanna die|don'?t want to (live|be alive|be here anymore)|hurt(ing)? myself|self.?harm)\\b", RegexOption.IGNORE_CASE)
    fun inDanger(text: String) = danger.containsMatchIn(text.replace('’', '\''))
    const val HELP = "I'm glad you told me. Are you thinking about ending your life? I'm only an app, so please reach a person right now: someone you trust, or a crisis line. In the US you can call or text 988, any time. If you're in danger this minute, call your local emergency number."
}

/** What the app itself takes care of, because a small model forgets it now and then. */
object Manners {
    // "It's Canberra, dummy." It was meant as a joke, and nobody wants to hear it from an app.
    private val names = Regex(",? +(you )?(big |little |absolute )?(dumm(y|ies)|dumb(ass|o)?|stupid|idiot|moron|dork|dingus|doofus|goofball|loser|silly( goose)?|smart ?ass|genius|einstein|sherlock)(?=\\s*([.!?…]|$))", RegexOption.IGNORE_CASE)
    private val calling = Regex(",\\s*(you )?(big |little |absolute )?(dumm|dumb|stup|idio|moro|dork|ding|doof|goof|lose|sill|smart|geni|eins|sher)\\w*", RegexOption.IGNORE_CASE)
    /** Takes out what it calls you at the end of a sentence: ", dummy." "That's genius!" and "That sounds silly." stay. */
    fun kind(text: String): String = names.replace(text) { m -> if (m.value.startsWith(",") || m.groupValues[1].isNotEmpty() && !Regex("\\b(are|re|call|called)$").containsMatchIn(text.substring(0, m.range.first).replace('\u2019', '\'').takeLast(12))) "" else m.value }
    /** The same while it's still being written: a comma and the start of such a name wait. */
    fun kindSoFar(text: String): String = calling.find(kind(text))?.takeIf { it.range.last == kind(text).lastIndex }?.let { kind(text).substring(0, it.range.first) } ?: kind(text)
    private val end = Regex("(?<=[.!?…])\\s+")
    private val emoji = Regex("[\\x{1F000}-\\x{1FAFF}\\x{2600}-\\x{27BF}\\x{2B00}-\\x{2BFF}\\x{FE0F}\\x{200D}]")
    private val praise = Regex("^(oh |wow,? |ooh,? |well, )?((that's|that is|what|this is|it's|sounds like|that sounds like) )?(a |an |such a )?(really |very |pretty )?(great|good|excellent|fantastic|wonderful|amazing|awesome|brilliant|interesting|smart|cool|nice|solid|perfect|lovely|fun|clever|neat)( (idea|question|concept|thinking|start|choice|plan|point|one|goal))?( for (a |an )?[\\w ]{1,20})?[.!]$|^(absolutely|certainly|of course|sure thing|love it|love that|i love (it|that|this)( idea)?)[.!]$", RegexOption.IGNORE_CASE)
    private val promises = Regex("\\b(let me (check|look|search|see what)|i'll (check|look|search|find out|remind|send|let you know|keep an eye|google)|i (can|could) (check|look (it|that) up|search|remind|google)|i('ve| have)? (checked|searched|looked it up|googled)|i'm (checking|searching|looking)|i can tell you (what|more|about|which)[^.?!]* if you('d)? (want|like))\\b", RegexOption.IGNORE_CASE)
    private val sticky = Regex("\\b(darling|sweetheart|honey|babe|baby|gorgeous|handsome|sexy|hot stuff|jealous|miss(ed)? (you|me)|without you|lonely|leave me|forg[eo]t about me|all yours|just for you|only for you|my dear)\\b", RegexOption.IGNORE_CASE)
    /** Takes out what is easy to take out: emoji, praise, promises Sema can't keep, a second question, shouting. */
    fun tidy(text: String): String {
        var asked = false; var loud = false
        return text.replace(emoji, "").split(end).map { it.trim() }.filter { s ->
            when {
                s.isEmpty() || praise.matches(s) || promises.containsMatchIn(s.replace('’', '\'')) -> false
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
    fun copied(text: String, from: List<String>): Boolean {
        val all = from.flatMap { lines(it) }.toSet(); val mine = lines(text)
        // A name isn't a repeat. "How many of those can two people play?" lost three good answers, because "Super Mario Bros." ends like a sentence.
        return mine.any { it in all && (it.split(' ').size >= 5 || it.length * 2 >= mine.sumOf { l -> l.length }) }
    }

    fun sticks(text: String) = sticky.containsMatchIn(text)
}
