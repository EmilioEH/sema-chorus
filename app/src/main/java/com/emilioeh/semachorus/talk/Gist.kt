package com.emilioeh.semachorus.talk

import com.emilioeh.semachorus.*

/**
 * Is there anything in your words that a page could answer? "What's the deal?" sounds like a question for a fact, and
 * on December 30, 2026, Sema searched for it on the real phone and answered with a dictionary. So code decides this,
 * word by word, before anything is searched.
 */
object Gist {
    private fun set(words: String) = words.trim().split(Regex("\\s+")).toSet()
    // Words that hold a sentence together, or only point at something.
    private val plain = set("""what whats what's whatcha which who whos who's whose why when whens where wheres how hows how's come is isn't isnt are aren't arent r am was were be been being the a an of to for in on at with about up down off out over
        you u your ur yours you're youre ya yall i i'm im i'd i've i'll im me my mine myself we us our we're were let let's lets it it's its itself this that that's thats these those they them their he she him her there there's theres here so then now ok okay kk hey hi yo hello well um uh hm hmm huh wait man dude bro buddy friend sema lol lmao ha haha hahaha wow oh ooh ah please just really even exactly actually literally honestly basically seriously like kinda sorta very pretty much too
        do does did don't dont doesn't doesnt didn't didnt doing done go goin going gonna goes went get gets got getting have haven't has had having will won't wont would could can can't cant should shall may might must need needs needed want wants wanted wanna and or but not no nope yes yeah yep nah any some something anything nothing everything someone anyone somebody anybody everyone all each other else again still ever never always already yet mean means meant meaning suppose supposed tell explain say says saying said know knows think thinks guess look looks looking see show find search google check give make makes made take takes put try trying
        today tonight tomorrow yesterday lately recently currently moment minute sec second right away later soon day days night morning week weekend time times last next first way ways hell heck fuck fucking damn wtf tf all one ones two if though as by from into than more most less many few lot lots bit little big little small huge good great nice cool fine bad weird crazy funny strange new old same different long longer often fast faster special better best worse worst real true wrong off ready normal sure possible legit usual common okay""")
    // What people call a thing without saying what it is.
    private val vague = set("""deal dealio situation situations sitch story stories scoop word haps vibe vibes plan plans move moves matter matters problem problems issue issues point catch verdict status news latest update updates happen happens happened happening happenings hanging hangin shaking shakin cracking crackin crackalackin poppin popping cooking cookin brewing goods idea ideas fuss occasion mood tea skinny buzz gist gives life world state shape affairs holdup hold craic crack thought thoughts opinion opinions use reason thing things thingy stuff kind sort type part side case
        score won win wins winner price cost costs answer question name names number result results difference""")
    // What work does and what holds it. "What is waiting on me" once asked to go online, on a practice phone.
    private val chores = set("""waiting waits waited finished finish finishes finishing unfinished stuck broken broke breaking stopped stop stops paused pause running runs run started start starts building built build builds failed fail failing fails open closed pending blocked inbox project projects app apps job jobs task tasks step steps progress changed change changes changing fixed fix fixes fixing working work works worked queue queued tested testing test tests saved planned scheduled left coming remaining background decision decisions decide approve approval review attention""")
    private val token = Regex("[\\p{L}\\p{N}']+")
    private fun tokens(text: String) = token.findAll(text.lowercase().replace('’', '\'')).map { it.value.trim('\'') }.filter { it.isNotEmpty() }.toList()

    // These are about something, although they name nothing else.
    private val theNews = Regex("\\b((the|today'?s|world|local|latest|breaking|sports|tech) news|news (today|tonight|this)|in the news)\\b", RegexOption.IGNORE_CASE)

    /** There is something to look up: a thing, a name, a number. */
    fun hasSubject(text: String) = theNews.containsMatchIn(text) || tokens(text).any { it !in plain && it !in vague }

    /** "What is waiting on me", "what's still running": only the app knows that, and no page does. */
    fun isWork(text: String) = tokens(text).let { t -> t.any { it in chores } && t.all { it in chores || it in plain || it in vague } }

    private val funny = Regex("\\bmake me (laugh|smile)|\\b(joke|jokes|riddle|pun)\\b|\\bsomething (dumb|funny|silly|weird|nice|random|stupid|interesting)\\b|\\bcheer me up|\\bentertain me|\\bsurprise me|\\broast me|\\bi'?m (so )?bored|\\btell me a story", RegexOption.IGNORE_CASE)
    /** "Make me laugh" is for a friend. Once the model wanted to search for funny animal videos. */
    fun isFun(text: String) = !Lookup.wants(text) && funny.containsMatchIn(text.replace('’', '\''))

    /** "When was that?" right after a search is about what was found. "What's the deal?" never is. */
    fun followsUp(said: Msg, world: World) = !isCatchingUp(said.text) && world.chat.lastOrNull { it.id < said.id && !it.mine }?.searched != null

    private val tail = "( (with (you|u|us|that|this|it|everything)|here|there|now|right now|today|tonight|lately|these days|then|man|dude|bro|sema|buddy|my friend|in here|over there|so far))*"
    private val catchingUp = Regex("^((so|ok|okay|hey|hi|hello|yo|well|and|um|alright|haha|lol|wait|sema|man|dude)[, ]+)*(" +
        "(what's|whats|what is|what|wat's|wats|wuts|wut's)( even| really| actually)? (the |your |up with the )?(deal|dealio|situation|sitch|story|scoop|word|haps|vibe|latest|plan|move|status|tea|craic|crack|hold ?up|delay|good|going on|goin on|happening|hap?penin'?|shaking|shakin'?|crackin'?g?|crackalackin'?|poppin'?g?|cookin'?g?|brewing|hangin'?g?|new|up|the state of (things|affairs|play)|next)|" +
        "what (gives|now|next|else is (new|going on|up))|now what|what do we (got|have)|what are we doing|where (are we|were we|did we (stop|leave off)|do we stand)|" +
        "(how's|hows|how is|how are|how r|how)( it| things| everything| life| the day| your day| we| the vibe| goes it)( going| goin| doing| looking| hanging| coming along| been| treating you)?)$tail$", RegexOption.IGNORE_CASE)

    /** "What's the deal?", "what's cooking", "so what now": a friend asking how things are. */
    fun isCatchingUp(text: String) = catchingUp.matches(text.trim().replace('’', '\'').trimEnd('?', '!', '.', ',', ' '))

    const val ASK_BACK = "I'm not sure what you mean. Say a bit more, and I'll go from there."

    private val percent = Regex("\\b(\\d+(?:\\.\\d+)?) ?(?:%|percent)(?: tip)? (?:of|on|off) (?:a )?\\$? ?(\\d[\\d,]*(?:\\.\\d+)?)", RegexOption.IGNORE_CASE)
    private val sums = Regex("\\b\\d[\\d.,]* ?([+*/x×÷-]|plus|minus|times|divided by) ?\\d", RegexOption.IGNORE_CASE)
    /** Numbers with one right answer that no page has. */
    fun isSum(text: String) = percent.containsMatchIn(text) || sums.containsMatchIn(text)
    /** "What's 18 percent tip on 64 bucks?" The app does the sum, so the model only has to say it. */
    fun sum(text: String): String? = percent.find(text)?.let { m ->
        val (p, of) = m.groupValues.drop(1).map { it.replace(",", "").toDoubleOrNull() ?: return null }
        fun n(v: Double) = "%.2f".format(java.util.Locale.US, v).removeSuffix(".00")
        val part = p * of / 100
        "Worked out for you: ${n(p)} percent of ${n(of)} is ${n(part)}. " + (if (Regex("\\boff\\b", RegexOption.IGNORE_CASE).containsMatchIn(m.value)) "That leaves ${n(of - part)}." else "Together that's ${n(of + part)}.")
    }

    private val clock = Regex("^((so|ok|okay|hey|hi|sema)[, ]+)*(what|what's|whats|do you know what|tell me what|tell me) ?(is |are )?(the )?(time|day|date|day of the week|time is it|day is it|date is it|today's date|day it is|time it is)( is it)?( right)?( now| today)?$", RegexOption.IGNORE_CASE)
    /** The phone knows the time. Nothing has to be searched for that. */
    fun clock(text: String, at: Long): String? {
        val t = text.trim().replace('’', '\'').trimEnd('?', '!', '.', ' '); if (!clock.matches(t)) return null
        fun say(p: String) = java.text.SimpleDateFormat(p, java.util.Locale.US).format(java.util.Date(at))
        return if (Regex("\\btime\\b", RegexOption.IGNORE_CASE).containsMatchIn(t)) "It's ${say("h:mm a")}." else "It's ${say("EEEE, MMMM d")}."
    }
}
