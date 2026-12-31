package com.emilioeh.semachorus.talk

import com.emilioeh.semachorus.*

/**
 * What the app knows about this very chat, without asking a model: whether an answer was looked up, where it came from,
 * and what you really wrote. On December 31, 2026 Sema agreed with something nobody had said, stood by it when asked, and
 * said "yep, I did a quick check" about an answer from its own head. The check afterwards found nothing wrong with any of
 * it: it only knows what is true about Sema and the work.
 */
object Record {
    private fun flat(t: String) = t.replace('\u2019', '\'').trim()
    private val sentence = Regex("(?<=[.!?…])\\s+")
    private const val LEAD = "^((so|ok|okay|hey|and|but|wait|hm+|um+|huh|oh|lol|cool|nice|sema|really|interesting|well)[,.!?]* +)*"

    // ---- did you look that up? ----

    private const val IT = "(that|this|it|those|these|them|all (of )?(that|this))"
    private val whence = Regex(LEAD + "(" +
        "(what|which)('s| is| are| was| were)? (the|your|ur) (sources?|evidence|proof)( (for|of|on|behind) $IT( one)?)?|(any|your|got (a|any)|do you have (a|any)|what) sources?( (for|on) $IT)?|sources?|says who|according to (who|whom|what)|" +
        "where('d|s| did| do| does)? (you |u |ya )?(even )?(get|got|find|found|read|hear|heard|see|saw|learn|come|comes|from)( all)?( $IT)?( come| comes)?( from)?|where('s| is| are) $IT (coming )?from|where (did|does|do|has|have) $IT (come|came|coming) from|how (do|did|would|can) (you|u) (even |actually |really )?know( $IT)?( for sure)?|" +
        "did (you|u) (just |actually |really |even )*(look (it )?up|search|check|google|verify|research|fact[- ]?check)( (first|online|before|(on )?the (internet|web|net)|google))*( or .{0,60})?|" +
        "(did |have |do )?(you|u) (just |actually |really |even )*(look(ed)?|search(ed)?|check(ed)?|google[d]?|find|found|get|got|read|research(ed)?|verif(y|ied)|fact[- ]?check(ed)?|mak(e|ing)|made)( for)? $IT( up)?( up)?( (first|online|yourself|somewhere|anywhere|just now|before|(on|from|off) (the )?(internet|web|net|google)|from somewhere|yet))*( or .{0,60})?|" +
        "(is|was|are|were) $IT (all )?(from|off) (the )?(internet|web|net|google|online|somewhere|your (own )?(head|memory))( or .{0,60})?|" +
        "(is|was|are|were) $IT (all )?(looked up|checked|researched|verified|sourced|a guess|guesses|made up|your (own )?guess)( or .{0,60})?|" +
        "(is|was) $IT (really |actually )?(true|right|legit|a fact|for real) or .{0,60}|(are|were) (you|u) (just )?(guessing|making $IT up)( or .{0,60})?" +
        ")( though| then| by the way| btw| exactly)?\\W*$", RegexOption.IGNORE_CASE)
    private val yesOrNo = Regex("$LEAD(did|have|do|is|was|are|were|you|u)\\b", RegexOption.IGNORE_CASE)
    private val made = Regex("\\b(mak(e|ing)|made)\\b", RegexOption.IGNORE_CASE)
    /** "You found that online?", "what's the source for that?", "did you check that". Only the app knows, so only the app answers. */
    fun asksWhence(text: String) = flat(text).let { t -> t.length < 120 && whence.containsMatchIn(t) && !(made.containsMatchIn(t) && !Regex("\\bup\\b", RegexOption.IGNORE_CASE).containsMatchIn(t)) }

    /** The answer that is meant: the last one that says something, and not the one about where that came from. */
    fun meant(said: Msg, world: World): Msg? {
        said.quotes?.let { q -> return world.chat.firstOrNull { it.id == q && !it.mine } }
        for (m in world.chat.filter { it.id < said.id && !it.mine && it.text.isNotBlank() }.takeLast(4).reversed()) {
            if (m.pages.isNotEmpty() || m.from != null) return m
            val asked = world.chat.lastOrNull { it.id < m.id && it.mine }
            if (asked != null && asksWhence(asked.text) || flat(m.text).split(sentence).all { it.endsWith("?") }) continue
            return m
        }
        return null
    }
    /** What you had asked when that answer came. */
    fun question(m: Msg, world: World) = world.chat.lastOrNull { it.id < m.id && it.mine }

    fun sites(m: Msg): String { val s = m.pages.map { Lookup.site(it.address) }.distinct().take(4); return if (s.size < 2) s.joinToString("") else s.dropLast(1).joinToString(", ") + " and " + s.last() }

    /** Where that answer came from, when it came from somewhere. Null when it was off the top of its head. */
    fun whence(m: Msg, asked: String): String? {
        val yes = yesOrNo.containsMatchIn(flat(asked)); val made = made.containsMatchIn(flat(asked)); val first = if (made) "No, it's from the web: " else if (yes) "Yes. It's from " else "It's from "
        return when {
            m.pages.any { it.address == Weather.page.address } -> if (yes && !made) "Yes. It's the forecast from Open-Meteo, a weather service." else "It's the forecast from Open-Meteo, a weather service."
            m.from == Lookup.MEMORY -> null
            m.from == Lookup.YOUR_NOTES -> "It's from my notes, word for word what you told me."
            m.from == Lookup.MY_NOTES -> "It's from the notes I made when I looked into it" + (if (m.pages.isEmpty()) "." else ", from ${sites(m)}.")
            m.pages.isNotEmpty() && m.from != null -> "$first${sites(m)}, and I checked it against what ${if (m.pages.map { Lookup.site(it.address) }.distinct().size == 1) "that page says" else "they say"}."
            else -> null
        }
    }
    /** No page behind it. That comes first, and then what a page says, if there is anything to look up. */
    fun noSource(asked: String): String { val t = flat(asked); return if (made.containsMatchIn(t) || Regex("\\bguess", RegexOption.IGNORE_CASE).containsMatchIn(t)) "I hadn't looked it up, that was off the top of my head." else if (yesOrNo.containsMatchIn(t)) "No, I hadn't looked that up. It was off the top of my head." else "There's no source. I said that off the top of my head." }
    const val CHECKED = "I looked it up now:"
    const val MY_TAKE = "It's just my own take, so go by what you like."

    /** Something out in the world that a page can settle, and not a joke or an idea for the two of you. */
    fun canCheck(question: Msg?, m: Msg) = question != null && !Gist.isFun(question.text) && !Moods.isHard(question.text) && !Lead.asks(question.text) && !Lookup.isYours(question.text) && Gist.hasSubject(question.text) &&
        (Prompts.isQuestion(question.text) || question.text.trim().endsWith("?") || Lookup.isFact(question.text) || Lookup.isNow(question.text)) && (Lookup.isFact(question.text) || Lookup.isNow(question.text) || Lookup.isFresh(question.text) || claimsNow(m.text) || Claims.isFact(m.text, question))

    // ---- what people are into right now ----

    private val now = Regex("\\b(right now|these days|nowadays|currently|lately|at the moment|this (year|month|week|season)|trend(y|s|ing)|all the rage|(is|are|really|super|so|most|getting) (big|hot|popular|huge)|popular|(people|everyone|everybody|folks|users) (is |are |'re )?(really |all |just |super )?(into|using|loving|love|obsessed|switching|moving|playing|want|like)|making a comeback|the (latest|newest|hottest))\\b", RegexOption.IGNORE_CASE)
    /** "People are really into AI-powered tools right now", from a model that was made a while ago. */
    fun claimsNow(answer: String) = now.containsMatchIn(flat(answer))

    // ---- did I say that? ----

    private val never = Regex("\\bi (never|didn'?t|did not|haven'?t|don'?t (think|believe|remember|recall) (i )?(ever )?|have never|am not) ?(ever |even |actually |really )?(say(ing)?|said|told|tell|impl(y|ied)|mean(t)?|mention(ed)?|ask(ed)?( for)?|want(ed)?|claim(ed)?|agree[d]?( to)?)\\b|\\bputting (those |these )?words in(to)? my mouth\\b|\\b(that|this|it)('s| is| was|s)? (not|never|n't) what i (said|meant|told|wrote|asked)|\\bthose (aren't|weren't) my words\\b|\\byou (said|told me|claim(ed)?|think|act like) (that )?i('m| am| was|'d| had| said| wanted| did)?\\b", RegexOption.IGNORE_CASE)
    private val whenSaid = Regex("$LEAD(when|where) (did|have) i (ever |even |actually |really )*(say|said|imply|implied|mention(ed)?|tell|told|ask(ed)?|want(ed)?|claim(ed)?|agree[d]?|write|wrote)\\b|$LEAD(did|have) i (ever |even |actually |really )*(say|said|imply|implied|mention(ed)?|tell|told|ask(ed)?|claim(ed)?|agree[d]?|write|wrote)\\b|\\bwho said (anything|that|i)\\b|\\bwhat did i (actually |really |even )*(say|write|ask)\\b", RegexOption.IGNORE_CASE)
    private val rightWhat = Regex("$LEAD((i'?m|am i|i was|was i) )?(right|correct) (about|on|with) (what|which)\\b|\\b(agree(ing)?|agreed) (with|on|about) what\\b|\\bwhat (am|was|were) i right about\\b|^\\W*(about |with )?what (did|do) (you|we) agree", RegexOption.IGNORE_CASE)
    private val back = Regex("\\b(that|this|it|so|those|these)\\b", RegexOption.IGNORE_CASE)
    private val whatISaid = Regex("\\bwhat did i (actually |really |even )*(say|write|ask)\\b", RegexOption.IGNORE_CASE)
    /** Says something about you, as if it came from you. */
    private val puts = Regex("\\b(you('re| are|'re)|you were) (so |totally |absolutely |completely |definitely |probably |kinda |kind of |actually |just )*(right|correct)\\b|\\b(like|as|what|because|since|when) you (just |already |also )?(said|told|mentioned|wanted|asked|put it|wrote|hate[d]?|love[d]?|like[d]?|don't|didn't|two|prefer(red)?|need(ed)?)\\b|\\byou (just |already |also )?(said|told me|mentioned|asked for|wanted)\\b", RegexOption.IGNORE_CASE)

    /** Which of its own words are meant: the last ones that put something in your mouth, or else the last ones. */
    fun claim(said: Msg, world: World): Msg? = world.chat.filter { it.id < said.id && !it.mine && it.text.isNotBlank() }.takeLast(4).let { l -> l.lastOrNull { puts.containsMatchIn(flat(it.text)) && !owns.containsMatchIn(flat(it.text)) } ?: l.lastOrNull() }

    enum class Asks { RIGHT, WHEN, NEVER, WHAT }
    /** You ask about your own words in this chat. "Did I tell you my wife's birthday?" is about something else, and that is in the notes. */
    fun asksWho(said: Msg, world: World): Asks? {
        val t = flat(said.text); if (t.length > 260) return null
        val claim = claim(said, world) ?: return null
        if (rightWhat.containsMatchIn(t)) return Asks.RIGHT
        val asks = t.split(sentence).any { whenSaid.containsMatchIn(it) }; if (!asks && !never.containsMatchIn(t)) return null
        if (whatISaid.containsMatchIn(t)) return Asks.WHAT
        // It points back, or it repeats what Sema just said.
        val on = Regex("[\\p{L}\\d]{4,}").findAll(claim.text.lowercase()).map { it.value.take(5) }.toSet()
        val own = Regex("[\\p{L}\\d]{4,}").findAll(t.lowercase()).map { it.value }.filter { it !in small }.map { it.take(5) }.toList()
        if (own.isNotEmpty() && own.none { it in on } && !Regex("\\b(say|said|imply|implied|mean|meant|want|wanted|tell you|told you|ask|asked)( for)? (that|this|it|so|those)\\b|\\bwords in(to)? my mouth|what i (said|meant)|\\byou said i\\b", RegexOption.IGNORE_CASE).containsMatchIn(t)) return null
        if (own.isEmpty() && !back.containsMatchIn(t) && !puts.containsMatchIn(flat(claim.text))) return null
        return if (asks) Asks.WHEN else Asks.NEVER
    }
    private val small = setOf("when", "said", "that", "this", "never", "didn", "tell", "told", "ever", "even", "actually", "really", "imply", "implied", "mean", "meant", "mention", "mentioned", "asked", "anything", "something", "about", "which", "would", "have", "what", "where", "with", "just", "your", "you're", "those", "words", "mouth", "putting", "already", "wanted", "want", "right", "there", "they", "then", "well", "wait", "think", "remember")

    /** What you stated before that, without your questions: a question puts nothing on record. The newest last. */
    fun yours(before: Int, world: World, most: Int = 12) = world.chat.filter { it.mine && it.id < before }.mapNotNull { m -> m.text.split(sentence).map { if (it.trimEnd().endsWith("?")) "…" else it }.joinToString(" ").replace(Regex("(… ?)+"), "… ").trim(' ', '…').ifEmpty { null }?.let { m to it } }.takeLast(most)
    /** The part of its message that puts something in your mouth. */
    fun piece(claim: Msg) = claim.text.split(sentence).filter { puts.containsMatchIn(flat(it)) }.joinToString(" ").ifBlank { claim.text }
    /**
     * Five ways to ask this were tried on 18 pairs with the real model, on December 31, 2026. Four of them said yes or no
     * whatever was there. This one, asked both ways round, knew all 13 that were made up, and 8 of 10 that were said.
     */
    fun inThere(piece: String, yours: List<String>, noFirst: Boolean = true) = Prompts.turn("user", "Somebody claims: “${Prompts.plain(piece, 400)}”\n\nEverything that “you” wrote:\n${yours.joinToString("\n") { "- ${Prompts.plain(it, 300).replace("\n", " ")}" }.ifEmpty { "- (nothing)" }}\n\nIs what is claimed about “you” really in there?\n${if (noFirst) "A. No, it isn't in there.\nB. Yes, it is." else "A. Yes, it is.\nB. No, it isn't in there."}\nAnswer with one letter.") + Prompts.ANSWER
    private val tail = Regex("\\b(?:you (?:just |already |also |even )?(?:said|told me|mentioned|wrote)|you're right|you are right|you were right|did i (?:ever |even |actually |really )?(?:say|tell you|mention|write))\\b(?: that| about| to)?\\s+([^.!?]{6,})", RegexOption.IGNORE_CASE)
    private val turned = Regex("\\b(not|never|no|nobody|nothing|without|\\w+n't|cant|dont|cannot)\\b", RegexOption.IGNORE_CASE)
    fun telling(t: String) = Regex("[\\p{L}\\d]{4,}").findAll(flat(t).lowercase()).map { it.value }.filter { it !in small }.map { it.take(5) }.toSet()
    /**
     * "Since you said it blocks the heater", and you did write "it still blocks the heater". The model said no to that, with
     * 97%. When every telling word stands in one message of yours, nobody needs to be asked. A "not" on one side only does.
     */
    fun inYourWords(texts: List<String>, yours: List<String>): Int? {
        for (t in texts) { val said = tail.find(flat(t))?.groupValues?.get(1) ?: continue; val w = telling(said); if (w.size < 2) continue
            yours.indexOfLast { y -> telling(y).containsAll(w) && turned.containsMatchIn(flat(y)) == turned.containsMatchIn(said) }.takeIf { it >= 0 }?.let { return it } }
        return null
    }
    val everywhere = setOf("make", "making", "look", "looks", "thing", "things", "feel", "feels", "still", "apps", "good", "better", "like", "need", "know", "time", "work", "some", "more", "much", "many", "very", "only", "also", "from", "into", "your", "them", "here", "back", "take", "sure", "probably", "totally", "perfect", "little", "great", "nice", "should", "could", "thanks", "going", "doing", "keep", "today").map { it.take(5) }.toSet()
    /** Yours that is about the same thing, going by a word that isn't everywhere. */
    fun closest(piece: String, yours: List<String>): Int? { val w = telling(piece) - everywhere; val n = yours.map { y -> telling(y).count { it in w } }; return n.indices.filter { n[it] > 0 }.maxWithOrNull(compareBy({ n[it] }, { it })) }
    /** Two of ten times the model didn't see that somebody had said it, in other words. So both sides stand there. */
    fun near(words: String) = "I can't find that in what you wrote. The closest is “${Prompts.plain(words, 200)}”. If that isn't what you meant, I got it wrong."
    fun which(piece: String, yours: List<String>) = Prompts.turn("user", "What the user wrote in a chat:\n${yours.withIndex().joinToString("\n") { (i, t) -> "${'A' + i}. “${Prompts.plain(t, 300).replace("\n", " ")}”" }}\n\nLater the assistant wrote: “${Prompts.plain(piece, 400)}”\n\nWhich of the user's lines is that about?\nAnswer with one letter.") + Prompts.ANSWER
    const val NOT_THERE = .6f; const val SURELY_NOT = .75f

    private val clock = java.time.format.DateTimeFormatter.ofPattern("h:mm a", java.util.Locale.US)
    fun youDid(m: Msg, words: String = m.text, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()) = "You did, at ${java.time.Instant.ofEpochMilli(m.at).atZone(zone).format(clock)}: “${Prompts.plain(words, 240)}”"
    fun lastWords(world: World, said: Msg): String? = world.chat.filter { it.mine && it.id < said.id && !asksPlain(it.text) }.takeLast(3).takeIf { it.isNotEmpty() }?.let { l -> "Word for word: " + l.joinToString(" Then: ") { "“${Prompts.plain(it.text, 200)}”" } }
    private fun asksPlain(t: String) = flat(t).let { whenSaid.containsMatchIn(it) || never.containsMatchIn(it) || rightWhat.containsMatchIn(it) }

    /** It takes the blame, and says that you didn't say it. */
    private val owns = Regex("\\b(you (didn'?t|never|did not)|you hadn'?t|nothing you said|not something you said|(that|it) (was|came from) (all )?(me|my)|my (mistake|bad|fault)|i (got (that|it) wrong|made (that|it) up|mixed|put (those |these )?words|jumped|shouldn'?t have|was wrong|misread|invented))\\b", RegexOption.IGNORE_CASE)
    private val denies = Regex("\\byou (didn'?t|never|did not|hadn'?t)\\b|\\bnothing you said\\b|\\b(put|putting) words\\b|\\bi (made (that|it) up|invented)\\b", RegexOption.IGNORE_CASE)
    fun admits(text: String) = flat(text).let { denies.containsMatchIn(it) && !it.trimEnd().endsWith("?") && !Regex("\\byou're (still |totally )?right (that|about)\\b", RegexOption.IGNORE_CASE).containsMatchIn(it) }
    fun told(claim: Msg) = "The truth: you wrote “${Prompts.plain(piece(claim), 300)}”, and they never said or meant that. It was your mistake. Say plainly that they didn't say it and that you got it wrong, in one or two short sentences, warm and without excuses. Don't stand by it, don't explain how you work, and ask nothing."
    /** It owned up a moment ago, and you ask once more. Looking for your words again once found some that had nothing to do with it. */
    fun again(claim: Msg) = "The truth: they never said it, and you owned up to that a moment ago: “${Prompts.plain(claim.text, 300)}” Say once more, in one short sentence, that they didn't say it and that the mistake was yours. Don't stand by it, don't explain how you work, and ask nothing."
    private val whyThen = Regex("\\b(why|how come|what made you)\\b.{0,30}\\b(say|said|think|thought|write|wrote|tell|told|assume[d]?|come up with)\\b|\\bwhere('d| did| does| do|'s| is) (you|that|it|the)\\b.{0,40}\\b(get|got|come|came|from)\\b", RegexOption.IGNORE_CASE)
    /** "Where did you get the uniform thing from?", after it owned up. Asked freely, it blamed "old data from a different chat". */
    fun asksWhy(said: Msg, world: World) = said.text.length < 100 && whyThen.containsMatchIn(flat(said.text)) && world.chat.lastOrNull { it.id < said.id && !it.mine }?.let { admits(it.text) } == true
    private val guessed = listOf("Nowhere. I filled a gap with a guess and said it as if it came from you.", "I guessed, and put it as if you'd told me. There's nothing more behind it.", "It was a guess. Nothing you wrote said that, and I should have asked.")
    fun why(seed: Int) = guessed[Math.floorMod(seed, guessed.size)]
    private val agreed = Regex("\\b(you're|you are|you were|that's|that is|that was) (\\w+ ){0,2}(right|correct|true|spot on)\\b|\\b(right|correct|agree[d]?|good point|fair point|exactly)\\b(?=[,.!]|$)|^\\W*(yep|yeah|yes|exactly|right|true|totally|agreed)\\b", RegexOption.IGNORE_CASE)
    /** "I'm right about what?", and Sema did say something like that. */
    fun didAgree(said: Msg, world: World) = world.chat.filter { it.id < said.id && !it.mine && it.text.isNotBlank() }.takeLast(4).any { agreed.containsMatchIn(flat(it.text)) }
    const val DIDNT_AGREE = "I don't see where I said you were right. Which part do you mean?"
    fun plainly(asks: Asks) = if (asks == Asks.RIGHT) "Nothing you said, actually. I agreed with something you never said. My mistake." else "You didn't. I got that wrong, sorry."

    // ---- before it goes out ----

    private const val PUTS = "\\byou (?:just |already |also |even )?(?:said|told me|mentioned|talked about|brought up|asked (?:me )?(?:for|to|about))\\b|\\byou were (?:just )?(?:talking about|saying|telling me)\\b|\\b(?:like|as|since|because|cause|what) you (?:just |already |also )?wanted\\b"
    private val agrees = Regex("\\b(?:you're|you are|you were) (?:so |totally |absolutely |completely |definitely |kinda |actually )*(?:right|correct)\\b[, ]*(?:about |that |on )?([^.!?…]*)|$PUTS", RegexOption.IGNORE_CASE)
    private val quotes = Regex(PUTS, RegexOption.IGNORE_CASE)
    /** "But you're totally right, I'm still learning the fine details": what it says you are right about. Null when it puts nothing in your mouth. */
    fun putsInYourMouth(text: String): String? = flat(text).split(sentence).firstOrNull { s -> agrees.find(s)?.let { m -> m.groupValues[1].trim().length > 8 || quotes.containsMatchIn(m.value) } == true }
    fun without(text: String, one: String) = text.replace('\u2019', '\'').split(sentence).filter { it.trim() != one.trim() }.joinToString(" ").trim()
    fun dontPut(one: String) = "You were about to say “$one” They never said or meant that. Leave it out: don't say they're right about it, or that they said it. Answer what they really wrote."

    private val aboutSema = Regex("\\byou (can |could )?(only|just|merely)\\b|\\b(thought|thinking|think|figured|assumed|knew|guess(ed)?) (that )?(you|sema)\\b|\\byou('re| are|'d| were) (only|just|so|such|pretty|kinda|a|not)\\b", RegexOption.IGNORE_CASE)
    /** "And here I was thinking you can only make sticky notes haha" was searched for on the web, and got a list of kinds of apps. */
    fun teases(text: String) = flat(text).let { !Lookup.wants(it) && !it.endsWith("?") && aboutSema.containsMatchIn(it) }

    private val wantsName = Regex("\\b(what|which name) (would|should|could|do|can) (you|u|i|we|they) (even |ever )?(name|call)\\b|\\b(good|fun|cool|better|nice|funny|cute) names?\\b|\\bnames? (idea|suggestion)s?\\b|\\bhelp me name\\b", RegexOption.IGNORE_CASE)
    private val aName = Regex("[“\"*]|(?<![.!?…:] )(?<!^)\\b(?!I\\b|I'|OK\\b)\\p{Lu}[\\p{L}']+")
    /** "What would you name a boat?" got "a boat name is such a big deal", and no name. */
    fun namesNone(asked: String, answer: String) = wantsName.containsMatchIn(flat(asked)) && asked.length < 140 && !aName.containsMatchIn(flat(answer))
    const val NAME = "They want a name from you. Give two that you'd really pick, right away, and say which one you like better."

    /** You asked something, and all that comes back is a question. */
    fun onlyAsks(text: String) = flat(text).split(sentence).filter { it.isNotBlank() }.let { l -> l.isNotEmpty() && l.all { it.trimEnd().endsWith("?") } }
}

/** "What should we do?" wants somebody who goes first. Sema gave the question back: "We should figure out what the little app is actually for!" */
object Lead {
    private const val HEAD = "^((so|ok|okay|hey|and|but|well|hm+|um+|uh|oh|sema|anyway|anyways|alright|not sure|i'?m not sure|idk|dunno|i (really )?don'?t know|no idea|sure|yeah|nah|cool|haha|lol|then|now)[,.!… ]*)*"
    private val asks = Regex(HEAD + "(" +
        "what (should|could|can|shall|do|would|will) (we|i|you and i|you want (us )?to) (even |actually |really )?(do|make|build|create|try|start( with)?|work on|get into)( first| next| now| then| today| tonight| together| instead)*|what (are we|we) (gonna |going to )?(do|doing|make|making|build|building)( first| next| now| then| today| tonight| together)*|what('s| is) (next|the plan)( then| now)?|what now|now what|" +
        "(you|u) (pick|choose|decide|tell me|go first|lead|say)( one| something| for (me|us))*|(it's )?(up to you|your (call|pick|turn|choice))|dealer'?s choice|surprise me( with .{0,24}\\b(app|idea|one|something))?|(give|tell|show) me (an?|one|some|your best) .{0,16}\\bideas?|" +
        "(got |have |do you have |give me |throw me |hit me with |any |some |more |other |another |a |an |few |good |app |fun |ideas? for )*(ideas?|suggestions?)( for (me|us|an? (little |small )?app|apps?|something (to|we)( can| could)? (make|build|do)))?|" +
        "(can you |could you )?(suggest|recommend|propose) (something|an app|one|a (little |small )?app)|let'?s (just )?(build|make|do|create) (something|anything|an app|a (little |small )?app|stuff)( together| new| fun| small)*|(i want to|i wanna|we could) (build|make) (something|an app)( together| new| fun| small)*" +
        ")\\W*$", RegexOption.IGNORE_CASE)
    private val forMe = Regex("\\bi\\b", RegexOption.IGNORE_CASE)
    /** The whole message, or its last sentence after a few other words: "barely lol. so what do we build". */
    fun asks(text: String): Boolean { val t = text.replace('\u2019', '\'').trim(); if (t.length >= 110) return false
        if (asks.containsMatchIn(t)) return true
        val l = t.split(Regex("(?<=[.!?…])\\s+")); return l.size > 1 && t.length - l.last().length < 60 && l.dropLast(1).none { it.endsWith("?") } && !Moods.isHard(t) && !forMe.containsMatchIn(l.last()) && asks.containsMatchIn(l.last()) }

    private val other = Regex(HEAD + "((give me |got |have you got |how about |what about )*(another|a different|the next|one more)( one| idea)?|something else|(what|anything) else|next( one)?|not (that|those|these)( one| ones)?)( then| please)?\\W*$", RegexOption.IGNORE_CASE)
    /** "Nah, another one", right after Sema went first. */
    fun another(said: Msg, world: World) = said.text.length < 60 && other.containsMatchIn(said.text.replace('\u2019', '\'').trim()) && world.chat.lastOrNull { it.id < said.id && !it.mine }?.text?.replace('\u2019', '\'')?.let { OFFER in it || leads(it) && pick.containsMatchIn(it) } == true

    private val points = Regex("\\b(that|this|it|those|them|ones?|first|second|both|either|neither|sounds)\\b", RegexOption.IGNORE_CASE)
    /**
     * The chat without ideas of Sema's that you didn't take up. It had offered a packing list, you asked what's new in Android
     * apps, and it searched for packing list apps.
     */
    fun aside(said: Msg, world: World): World {
        val mine = world.chat.filter { it.id < said.id && !it.mine }; val last = mine.lastOrNull()
        val drop = mine.takeLast(6).filter { m -> val asked = world.chat.lastOrNull { it.id < m.id && it.mine }
            asked != null && (asks(asked.text) || another(asked, world)) && m.pages.isEmpty() && leads(m.text) &&
                !(m === last && points.containsMatchIn(said.text)) &&
                (world.chat.filter { it.mine && it.id > m.id && it.id < said.id } + said).none { u -> ((Record.telling(u.text) - Record.everywhere) intersect (Record.telling(m.text) - Record.everywhere)).isNotEmpty() } }.map { it.id }.toSet()
        return if (drop.isEmpty()) world else world.copy(chat = world.chat.filter { it.id !in drop })
    }

    private val yourPick = Regex("\\b(you|u) (pick|choose|decide|say)\\b|\\bup to you\\b|\\byour (call|pick|choice)\\b|\\bdealer'?s choice\\b", RegexOption.IGNORE_CASE)
    /** "You pick", with two ideas on the table, means one of those. Null when there are none. */
    fun picking(said: Msg, world: World): String? = world.chat.lastOrNull { it.id < said.id && !it.mine }?.text?.takeIf { yourPick.containsMatchIn(said.text) && leads(it) && pick.containsMatchIn(it.replace('\u2019', '\'')) }
    fun told(world: World, said: Msg, seed: Int = said.id): String {
        picking(said, world)?.let { return "They leave the choice to you. You offered: “${Prompts.plain(it, 400)}” Take one of those, say which one it is and in a sentence what it will show or do when they open it. Bring up nothing new. You may end with “$OFFER”, and ask nothing else." }
        val four = some(seed, world, 4)
        return "They want you to go first, so don't give the question back. Offer two small apps that you could make for them, each in one short sentence that says what it does for them on a normal day. These would work:\n${four.joinToString("\n") { "- ${it.first}" }}\nTake the two that suit this chat best and say them in your own words. If something they really wrote here calls for another small app, it may take the place of one: it has to work by tapping and typing while it's open, so nothing that reminds, alerts, listens, measures or scans, and no plain notes, timer, habit or mood app. Don't claim that they said, mentioned or feel anything. Then say which one you'd make first and why, in a few words. You may end with “$OFFER”, and ask nothing else."
    }
    /** Different ones each time, and none that Sema brought up a moment ago. */
    fun some(seed: Int, world: World, n: Int): List<Pair<String, String>> {
        fun words(t: String) = Regex("[\\p{L}]{5,}").findAll(t.lowercase()).map { it.value.take(6) }.toSet()
        val told = words(world.chat.filter { !it.mine }.takeLast(8).joinToString(" ") { it.text })
        return ready.shuffled(kotlin.random.Random(seed)).sortedBy { (what, _) -> words(what).let { w -> val again = w.count { it in told }; if (again >= 2 || again == w.size) 1 else 0 } }.take(n)
    }
    private val pick = Regex("\\bi'?d (make|start|go|pick|build|begin|take|do|choose)\\b|\\bi (think|say|vote)\\b[^.!?]*\\b(start|first|go with|the one)\\b|\\bmy pick\\b", RegexOption.IGNORE_CASE)
    fun picks(text: String) = text.length > 40 && !Record.onlyAsks(text)
    /** Two sentences at least, and something in it to say yes to. */
    fun leads(text: String) = text.replace('\u2019', '\'').split(Regex("(?<=[.!?…:])\\s+")).filter { it.isNotBlank() }.let { l -> (l.count { !it.trimEnd().endsWith("?") } >= 2 || pick.containsMatchIn(text.replace('\u2019', '\''))) && text.length > 90 && !Regex("\\b(figure out|decide|think about|settle) (what|which)\\b|\\bwhat (do|would|are) you (want|like|into|need|thinking|hoping)\\b|\\bwhat kind of\\b", RegexOption.IGNORE_CASE).containsMatchIn(text) }
    /**
     * What Sema can make, and what somebody would open twice. Left to itself the model came up with one more notes, mood or
     * habit app each time. So the app keeps the good ideas, and the model picks and puts them in its own words.
     */
    private val ready = listOf(
        "a gift list that keeps what people mention all year" to "you'd thank yourself every birthday",
        "a “what's for dinner” spinner with the ten things you really cook" to "it ends the longest talk of the day",
        "a list of who borrowed what, with the day they took it" to "you'd get your drill back",
        "a page with one tap each for when you last changed the sheets, the filter and the toothbrush" to "nobody ever knows that",
        "a list of films people told you to see, and who said it" to "your next free evening is sorted",
        "a turn keeper that knows whose turn it is for the dishes or to pick the film" to "that's one argument less",
        "a freezer list with what's in there and since when" to "nobody likes mystery soup",
        "a plant page where you tap each plant you watered, and see how long ago it was" to "you'd stop watering the same one twice",
        "a score keeper for game night that remembers who won last time" to "somebody always claims they did",
        "a packing list that remembers what you forgot last time" to "the charger would finally come along",
        "a card with everybody's shoe and shirt sizes" to "you need it in a shop and never at home",
        "a page of cheeses, wines or snacks you tried, with “again” or “never again”" to "you'd stop buying the bad one twice",
        "a bill splitter for when one had the steak and one had a salad" to "it saves the awkward minute at the table",
        "a “where did I put it” list for things you store away" to "you'd find the holiday lights",
        "a wall of countdowns to things you look forward to" to "it's quick to make and nice to open",
        "a jar for good moments, one line each, with a button that pulls out an old one" to "it gets better every month",
        "a wheel that deals out the chores" to "then it's the wheel's fault",
        "a price memory with what you last paid for the things you always buy" to "you'd know when a sale is really one",
        "a house card with paint colors, filter sizes and bulb types" to "you only ever need it when you stand in the shop",
        "a deck of dinner table questions that you flip through" to "it's fun to make and gets used the same evening",
        "a book of funny things people said, with who and when" to "you'd laugh about it in a year",
        "a recipe scaler that turns “for four” into “for seven”" to "nobody likes that math")
    /** When the model can't, the app goes first. */
    fun plainly(seed: Int, world: World): String { val (a, b) = some(seed, world, 2); return "Two ideas. One is ${a.first}. The other is ${b.first}. I'd make the first one, because ${a.second}. $OFFER" }
    const val OFFER = "Want me to make it?"
}
