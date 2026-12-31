package com.emilioeh.semachorus.work

import kotlinx.serialization.Serializable
import java.io.File

/** What happened when a page was really opened and its buttons were pressed. */
@Serializable
data class PageReport(
    val errors: List<String> = emptyList(),
    /** How much there is to see: letters on the page, plus pictures and drawings. */
    val shows: Int = 0,
    /** How many pixels it sticks out on a narrow screen. */
    val wide: Int = 0,
    /** The part that sticks out. */
    val sticks: String = "",
    val buttons: Int = 0,
    val pressed: Int = 0,
    val froze: Boolean = false,
    /** The words on its buttons. */
    val names: List<String> = emptyList(),
    /** Buttons that did nothing you could see. */
    val quiet: List<String> = emptyList(),
    /** Slips that ended up on the page, like NaN. */
    val odd: List<String> = emptyList(),
    /** Parts that the app wrote something into and that never showed. */
    val unseen: List<String> = emptyList(),
    /** Buttons that look like the browser's own, next to a style of its own. */
    val bare: List<String> = emptyList(),
    /** What the page said when it opened, after it was used, a few seconds later, two minutes after it was closed, the next day, and a few seconds after it was opened again. */
    val moments: List<String> = emptyList(),
    /** Three things were entered: Mango of June 15, Apple of September 20, Zebra of February 10. This is how the page lists them. */
    val order: List<String> = emptyList(),
    /** Every part with words on it, after the page was used once: its real name, its size and its colors. */
    val looks: List<String> = emptyList(),
    /** Whether the page asked for a date with each. */
    val dated: Boolean = false,
    /** Entering one thing once gave several entries: "typing" when every letter made one, "adding" when the button made two. */
    val twice: String = "",
    /** Words in nearly the color of what is behind them. */
    val pale: List<String> = emptyList(),
    /** What the user asked for and the page doesn't do, as far as the app can tell. */
    val unmet: List<String> = emptyList(),
) {
    /** What is certainly wrong. Whether it looks good or does what you meant can't be seen from here. */
    val broken: List<String> get() = buildList {
        if (froze) add("The page freezes and stops answering.")
        else if (errors.isEmpty() && shows == 0) add("The page is empty.")
        addAll(errors.distinct().take(4))
        odd.forEach { add("The page shows “$it” where a real value should be." + if (":-" in it) " Fix: when nothing is running, or the time is over, there is no time left to work out. Show no time then." else "") }
        unseen.forEach { add("The app writes into “$it”, but that part never shows on the page.") }
        addAll(Life.faults(moments)); addAll(unmet)
        if (bare.isNotEmpty()) add("The button “${bare.first()}” has no style in style.css and looks unfinished.")
        pale.take(2).forEach { add("Nobody can read $it: the letters have nearly the color of what is behind them. Fix: in style.css, give them a dark color on a light background, or a light one on a dark background.") }
        if (wide > 8) add("The page is $wide px too wide for a $NARROW px screen, so it scrolls sideways.${if (sticks.isEmpty()) "" else " Fix: the part that sticks out is $sticks."}")
    }

    companion object { const val NARROW = 380 }
}

/**
 * What only shows over time. A page can open without errors and still count 55 minutes down in 55 seconds, stand still
 * while it is closed, or never start a new day: real jobs did all three. Only what is certain counts as a fault.
 */
object Life {
    /** How long the check waits and watches, in seconds. */
    const val WATCHED = 4; const val AWAY = 120
    private val time = Regex("(?<![\\d/.-])(\\d{1,3}):(\\d\\d)(?::(\\d\\d))?(?!\\s?[ap]\\.?m)|(?<![\\d/.-])(\\d{1,4})\\s?(min|minutes?|m)\\b", RegexOption.IGNORE_CASE)
    private val box = Regex("\\[box[^\\]]*\\]"); private val date = Regex("\\d{1,4}[/.-]\\d{1,2}[/.-]\\d{1,4}|\\b(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec|mon|tue|wed|thu|fri|sat|sun)[a-z]*\\.?( \\d{1,2})?(st|nd|rd|th)?(,? \\d{4})?|\\b\\d{1,2} (?=(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec))", RegexOption.IGNORE_CASE)
    private class Shown(val seconds: Int, val words: String, val minutes: Boolean)

    private fun times(text: String) = time.findAll(box.replace(text, "")).map { m ->
        val (a, b, c, min) = m.destructured
        if (min.isNotEmpty()) Shown(min.toInt() * 60, m.value, true) else if (c.isNotEmpty()) Shown(a.toInt() * 3600 + b.toInt() * 60 + c.toInt(), m.value, false) else Shown(a.toInt() * 60 + b.toInt(), m.value, false)
    }.toList()

    fun faults(moments: List<String>): List<String> {
        if (moments.size < 4) return emptyList()
        val (_, used, soon, back) = moments
        val a = times(used); val b = times(soon); val c = times(back)
        return buildList {
            // Right after saving everything looked fine. What was read back had another shape.
            listOf(3 to "After closing the app and opening it again", 4 to "The next day").firstNotNullOfOrNull { (i, whenIs) -> slip.find(moments.getOrElse(i) { "" })?.let { "$whenIs the page shows “${it.value}” where a real value should be. Fix: something is read from localStorage in another shape than it was saved. Save one simple shape, and read exactly that everywhere." } }?.let { add(it) }
            val same = a.size == b.size
            val fast = if (same) a.indices.firstOrNull { i -> kotlin.math.abs(a[i].seconds - b[i].seconds) > (if (a[i].minutes) 60 else 15) } else null
            if (fast != null) add("The clock runs too fast: in $WATCHED real seconds it went from ${a[fast].words} to ${b[fast].words}. Fix: one minute has 60 seconds. Save when it ends (Date.now() + minutes * 60000) and show what is left of that.")
            else if (same && b.size == c.size) b.indices.firstOrNull { i -> a[i].seconds - b[i].seconds in 2..15 && c[i].seconds > maxOf(0, b[i].seconds - AWAY / 2) }
                ?.let { add("The countdown doesn't go on while the app is closed: it showed ${b[it].words}, the app was closed for two minutes, and then it showed ${c[it].words}. Fix: save in localStorage when it ends (a time from Date.now()), and work out what is left from that when the app opens.") }
            // A tea timer went on from the right second and then stood still, because only its Start button got the clock going.
            val d = moments.getOrNull(5)?.let { times(it) }
            if (isEmpty() && d != null && same && b.size == c.size && c.size == d.size) b.indices.firstOrNull { i -> a[i].seconds - b[i].seconds in 2..15 && c[i].seconds > 10 && d[i].seconds == c[i].seconds }
                ?.let { add("After closing the app and opening it again, the clock stands still at ${c[it].words}. Fix: start the setInterval when the page opens too, not only when a button is pressed.") }
            if ("Test" in box.replace(soon, "") && "Test" !in box.replace(back, "")) add("What was entered is gone after closing the app and opening it again. Fix: save it in localStorage at every change, and load it when the app opens.")
            else if ("[x]" in soon && "[x]" !in back && "[ ]" in back) add("A check mark is gone after closing the app and opening it again. Fix: when it is tapped, change the same list that gets saved, and save it right away. Look for a second copy of the list: one made when the page opened, and another one made later. There may be only one. And the check box itself often has no id, so e.target.id is empty and nothing is found. Where app.js makes the box, write: checkbox.addEventListener('change', () => { item.done = checkbox.checked; save(); }); with the names this app uses.")
        }
    }

    private val slip = Regex("\\b(NaN|undefined|Infinity|Invalid Date)\\b|\\[object Object\\]|-?\\d+:-\\d+")
    private val counts = Regex("\\b(count(s|er|ing)?|track(s|er|ing)?|how (many|much)|total|log|tally)\\b", RegexOption.IGNORE_CASE)
    private val daily = Regex("\\b(today('s)?|every ?day|daily|(per|each|a) day)\\b", RegexOption.IGNORE_CASE)
    /** What you asked for and what the page doesn't do over time. */
    fun unmet(words: String, moments: List<String>, names: List<String> = emptyList()): List<String> = listOfNotNull(sameNextDay(words, moments), goneCount(words, moments), nowhere(words, moments) ?: swallowed(moments, names), noCheck(words, moments, names), noClock(words, moments, names), neverMoves(words, moments, names))

    // ---- the order of a list ----

    private const val OLD = "(oldest|earliest|longest in there|soonest|(what|which) (expires|runs out) (first|next))"; private const val NEW = "(newest|latest|most recent|last added)"
    private fun top(what: String) = Regex("\\b$what\\b.{0,30}\\b(first|on top|(at|to) the (very )?top|up top)\\b|\\b(first|on top|(at|to) the (very )?top|start with|sort(ed)? by|order(ed)? by|show me|see)\\b.{0,20}\\b$what\\b|^\\W*(the )?$what( (things?|ones?|items?|stuff|first))?\\W*$", RegexOption.IGNORE_CASE)
    private val oldTop = top(OLD); private val newTop = top(NEW)
    private val letters = Regex("\\b(alphabetical(ly)?|a to z|a-z|sort(ed)? by name)\\b", RegexOption.IGNORE_CASE)
    enum class Order(val say: String) { OLDEST("the oldest at the top"), NEWEST("the newest at the top"), LETTERS("everything from A to Z") }
    /** What you asked for, if you said it. The newest words count, so they come first in [asked]. */
    fun orderAsked(asked: List<String>): Order? = asked.flatMap { it.lines() }.firstNotNullOfOrNull { line -> val t = line.trim()
        if (Regex("\\b(not|no longer|without)\\b|n'?t\\b(?<=(don|won|can|shouldn|isn|didn|doesn)'?t)", RegexOption.IGNORE_CASE).containsMatchIn(t)) null else if (oldTop.containsMatchIn(t)) Order.OLDEST else if (newTop.containsMatchIn(t)) Order.NEWEST else if (letters.containsMatchIn(t)) Order.LETTERS else null }
    fun orderWanted(order: Order, dated: Boolean) = when (order) { Order.OLDEST -> if (dated) listOf("Zebra", "Mango", "Apple") else listOf("Mango", "Apple", "Zebra"); Order.NEWEST -> if (dated) listOf("Apple", "Mango", "Zebra") else listOf("Zebra", "Apple", "Mango"); Order.LETTERS -> listOf("Apple", "Mango", "Zebra") }
    /** The freezer list had the oldest at the top. Asked for exactly that, the coder turned it around, and with one entry nobody could see it. */
    fun wrongOrder(asked: List<String>, r: PageReport): String? {
        val order = orderAsked(asked) ?: return null; val want = orderWanted(order, r.dated)
        if (r.order.size != 3 || r.order == want) return null
        val with = if (r.dated) " Mango got the date June 15, then Apple September 20, then Zebra February 10." else " Mango was entered first, then Apple, then Zebra."
        return "The list is in the wrong order. The user wants ${order.say}.$with The page lists ${r.order.joinToString(", ")}, and it has to be ${want.joinToString(", ")}. Fix: change how app.js sorts the list, and nothing else."
    }

    /** Three things were typed and added once each, and the page shows more of them than that. */
    fun tooMany(r: PageReport): String? = when (r.twice) {
        "typing" -> "Every letter that is typed makes a new entry: typing “Mango” gives “M”, “Ma”, “Man” and so on. Fix: take out the oninput or input listener that adds to the list. Only a tap on the Add button adds an entry."
        "adding" -> "One tap on the Add button makes two entries. Fix: the entry is pushed in two places, or two listeners do the same. Keep only one."
        else -> null
    }

    private val ticks = Regex("\\b(check(ing|ed)?|cross(ing|ed)?|tick(ing|ed)?) (\\w+ ){0,5}off\\b|\\b(check ?mark|check ?box)(es|s)?\\b|\\bmark (\\w+ ){1,5}(as )?(done|bought|finished|paid|read)\\b", RegexOption.IGNORE_CASE)
    private val tickNames = Regex("[✓✔☐☑]|\\b(check|mark|tick|done|bought|got it|finish(ed)?|paid|complete)\\b", RegexOption.IGNORE_CASE)
    private fun noCheck(words: String, moments: List<String>, names: List<String>) = if (moments.size < 3 || !ticks.containsMatchIn(words) || moments.any { "[x]" in it || "[ ]" in it || Regex("[✓✔☐☑]").containsMatchIn(it) } || names.any { tickNames.containsMatchIn(it) }) null
        else "There is nothing to check off. The user asked for that. Fix: put a check box next to every entry in the list."

    private val clocks = Regex("\\b(timers?|count ?down|how (long|much time|many minutes) .{0,40}\\b(left|still|needs?|remains?|until))\\b", RegexOption.IGNORE_CASE); private val ends = Regex("\\b(clear|stop|reset|cancel|delete|remove|done|back)\\b", RegexOption.IGNORE_CASE)
    /** Every button was pressed, none of them ends anything, and still no time shows. The “55 min” on the washer's own button isn't one: with that, a laundry app without any clock once passed. */
    private fun noClock(words: String, moments: List<String>, names: List<String>) = if (moments.size < 3 || names.isEmpty() || !clocks.containsMatchIn(words) || names.any { ends.containsMatchIn(it) } || moments.take(3).map { m -> names.fold(m) { t, n -> t.replace(n, "") } }.any { times(it).isNotEmpty() || Regex("\\d+ ?(s|sec|seconds?|h|hours?)\\b").containsMatchIn(it) }) null
        else "Every button was pressed, and no running time shows on the page. The user wants to see how long it still takes. Fix: a button starts the clock, and the time that is left shows in big numbers right away and every second."

    private val halts = Regex("\\b(pause|stop|reset|cancel|clear|end|done|finish(ed)?)\\b", RegexOption.IGNORE_CASE)
    /** A tea timer showed 3:00 after a press, and 3:00 four seconds later, two minutes later and the next day. It kept its own number of seconds, and nothing ever took one away. */
    private fun neverMoves(words: String, moments: List<String>, names: List<String>): String? {
        if (moments.size < 6 || !clocks.containsMatchIn(words) || names.any { halts.containsMatchIn(it) }) return null
        val shown = listOf(1, 2, 3, 5).map { i -> times(moments[i]).filter { !it.minutes } }; val at = shown[0].firstOrNull { t -> t.seconds > 10 && shown.all { m -> m.any { it.seconds == t.seconds } } } ?: return null
        return "The time that is left never goes down: a button was pressed, it showed ${at.words}, and it still showed ${at.words} later. Fix: use the clock in kit.js. The button calls kit.startTimer(\"name\", minutes), draw() goes through kit.timers().forEach(t => …) and writes t.name and kit.clock(t.left), and app.js ends with kit.everySecond(draw). Keep no seconds of your own in a list or a variable."
    }

    private val keeps = Regex("\\b(lists?|keep|save|remember|track|ideas?|notes?|log|write down|collect)\\b", RegexOption.IGNORE_CASE)
    private fun echoes(moment: String) = "test" in box.replace(moment, "").lowercase()
    /** A pushup counter took “12”, emptied the box and stayed at 0. The empty box alone looked like a change, and it was praised. */
    private fun swallowed(moments: List<String>, names: List<String>): String? {
        if (moments.size < 3 || names.isEmpty() || moments.map { box.replace(it, "").replace(Regex("\\s+"), " ").trim() }.toSet().size > 1) return null
        val typed = moments.drop(1).take(2).firstNotNullOfOrNull { m -> boxed.findAll(m).map { it.groupValues[1].trim() }.firstOrNull { it.isNotEmpty() && it !in boxed.findAll(moments[0]).map { b -> b.groupValues[1].trim() } } } ?: return null
        return "“$typed” was typed in and “${names.first()}” was pressed, and nothing on the page changed: no total, no entry, no result. Check that what the button saves has the same shape as what draw() reads. Fix: keep one list of entries, add to it with push, and let draw() read that same list."
    }
    private fun nowhere(words: String, moments: List<String>) = if (moments.size < 3 || !keeps.containsMatchIn(words) || "[box Test]" !in moments[1] + moments[2] || moments.any(::echoes)) null
        else "“Test” was typed in and saved, and it shows up nowhere on the page. Fix: after saving, draw the whole list again where it can be seen, with everything that was entered."

    private val part = Regex("^([^,]*#[^,]*), .*, \\d+ by (\\d+) px, (\\d+) px down(: “(.*)”)?$")
    /** "A bigger amount" got so big that you had to scroll for it. What showed at a glance has to stay on the first screen. */
    fun pushedOut(was: List<String>, now: List<String>, high: Int = 800): List<String> {
        fun ends(l: List<String>) = l.mapNotNull { part.matchEntire(it) }.filter { m -> m.groupValues[5].any(Char::isDigit) }.associate { m -> m.groupValues[1] to (m.groupValues[2].toInt() + m.groupValues[3].toInt() to m.groupValues[5]) }
        val before = ends(was)
        return ends(now).filter { (name, e) -> e.first > high && (before[name]?.first ?: return@filter false) <= high }.map { (name, e) -> "$name with “${e.second}” doesn't fit on the first screen anymore: it ends ${e.first} px down, and the screen is $high px high. Before this change it fitted. Fix: only what the user named gets another size, everything else goes back to the size it had. If one number should be big, app.js puts that number in an element of its own, like <span class=\"amount\">, on a line of its own, and only that one gets big." }.take(1)
    }

    private val entry = Regex("^((input|select|textarea)#[^,. ]+)")
    /** "Add a button for a quick wash" also hid the box for the minutes, and then no other wash could be timed. */
    fun goneBoxes(was: List<String>, now: List<String>): List<String> {
        fun boxes(l: List<String>) = l.mapNotNull { entry.find(it)?.value }.distinct()
        return if (now.size >= 30) emptyList() else (boxes(was) - boxes(now).toSet()).map { "The box “$it” was there before this change, and now it's gone. The user didn't ask for that. Fix: show it again, with its label, and keep the new part too." }
    }

    /** What worked in [was] and doesn't in [now]. A fix once got rid of a lost check mark by getting rid of the check boxes and the list. */
    fun lost(was: List<String>, now: List<String>, asked: String = ""): List<String> {
        if (was.size < 3 || now.size < 3) return emptyList()
        fun boxes(m: List<String>) = m.any { "[x]" in it || "[ ]" in it }
        return buildList {
            if (was.subList(1, 3).any(::echoes) && now.subList(1, 3).none(::echoes)) add("What the user enters no longer shows up on the page, and it did before. Bring that list back.")
            otherResult(was[1], now[1], asked)?.let { add(it) }
            if (boxes(was) && !boxes(now)) add("The check boxes are gone, and they were there before. Bring them back.")
        }
    }

    private val boxed = Regex("\\[box ([^\\]]*)\\]"); private val number = Regex("(?<![\\d:/-])\\d+(?:[.,]\\d+)*(?![\\d:/-])")
    private val sums = Regex("\\b(calculat\\w*|percent\\w*|%|tip|tax|round\\w*|formula|math|sum|total|numbers?|count\\w*|wrong|price|fee|discount|currency|each|instead|split|average|decimals?|cents?|minutes?|seconds?|hours?|days?|goal|limit)\\b|\\d", RegexOption.IGNORE_CASE)
    /** Asked for a bigger amount on the screen, the coder once made the letters bigger and the money too: 13.80 became 27.60. */
    private fun otherResult(was: String, now: String, asked: String): String? {
        val typed = boxed.findAll(was).map { it.groupValues[1] }.toList()
        if (asked.isBlank() || sums.containsMatchIn(asked) || typed.none { it.toDoubleOrNull() != null } || typed != boxed.findAll(now).map { it.groupValues[1] }.toList()) return null
        fun shown(t: String) = number.findAll(date.replace(box.replace(t, ""), "")).map { it.value }.toList()
        val a = shown(was); val b = shown(now)
        val i = if (a.size != b.size) return null else a.indices.firstOrNull { a[it] != b[it] } ?: return null
        return "With the same things typed in, the page showed ${a[i]} before this change, and now it shows ${b[i]}. The user asked for a different look and not for a different result. Fix: put the calculation in app.js back as it was, and change only how it looks."
    }

    private fun goneCount(words: String, moments: List<String>): String? {
        if (moments.size < 5 || !counts.containsMatchIn(words)) return null
        val (first, _, soon, back) = moments.map { date.replace(box.replace(it, ""), "").replace(Regex("\\s+"), " ").trim() }
        return if (soon != first && back == first && Regex("[1-9]").containsMatchIn(soon)) "What was counted is gone after closing the app and opening it again. Fix: save it in localStorage at every change, and load it when the app opens." else null
    }

    /** Something you count per day has to start over the next morning. [words] is what you asked for. */
    fun sameNextDay(words: String, moments: List<String>): String? {
        if (moments.size < 5 || !counts.containsMatchIn(words) || !daily.containsMatchIn(words)) return null
        fun plain(s: String) = date.replace(box.replace(s, ""), "").replace(Regex("\\s+"), " ").trim()
        val (first, _, _, back) = moments.map(::plain); val next = plain(moments[4])
        return if (back != first && next == back && Regex("[1-9]").containsMatchIn(next)) "The next day the page still shows the numbers of the day before (“${next.take(80)}”). Fix: save one number for each day, with the day as its name, and show the one of today." else null
    }
}

/** Opens a web app the way you would, and looks for things that break. */
fun interface PageCheck { suspend fun check(root: File): PageReport }

/** What the preview on the phone and every check share, also the check on a computer. */
object Page {
    const val RULES = "default-src 'self' 'unsafe-inline' 'unsafe-eval' data: blob:; connect-src 'self'; form-action 'self'"

    /** Every project gets an address of its own, so one app can't read what another one saved. */
    fun host(projectId: String) = "${projectId.lowercase().filter { it.isLetterOrDigit() }.ifEmpty { "app" }}.sema.local"

    /**
     * Looks at the open page, types something in every box and presses the buttons one by one. It leaves the answer in
     * window.__sema, because a page can't be waited for from outside.
     */
    const val PROBE = """(function(){
  var seen=function(e){var r=e.getBoundingClientRect(),s=getComputedStyle(e);return r.width>1&&r.height>1&&s.visibility!='hidden'};
  var all=function(q){return Array.prototype.slice.call(document.querySelectorAll(q))};
  var out={shows:(document.body?document.body.innerText.trim().length:0)+all('canvas,img,svg').filter(seen).length,wide:Math.max(0,document.documentElement.scrollWidth-document.documentElement.clientWidth),buttons:0,pressed:0,names:[],quiet:[],odd:[],unseen:[],bare:[],pale:[],sticks:'',done:false};
  window.__sema=out;
  // The page itself fits, and a box and its button inside it are cut off at the side. A low row that scrolls is meant to.
  if(out.wide<=8)all('body,main,section,div,ul,ol').forEach(function(e){var x=getComputedStyle(e).overflowX;if(x!='visible'&&e.clientHeight>200&&e.scrollWidth-e.clientWidth>8&&Array.prototype.some.call(e.querySelectorAll('button,input,select,textarea'),function(b){return seen(b)&&b.getBoundingClientRect().right>e.getBoundingClientRect().right+8}))out.wide=Math.max(out.wide,e.scrollWidth-e.clientWidth)});
  if(out.wide>8)all('body *').forEach(function(e){if(!out.sticks&&e.getBoundingClientRect().right>document.documentElement.clientWidth+4)out.sticks=e.tagName.toLowerCase()+(e.id?'#'+e.id:typeof e.className=='string'&&e.className?'.'+e.className.split(' ')[0]:'')+', '+Math.round(e.getBoundingClientRect().width)+' px wide'});
  var fill=function(){document.querySelectorAll('select').forEach(function(e){if(!e.value||e.selectedIndex<0){for(var i=0;i<e.options.length;i++)if(e.options[i].value&&!e.options[i].disabled){e.selectedIndex=i;e.dispatchEvent(new Event('change',{bubbles:true}));break}}});
    all('input,textarea').filter(seen).forEach(function(e){
    if(e.value||/^(checkbox|radio|button|submit|range|color|file|hidden)$/.test(e.type))return;
    e.value={number:'12',date:'2026-06-15',time:'08:30',month:'2026-06',email:'a@b.co',tel:'5550100'}[e.type]||'Test';
    ['input','change'].forEach(function(n){e.dispatchEvent(new Event(n,{bubbles:true}))})})};
  var talked=0;['alert','confirm','prompt'].forEach(function(n){var was=window[n];window[n]=function(){talked++;return was.apply(window,arguments)}});
  var label=function(e){return (e.innerText||e.value||e.getAttribute('aria-label')||e.title||'').trim().replace(/\s+/g,' ').slice(0,40)};
  // Only what can be seen counts: a result written into a hidden box is the very thing to catch.
  var look=function(){var s='';try{s=JSON.stringify(localStorage)}catch(x){}
    return [talked,document.body.innerText,all('button').filter(seen).map(function(e){return e.disabled}).join('~'),all('input,textarea,select').map(function(e){return e.type=='checkbox'||e.type=='radio'?e.checked:e.value}).join('~'),all('body,body *').filter(seen).map(function(e){return e.tagName+(e.getAttribute('class')||'')+(e.getAttribute('style')||'')}).join('~'),s].join('|')};
  var slips=function(){(document.body.innerText.match(/\b(NaN|undefined|Infinity)\b|\[object Object\]|-?\d+:-\d+/g)||[]).forEach(function(w){if(out.odd.indexOf(w)<0)out.odd.push(w)})};
  // Some buttons may do nothing: there is nothing to clear, or it only makes a sound or draws.
  var mayRest=/^(reset|clear|cancel|close|delete|remove|undo|stop|pause|back|ok|play|sound)\b/i;
  // What the app writes and where: a part that changes and was never once to be seen is a result you miss.
  var wrote={},shown={},track=function(){all('[id]').forEach(function(e){if(/^(SCRIPT|STYLE|TEMPLATE|OPTION|SELECT)$/.test(e.tagName)||e.children.length>12)return;
    var t=(e.textContent||'').trim();if(seen(e)){shown[e.id]=1;return}
    if(!wrote[e.id])wrote[e.id]=[t];else if(wrote[e.id].indexOf(t)<0&&t)wrote[e.id].push(t)})};
  // A button that got no style next to ones that did looks like a mistake.
  var plainOnes=function(){if(!document.styleSheets.length)return;all('button').filter(seen).forEach(function(e){var s=getComputedStyle(e);if(s.borderTopStyle=='outset'&&s.backgroundColor=='rgb(239, 239, 239)'&&label(e)&&out.bare.indexOf(label(e))<0)out.bare.push(label(e))})};
  // Mom and Dad stood on the gift list in nearly white on white. Everything worked, and nobody could read it.
  var rgb=function(c){var m=/rgba?\(([^)]+)\)/.exec(c||'');return m?m[1].split(/[ ,\/]+/).map(Number):null},lum=function(c){var f=function(v){v/=255;return v<=.03928?v/12.92:Math.pow((v+.055)/1.055,2.4)};return .2126*f(c[0])+.7152*f(c[1])+.0722*f(c[2])};
  var paleOnes=function(){all('body *').forEach(function(e){if(out.pale.length>3||e.disabled||/^(SCRIPT|STYLE|OPTION)$/.test(e.tagName)||!seen(e))return;var t='';for(var i=0;i<e.childNodes.length;i++)if(e.childNodes[i].nodeType==3)t+=e.childNodes[i].textContent;t=t.replace(/\s+/g,' ').trim();if(!/[\w]/.test(t))return;
    var c=rgb(getComputedStyle(e).color),b=[255,255,255],p=e;if(!c||c.length>3&&c[3]<.3)return;for(;p;p=p.parentElement){var s=getComputedStyle(p);if(s.backgroundImage!='none'||+s.opacity<1)return;var g=rgb(s.backgroundColor);if(g&&(g.length<4||g[3]>.5)){b=g;break}}
    var x=lum(c),y=lum(b);if((Math.max(x,y)+.05)/(Math.min(x,y)+.05)<1.6){var n=e.tagName.toLowerCase()+(e.id&&!/\d/.test(e.id)?'#'+e.id:typeof e.className=='string'&&e.className?'.'+e.className.trim().split(/\s+/)[0]:'')+' (rgb '+c.slice(0,3).join(',')+' on '+b.slice(0,3).join(',')+')';if(!out.pale.some(function(o){return o.indexOf(n)>=0}))out.pale.push('“'+t.slice(0,30)+'” in '+n)}})};
  // One button of a kind that works is enough: the second “Mark watered” may have nothing left to do.
  var moved={};
  var last=null,was='',restful=function(){return !label(last)||mayRest.test(label(last))||all('canvas,audio,video').length>0};
  var after=function(){if(last){var l=label(last);if(look()!=was){moved[l]=1;out.quiet=out.quiet.filter(function(q){return q!=l})}else if(!restful()&&!moved[l]&&out.quiet.indexOf(l)<0)out.quiet.push(l);last=null}slips();track();plainOnes();paleOnes()};
  var used=[],next=function(late){
    // A countdown shows its first tick after a second.
    if(last&&!late&&look()==was&&!restful()){setTimeout(function(){next(true)},1200);return}
    after();
    var todo=all('button,[role=button],input[type=submit],input[type=button]').filter(function(e){return seen(e)&&!e.disabled&&used.indexOf(e)<0});
    if(!out.pressed)out.buttons=todo.length;
    // “Tap the message to close it”: such a part is no button, and what is behind it breaks just as well.
    var tap=!todo.length&&window.__tap&&used.length<20&&window.__tap(used);if(tap){used.push(tap);last=null;try{tap.click()}finally{setTimeout(function(){next()},120)}return}
    if(!todo.length||out.pressed>=14){for(var k in wrote)if(!shown[k]&&wrote[k].length>1&&out.unseen.indexOf(k)<0)out.unseen.push(k);out.done=true;return}
    var b=todo[0];used.push(b);out.pressed++;fill();if(label(b)&&out.names.indexOf(label(b))<0)out.names.push(label(b));last=b;was=look();
    try{b.click()}finally{setTimeout(function(){next()},120)}};
  track();setTimeout(function(){next()},60)})()"""

    /** Runs before the page's own code, only in the check: a clock that can be put forward, also over a reload. */
    const val CLOCK = """(function(){var taps=window.__taps=[],add=EventTarget.prototype.addEventListener;
  EventTarget.prototype.addEventListener=function(n){if(n=='click'&&this instanceof Element&&taps.indexOf(this)<0)taps.push(this);return add.apply(this,arguments)};
  window.__tap=function(used){return taps.concat(Array.prototype.slice.call(document.querySelectorAll('[id]')).filter(function(e){return e.onclick})).filter(function(e){var r=e.getBoundingClientRect();
    return e.isConnected&&r.width>1&&r.height>1&&!/^(HTML|BODY|BUTTON|INPUT|A|LABEL|SELECT|TEXTAREA)$/.test(e.tagName)&&e.getAttribute('role')!='button'&&!e.querySelector('button,input,a,select')&&used.indexOf(e)<0})[0]};
  var D=Date,k='__later',off=0;try{off=+(sessionStorage.getItem(k)||0)}catch(x){}
  window.Date=new Proxy(D,{construct:function(t,a){return a.length?new (Function.prototype.bind.apply(t,[null].concat(a)))():new t(t.now()+off)},apply:function(){return new D(D.now()+off).toString()},get:function(t,n){return n=='now'?function(){return D.now()+off}:Reflect.get(t,n)}});
  window.__jump=function(ms){off+=ms;sessionStorage.setItem(k,String(off));return 1}})()"""

    /** Everything on the page as text, with its boxes and check marks. */
    const val TELL = """(function(){var out=[],walk=function(n){
    if(n.nodeType==3){var t=n.textContent.replace(/\s+/g,' ').trim();if(t)out.push(t);return}
    if(n.nodeType!=1||/^(SCRIPT|STYLE|TEMPLATE|NOSCRIPT)$/.test(n.tagName))return;var s=getComputedStyle(n);if(s.display=='none'||s.visibility=='hidden')return;
    if(n.tagName=='INPUT'||n.tagName=='TEXTAREA'||n.tagName=='SELECT'){out.push(/^(checkbox|radio)$/.test(n.type)?(n.checked?'[x]':'[ ]'):/^(button|submit)$/.test(n.type)?n.value:'[box '+n.value+']');return}
    for(var i=0;i<n.childNodes.length;i++)walk(n.childNodes[i])};walk(document.body);return out.join('\n').slice(0,3000)})()"""

    /** What each part really is and how it looks. A model that only reads the files styled “.result-box p”, and there was no p. */
    const val LOOKS = """(function(){var out=[],hex=function(c){var m=c.match(/[\d.]+/g);return !m||m[3]==='0'?'':'#'+m.slice(0,3).map(function(x){return ('0'+(+x).toString(16)).slice(-2)}).join('')};
  Array.prototype.slice.call(document.querySelectorAll('body *')).forEach(function(e){if(out.length>=30||/^(SCRIPT|STYLE|TEMPLATE|OPTION)$/.test(e.tagName))return;var r=e.getBoundingClientRect(),s=getComputedStyle(e);if(r.width<2||r.height<2||s.visibility=='hidden')return;
    var t=Array.prototype.filter.call(e.childNodes,function(n){return n.nodeType==3}).map(function(n){return n.textContent}).join(' ').replace(/\s+/g,' ').trim();if(!t&&!/^(INPUT|SELECT|TEXTAREA)$/.test(e.tagName))return;
    var c=typeof e.className=='string'&&e.className.trim()?'.'+e.className.trim().split(/\s+/).join('.'):'',b=hex(s.backgroundColor);
    out.push(e.tagName.toLowerCase()+(e.id?'#'+e.id:'')+c+', letters '+Math.round(parseFloat(s.fontSize))+' px'+(+s.fontWeight>=600?' bold':'')+', '+hex(s.color)+(b?' on '+b:'')+', '+Math.round(r.width)+' by '+Math.round(r.height)+' px, '+Math.round(r.top+scrollY)+' px down'+(t?': “'+t.slice(0,60)+'”':''))});return JSON.stringify(out)})()"""

    /** Uses the page once, from the start: fills the boxes, presses every button that adds or starts something, and ticks what can be ticked. */
    const val USE = """(function(){var out={done:false};window.__used=out;
  var seen=function(e){var r=e.getBoundingClientRect(),s=getComputedStyle(e);return r.width>1&&r.height>1&&s.visibility!='hidden'};
  var all=function(q){return Array.prototype.slice.call(document.querySelectorAll(q)).filter(seen)};
  var fill=function(){document.querySelectorAll('select').forEach(function(e){if(!e.value||e.selectedIndex<0){for(var i=0;i<e.options.length;i++)if(e.options[i].value&&!e.options[i].disabled){e.selectedIndex=i;e.dispatchEvent(new Event('change',{bubbles:true}));break}}});
    all('input,textarea').forEach(function(e){if(e.value||/^(checkbox|radio|button|submit|range|color|file|hidden)$/.test(e.type))return;
    e.value={number:'12',date:'2026-06-15',time:'08:30',month:'2026-06',email:'a@b.co',tel:'5550100'}[e.type]||'Test';['input','change'].forEach(function(n){e.dispatchEvent(new Event(n,{bubbles:true}))})})};
  ['alert','confirm','prompt'].forEach(function(n){window[n]=function(){return n=='prompt'?'Test':true}});
  var undoes=/^(x|×|✕|✖|🗑.*)$|\b(reset|clear|cancel|close|delete|remove|undo|stop|pause|back|done|start over|new day)\b/i;
  var label=function(e){return (e.innerText||e.value||e.getAttribute('aria-label')||e.title||'').trim()};
  var used=[],n=0,next=function(){fill();
    var b=all('button,[role=button],input[type=submit],input[type=button]').filter(function(e){return !e.disabled&&used.indexOf(e)<0&&used.indexOf(label(e))<0&&label(e)&&!undoes.test(label(e))})[0];
    if(!b||n++>=8){var c=all('input[type=checkbox]').filter(function(e){return !e.checked&&!e.disabled})[0];if(c)c.click();
      // Three teas pressed at once: the clock still showed the first one, and a second later the last. A right app was blamed for running too fast.
      setTimeout(function(){out.done=true},1300);return}
    used.push(b);used.push(label(b));try{b.click()}finally{setTimeout(next,120)}};next()})()"""

    /** Enters three things, one after the other, and reads in which order the page lists them. */
    const val ORDER = """(function(){var out={done:false,order:[],dated:false,twice:''};window.__order=out;
  var seen=function(e){var r=e.getBoundingClientRect(),s=getComputedStyle(e);return r.width>1&&r.height>1&&s.visibility!='hidden'};
  var all=function(q){return Array.prototype.slice.call(document.querySelectorAll(q)).filter(seen)};
  ['alert','confirm','prompt'].forEach(function(n){window[n]=function(){return n=='prompt'?'':true}});
  var label=function(e){return (e.innerText||e.value||e.getAttribute('aria-label')||e.title||'').trim()};
  var things=[['Mango','2026-06-15','12'],['Apple','2026-09-20','30'],['Zebra','2026-02-10','5']],i=0;
  // Every letter typed into a gift list made a new person: M, Mo, Mom. So this types like a person, and counts.
  var alone=function(w){var l=[],t=document.createTreeWalker(document.body,4),x;while(x=t.nextNode())if(x.nodeValue.trim()==w&&!/^(OPTION|SCRIPT|STYLE)$/.test(x.parentNode.tagName)&&seen(x.parentNode))l.push(x.parentNode);return l};
  var twins=function(w){var l=alone(w);return l.some(function(a,k){return l.some(function(b,m){return m>k&&a.tagName==b.tagName&&a.className==b.className})})};
  var next=function(){if(i>=3){var t=document.body.innerText;
      if(things.every(function(x){return alone(x[0].slice(0,4)).length}))out.twice='typing';else if(things.every(function(x){return twins(x[0])}))out.twice='adding';
      var at=things.map(function(x){return [x[0],t.indexOf(x[0])]});
      if(at.every(function(x){return x[1]>=0}))out.order=at.sort(function(a,b){return a[1]-b[1]}).map(function(x){return x[0]});out.done=true;return}
    var x=things[i++],named=false;all('input,textarea').forEach(function(e){if(/^(checkbox|radio|button|submit|range|color|file|hidden|search)$/.test(e.type)||/search|filter/i.test((e.placeholder||'')+e.id))return;
      if(e.type=='date')out.dated=true;var plain=!/^(date|number|time|month|email|tel|datetime-local|week)$/.test(e.type);
      e.value={date:x[1],number:x[2],time:'08:30',month:x[1].slice(0,7),email:'a@b.co',tel:'5550100'}[e.type]||(plain&&!named?x[0]:'note');if(plain&&!named){var full=e.value;for(var k=1;k<full.length;k++){if(!e.isConnected)break;e.value=full.slice(0,k);e.dispatchEvent(new Event('input',{bubbles:true}))}e.value=full}if(plain)named=true;
      ['input','change'].forEach(function(n){e.dispatchEvent(new Event(n,{bubbles:true}))})});
    var b=named&&all('button,[role=button],input[type=submit],input[type=button]').filter(function(e){return !e.disabled&&/\b(add|save|put|log|new|enter|keep)\b|^\+/i.test(label(e))})[0];
    if(!b){out.done=true;return}try{b.click()}finally{setTimeout(next,150)}};next()})()"""

    /** The next day, once more: buttons that did nothing the first time, and what only shows when the time is over, like "Tea is ready!". "Watered" has nothing to do on the day it was watered. */
    fun again(names: List<String>) = """(function(names){var out={done:false,changed:[]};window.__again=out;
  var look=function(){return document.body.innerText+JSON.stringify(localStorage)},i=0,tapped=[],next=function(){
    if(i>=names.length){var tap=tapped.length<4&&window.__tap&&window.__tap(tapped);if(!tap){out.done=true;return}tapped.push(tap);try{tap.click()}finally{setTimeout(next,120)}return}
    var n=names[i++],b=Array.prototype.slice.call(document.querySelectorAll('button,[role=button],input[type=submit],input[type=button]')).filter(function(e){return !e.disabled&&e.getBoundingClientRect().width>1&&(e.innerText||e.value||e.getAttribute('aria-label')||e.title||'').trim().replace(/\s+/g,' ').slice(0,40)==n})[0];
    if(!b){next();return}var was=look();try{b.click()}finally{setTimeout(function(){if(look()!=was)out.changed.push(n);next()},200)}};next()})(${kotlinx.serialization.json.JsonArray(names.map { kotlinx.serialization.json.JsonPrimitive(it) })})"""
}
