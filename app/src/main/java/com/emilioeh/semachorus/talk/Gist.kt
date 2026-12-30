package com.emilioeh.semachorus.talk

import com.emilioeh.semachorus.*
import com.emilioeh.semachorus.ai.Fixed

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
        do does did don't dont doesn't doesnt didn't didnt doing done go goin going gonna goes went get gets got getting have haven't has had having will won't wont would could can can't cant should shall may might must need want wanna and or but not no nope yes yeah yep nah any some something anything nothing everything someone anyone somebody anybody everyone all each other else again still ever never always already yet mean means meant meaning suppose supposed tell explain say says saying said know knows think thinks guess look looks looking see show find search google check give make makes made take takes put try trying
        today tonight tomorrow yesterday lately recently currently moment minute sec second right away later soon day days night morning week weekend time times last next first way ways hell heck fuck fucking damn wtf tf all one ones two if though as by from into than more most less many few lot lots bit little big little small huge good great nice cool fine bad weird crazy funny strange new old same different special better best worse worst real true wrong off ready normal sure possible legit usual common okay""")
    // What people call a thing without saying what it is.
    private val vague = set("""deal dealio situation situations sitch story stories scoop word haps vibe vibes plan plans move moves matter matters problem problems issue issues point catch verdict status news latest update updates happen happens happened happening happenings hanging hangin shaking shakin cracking crackin crackalackin poppin popping cooking cookin brewing goods idea ideas fuss occasion mood tea skinny buzz gist gives life world state shape affairs holdup hold craic crack thought thoughts opinion opinions use reason thing things thingy stuff kind sort type part side case
        score won win wins winner price cost costs answer question name names number result results difference""")
    private val token = Regex("[\\p{L}\\p{N}']+")
    private fun tokens(text: String) = token.findAll(text.lowercase().replace('’', '\'')).map { it.value.trim('\'') }.filter { it.isNotEmpty() }.toList()

    // These are about something, although they name nothing else.
    private val theNews = Regex("\\b((the|today'?s|world|local|latest|breaking|sports|tech) news|news (today|tonight|this)|in the news)\\b", RegexOption.IGNORE_CASE)

    /** There is something to look up: a thing, a name, a number. */
    fun hasSubject(text: String) = theNews.containsMatchIn(text) || tokens(text).any { it !in plain && it !in vague }

    /** "When was that?" right after a search is about what was found. "What's the deal?" never is. */
    fun followsUp(said: Msg, world: World) = !isCatchingUp(said.text) && world.chat.lastOrNull { it.id < said.id && !it.mine }?.searched != null

    private val tail = "( (with (you|u|us|that|this|it|everything)|here|there|now|right now|today|tonight|lately|these days|then|man|dude|bro|sema|buddy|my friend|in here|over there|so far))*"
    private val catchingUp = Regex("^((so|ok|okay|hey|hi|hello|yo|well|and|um|alright|haha|lol|wait|sema|man|dude)[, ]+)*(" +
        "(what's|whats|what is|what|wat's|wats|wuts|wut's)( even| really| actually)? (the |your |up with the )?(deal|dealio|situation|sitch|story|scoop|word|haps|vibe|latest|plan|move|status|tea|craic|crack|hold ?up|delay|good|going on|goin on|happening|hap?penin'?|shaking|shakin'?|crackin'?g?|crackalackin'?|poppin'?g?|cookin'?g?|brewing|hangin'?g?|new|up|the state of (things|affairs|play)|next)|" +
        "what (gives|now|next|else is (new|going on|up))|now what|what do we (got|have)|what are we doing|where (are we|were we|did we (stop|leave off)|do we stand)|" +
        "(how's|hows|how is|how are|how r|how)( it| things| everything| life| the day| your day| we| the vibe| goes it)( going| goin| doing| looking| hanging| coming along| been| treating you)?)$tail$", RegexOption.IGNORE_CASE)

    /** "What's the deal?", "what's cooking", "so what now": a friend asking how things are. */
    fun isCatchingUp(text: String) = catchingUp.matches(text.trim().replace('’', '\'').trimEnd('?', '!', '.', ',', ' '))

    private val quiet = listOf("Quiet in here so far. What's on your mind?", "Not much yet, and that's easy to fix. Got something that bugs you?", "All calm on my side. What are you up to?")

    /** What is going on, when something is. Otherwise a short line, and never a search. */
    fun catchUp(said: Msg, world: World): String {
        val busy = world.items.any { it.open && (said.projectId == null || it.projectId == said.projectId) } || world.jobs.any { it.live && (said.projectId == null || it.projectId == said.projectId) }
        val seen = world.chat.filter { !it.mine }.takeLast(12).map { it.text }
        return if (busy) world.report(said.projectId) else (quiet.filter { it !in seen }.ifEmpty { quiet }).let { it[said.id % it.size] }
    }

    private val pointing = Regex("^((so|ok|okay|and|but|wait|hey|hm+|well)[, ]+)*((any |your |got any )?(thoughts|opinions?|ideas on (that|it|this))|what do (you|u) (think|say)|(is|was|are|were) (that|this|it|those|these)\\b.*|what about (that|it|this)|how (about|is) (that|it|this)|and|why( not)?|how so|since when|really)$", RegexOption.IGNORE_CASE)
    const val ABOUT_WHAT = "About what? Give me a little more, and I'm in."
    /** "So, any thoughts?" as the very first thing. A model makes something up to have thoughts about. */
    fun pointsAtNothing(said: Msg, world: World) = said.aboutItem == null && said.projectId == null && world.chat.none { it.id < said.id } && !hasSubject(said.text) && pointing.matches(said.text.trim().replace('’', '\'').trimEnd('?', '!', '.', ' '))

    const val ASK_BACK = "I'm not sure what you mean. Say a bit more, and I'll go from there."

    private val missed = Regex("\\b(took|take|taking|taken) (that|this|it|me|everything|things)( \\w+){0,2} (literal(ly)?|serious(ly)?|the wrong way)\\b|\\b(so|too|very|pretty|a (bit|little|tad)|super|quite) literal\\b|\\b(not|wasn't|isn't) (really |quite |exactly )?what i (meant|was asking|was saying|was going for)\\b|\\bi (didn't|did not|didnt) mean (it )?(that|like that|it that way|literally)\\b|" +
        "\\b(you|u) (totally |completely |kinda |kind of |just )?(missed (it|that|the (joke|point|mark))|misunderstood|misread (that|me|it)|got (me|that|it) (all )?wrong|didn't (get|understand) (it|that|me|what i))\\b|\\b(figure of speech|just an expression|just a saying|it's an expression|it's a saying)\\b|\\bi was (just |only )?(kidding|joking|messing|saying (hi|hey|hello)|making conversation)\\b|^(whoosh|woosh|swing and a miss|way off|not even close)\\b", RegexOption.IGNORE_CASE)
    private val laughing = Regex("\\b(ha|haha\\w*|lol|lmao|rofl|hehe)\\b", RegexOption.IGNORE_CASE)
    fun isMissed(text: String) = missed.containsMatchIn(text.replace('’', '\'')) && !Prompts.saysBuild(text) && !Prompts.wantsApp(text)

    /** You point out that Sema missed it. It owns that in one line, and then answers what you really said. */
    fun own(said: Msg, world: World): String {
        val before = world.chat.filter { it.id < said.id }
        val meant = before.lastOrNull { it.mine && it.text != Lookup.YES && it.text != Lookup.NO && Fixed.yesOrNo(it.text) == null }
        val literal = Regex("\\bliteral", RegexOption.IGNORE_CASE).containsMatchIn(said.text)
        val mine = when { literal -> "Yeah, I took that way too literally."; laughing.containsMatchIn(said.text) -> "Yeah, I missed that one."; else -> "You're right, I missed that." }
        return "$mine " + if (meant != null && isCatchingUp(meant.text)) "You were just asking how it's going. " + catchUp(said.copy(text = meant.text), world) else "What did you mean?"
    }

    private val clock = Regex("^((so|ok|okay|hey|hi|sema)[, ]+)*(what|what's|whats|do you know what|tell me what|tell me) ?(is |are )?(the )?(time|day|date|day of the week|time is it|day is it|date is it|today's date|day it is|time it is)( is it)?( right)?( now| today)?$", RegexOption.IGNORE_CASE)
    /** The phone knows the time. Nothing has to be searched for that. */
    fun clock(text: String, at: Long): String? {
        val t = text.trim().replace('’', '\'').trimEnd('?', '!', '.', ' '); if (!clock.matches(t)) return null
        fun say(p: String) = java.text.SimpleDateFormat(p, java.util.Locale.US).format(java.util.Date(at))
        return if (Regex("\\btime\\b", RegexOption.IGNORE_CASE).containsMatchIn(t)) "It's ${say("h:mm a")}." else "It's ${say("EEEE, MMMM d")}."
    }

    // "The definition just seemed to take the hint" is a riddle and no reply. Only words about Sema itself get this look.
    private val toSema = Regex("\\b(you|your|you're|youre|u|ur|that was|that's|thats|this is)\\b", RegexOption.IGNORE_CASE)
    fun aboutLast(said: Msg, world: World) = toSema.containsMatchIn(said.text.replace('’', '\'')) && world.chat.lastOrNull { it.id < said.id && !it.mine } != null
    fun sense(said: Msg, world: World, answer: String) = Prompts.turn("user", "Three messages from a chat between friends.\nSema: ${Prompts.plain(world.chat.last { it.id < said.id && !it.mine }.text, 300)}\nUser: ${Prompts.plain(said.text, 300)}\nSema: ${Prompts.plain(answer, 300)}\n\nDoes Sema's last message make sense as an answer to the user?\nA. Yes, the user gets it right away.\nB. No, it's a riddle, or it misses what the user said.\nAnswer with one letter.") + Prompts.ANSWER
    const val FAIR = "Ha, fair. What did you have in mind?"
}
