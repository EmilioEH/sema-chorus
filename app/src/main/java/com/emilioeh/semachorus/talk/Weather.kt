package com.emilioeh.semachorus.talk

import com.emilioeh.semachorus.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

/** A town, the way the weather service knows it. */
data class Town(val name: String, val area: String?, val country: String, val code: String, val lat: Double, val lon: Double) {
    /** With the state or the country, so you see it when it's the wrong Springfield. */
    val full get() = listOfNotNull(name, area?.takeIf { it != name && (code == "US" || code == "CA" || code == "AU") } ?: country.takeIf { it != name }).joinToString(", ")
}

/** One day's forecast. */
data class Sky(val day: LocalDate, val code: Int, val high: Int, val low: Int, val rain: Int?, val wind: Int?, val rises: LocalTime? = null, val sets: LocalTime? = null)

/** [now] is the temperature at this moment, and [feels] is how warm it feels. */
data class Forecast(val town: Town, val now: Int?, val feels: Int?, val days: List<Sky>, val fahrenheit: Boolean)

/** Where the weather comes from. Only the town's name, and then its place on the map, leave the phone. */
interface Skies {
    suspend fun towns(name: String): List<Town>
    suspend fun forecast(town: Town, fahrenheit: Boolean): Forecast
}

/**
 * Open-Meteo: free for an app like this one, no account and no key. A web search only finds pages *about* the weather. On
 * December 30, 2026, "look up the weather today" got a general guide to jackets.
 */
class OpenMeteo : Skies {
    private val json = Json { ignoreUnknownKeys = true }
    override suspend fun towns(name: String) = readTowns(get("https://geocoding-api.open-meteo.com/v1/search?count=20&language=en&format=json&name=" + URLEncoder.encode(name, "UTF-8")))
    override suspend fun forecast(town: Town, fahrenheit: Boolean) = read(town, fahrenheit, get("https://api.open-meteo.com/v1/forecast?latitude=%.2f&longitude=%.2f".format(Locale.US, town.lat, town.lon) +
        "&current=temperature_2m,apparent_temperature&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,wind_speed_10m_max,sunrise,sunset&timezone=auto&forecast_days=8" + (if (fahrenheit) "&temperature_unit=fahrenheit&wind_speed_unit=mph" else "")))

    fun readTowns(text: String): List<Town> = runCatching { (json.parseToJsonElement(text).jsonObject["results"] as? JsonArray).orEmpty().mapNotNull { r ->
        val o = r as? JsonObject ?: return@mapNotNull null
        fun word(k: String) = (o[k] as? JsonPrimitive)?.contentOrNull
        fun number(k: String) = (o[k] as? JsonPrimitive)?.doubleOrNull
        Town(word("name") ?: return@mapNotNull null, word("admin1"), word("country").orEmpty(), word("country_code").orEmpty(), number("latitude") ?: return@mapNotNull null, number("longitude") ?: return@mapNotNull null)
    } }.getOrDefault(emptyList())

    fun read(town: Town, fahrenheit: Boolean, text: String): Forecast = try {
        val all = json.parseToJsonElement(text).jsonObject; val day = all["daily"]!!.jsonObject; val at = all["current"] as? JsonObject
        fun at(k: String, i: Int) = (day[k] as? JsonArray)?.getOrNull(i)?.jsonPrimitive
        fun whole(p: JsonPrimitive?) = p?.doubleOrNull?.roundToInt()
        Forecast(town, whole(at?.get("temperature_2m")?.jsonPrimitive), whole(at?.get("apparent_temperature")?.jsonPrimitive), day["time"]!!.jsonArray.indices.mapNotNull { i ->
            Sky(LocalDate.parse(at("time", i)!!.content), whole(at("weather_code", i)) ?: return@mapNotNull null, whole(at("temperature_2m_max", i)) ?: return@mapNotNull null, whole(at("temperature_2m_min", i)) ?: return@mapNotNull null,
                whole(at("precipitation_probability_max", i)), whole(at("wind_speed_10m_max", i)), time(at("sunrise", i)), time(at("sunset", i)))
        }.ifEmpty { throw IOException("no days") }, fahrenheit)
    } catch (e: IOException) { throw e } catch (e: RuntimeException) { throw IOException("the weather came back broken") }
    private fun time(p: JsonPrimitive?) = p?.contentOrNull?.substringAfter('T', "")?.let { t -> runCatching { LocalTime.parse(t) }.getOrNull() }

    private suspend fun get(address: String): String = withContext(Dispatchers.IO) {
        val conn = URI(address).toURL().openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 7_000; conn.readTimeout = 10_000; conn.instanceFollowRedirects = false; conn.setRequestProperty("User-Agent", "SemaChorus-Android")
            val code = conn.responseCode
            if (code == 429) throw IOException("too many questions for now")
            if (code !in 200..299) throw IOException("it said $code")
            conn.inputStream.bufferedReader().use { it.readText().take(200_000) }
        } finally { conn.disconnect() }
    }
}

/** When somebody asks about the weather, for which town and days, and what Sema may say about it. */
object Weather {
    private fun flat(t: String) = t.trim().replace('’', '\'')
    private val sky = Regex("\\b(weather|forecast|temperature outside|sunset|sunrise)\\b|\\b(will|is|does|did) (it|there)( be| look like it('s| is| will))? ?(still |going to |gonna )?(rain(ing)?|snow(ing)?|storm(ing)?|be (hot|cold|warm|sunny|windy|nice|wet|humid|freezing|cloudy)|hot|cold|warm|sunny|windy|freezing|cloudy|humid)\\b|\\bit('s| is) (gonna|going to) (rain|snow|storm|be (hot|cold|warm|sunny|windy|nice|wet|humid|freezing|cloudy))\\b|\\bhow (hot|cold|warm|windy|humid) (is it|will it|does it|it's|it is)\\b|\\b(what|when)('s| is) the (temp|temperature)\\b|\\b(any |chance of )(rain|snow)\\b", RegexOption.IGNORE_CASE)
    // "What should I wear today?" is a question about the weather too.
    private val wear = Regex("\\b(what (should|do|can|could|to) (i )?(wear|put on)|what to wear|(do|will|should|would) i (need|want|bring|take|wear|grab|pack)\\b.{0,14}\\b(jacket|coat|umbrella|sweater|hoodie|shorts|sunscreen|layers|gloves|boots|scarf)|(outfit|clothes|what to wear|something to wear)\\b.{0,30}\\b(today|tonight|tomorrow|outside|weekend|weather)|(today|tonight|tomorrow|weather)\\b.{0,40}\\b(outfit|wear|clothes))\\b", RegexOption.IGNORE_CASE)
    // Not the forecast: how weather works, how it was, a place you only talk about, and an app that shows it.
    private val other = Regex("\\b(hate|love|sick of|tired of|done with|can't stand|enjoying|apps?|build|widget|tracker|screen|yesterday|last (night|week|month|year|summer|winter)|was it|did it|average|usually|normally|typical(ly)?|climate|record|ever|history|january|february|march|april|may be|june|july|august|september|october|november|december|(in|during|for) (the )?(spring|summer|fall|autumn|winter)|why|what causes|how (does|do|is) (the )?(weather|rain|snow|wind) (work|form|made)|under the weather|news|hurricane|mars|moon|movie|song|book|weather the)\\b", RegexOption.IGNORE_CASE)
    private val telling = Regex("^(i|we|my|it|it's|this|that|the weather|today|yesterday)\\b", RegexOption.IGNORE_CASE)

    /** "Oh can you look up the weather today and recommend an outfit for me?" */
    fun asks(text: String): Boolean { val t = flat(text)
        if (other.containsMatchIn(t) || !sky.containsMatchIn(t) && !wear.containsMatchIn(t)) return false
        // "The weather is awful" only tells. A question, or an order to look, wants the forecast.
        return t.contains('?') || Prompts.isQuestion(t) || Regex("^((so|ok|hey|and|sema)[, ]+)*(will|is|does|do|should|what|when|how|any)\\b|\\bif (it|it's|it is|there)\\b", RegexOption.IGNORE_CASE).containsMatchIn(t) || Lookup.wants(t) || wear.containsMatchIn(t) || !telling.containsMatchIn(t) && Regex("\\b(weather|forecast|look|check|tell|show|need|want)\\b", RegexOption.IGNORE_CASE).containsMatchIn(t) && Regex("\\b(weather|forecast)\\b", RegexOption.IGNORE_CASE).containsMatchIn(t) && t.length < 60 }
    fun wantsAdvice(text: String) = wear.containsMatchIn(flat(text)) || Regex("\\b(outfit|wear|clothes|dress|jacket|coat|umbrella|sweater|hoodie|shorts)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)

    private val word = Regex("[\\p{L}][\\p{L}'.-]*|\\d{5}")
    private val common = ("a an the and or but so then also of to for in on at near around outside over be is it it's its this that i i'm im me my mine we us our you your can could would should will shall do does did don't not no " +
        "what what's whats when when's where how how's hows which who tell show give get look looking looks up check find out see search google please pls hey hi ok okay oh ah um hmm sema quick just maybe really actually now right today tonight tomorrow later soon week weekend next " +
        "morning afternoon evening night day days hour hours minute monday tuesday wednesday thursday friday saturday sunday weather forecast temperature temp sunset sunrise rain raining rainy snow snowing storm hot cold warm sunny windy nice wet humid freezing cloudy cooler warmer " +
        "like going gonna go need want wear wearing put bring take grab pack recommend suggest pick help choose outfit outfits clothes clothing dress jacket coat umbrella sweater hoodie shorts pants shoes boots sunscreen layers something anything everything good best idea ideas based about with if any chance " +
        "work office school run running walk walking hike hiking party dinner lunch breakfast date trip bike ride kids dog here there town city area location high low degrees fahrenheit celsius have has got let's lets from by before after still yet again thanks thank bye me us").split(" ").toSet()
    private val states = mapOf("al" to "Alabama", "ak" to "Alaska", "az" to "Arizona", "ar" to "Arkansas", "ca" to "California", "co" to "Colorado", "ct" to "Connecticut", "de" to "Delaware", "fl" to "Florida", "ga" to "Georgia", "hi" to "Hawaii", "id" to "Idaho", "il" to "Illinois", "in" to "Indiana", "ia" to "Iowa", "ks" to "Kansas", "ky" to "Kentucky", "la" to "Louisiana", "me" to "Maine", "md" to "Maryland", "ma" to "Massachusetts", "mi" to "Michigan", "mn" to "Minnesota", "ms" to "Mississippi", "mo" to "Missouri", "mt" to "Montana", "ne" to "Nebraska", "nv" to "Nevada", "nh" to "New Hampshire", "nj" to "New Jersey", "nm" to "New Mexico", "ny" to "New York", "nc" to "North Carolina", "nd" to "North Dakota", "oh" to "Ohio", "ok" to "Oklahoma", "or" to "Oregon", "pa" to "Pennsylvania", "ri" to "Rhode Island", "sc" to "South Carolina", "sd" to "South Dakota", "tn" to "Tennessee", "tx" to "Texas", "ut" to "Utah", "vt" to "Vermont", "va" to "Virginia", "wa" to "Washington", "wv" to "West Virginia", "wi" to "Wisconsin", "wy" to "Wyoming", "dc" to "District of Columbia")
    /** Words that could be a town. Without any, nobody has to ask the model. */
    fun mayName(text: String) = word.findAll(flat(text)).any { it.value.lowercase().trimEnd('.', '\'') !in common }
    /** Asked when a word is left that could be one. */
    fun whichTown(text: String) = Prompts.turn("user", "Which town, city or place does this message want the weather for? Write only its name, exactly as it stands in the message. Write NONE when the message doesn't name one.\n\n" +
        "Message: whats it like in san antonio tomorrow") + Prompts.turn("model", "san antonio") + Prompts.turn("user", "Message: do I need a jacket for the concert tonight") + Prompts.turn("model", "NONE") +
        Prompts.turn("user", "Message: weather Portland Maine this weekend") + Prompts.turn("model", "Portland Maine") + Prompts.turn("user", "Message: ${Prompts.plain(text, 400)}") + Prompts.ANSWER
    /** What the model wrote, when it really stands in the message. */
    fun named(answer: String, text: String): String? = answer.lines().first().trim().trim('"', '.', '“', '”').takeIf { a -> a.length in 2..40 && !a.equals("none", true) && word.findAll(a).toList().let { w -> w.isNotEmpty() && w.all { x -> Regex("\\b${Regex.escape(x.value)}\\b", RegexOption.IGNORE_CASE).containsMatchIn(flat(text)) } && w.any { x -> x.value.lowercase() !in common } } }

    /** "Portland, Maine" and "austin tx": the name to look for, and what has to stand behind it. */
    fun split(town: String): Pair<String, String?> {
        val t = town.trim().trimEnd('.', '!', ','); if (',' in t) return t.substringBefore(',').trim() to t.substringAfter(',').substringBefore(',').trim().let { states[it.lowercase().trimEnd('.')] ?: it }.ifEmpty { null }
        val w = t.split(Regex("\\s+")); if (w.size < 2) return t to null
        states[w.last().lowercase()]?.takeIf { w.last().length == 2 }?.let { return w.dropLast(1).joinToString(" ") to it }
        states.values.filter { t.endsWith(" $it", ignoreCase = true) }.maxByOrNull { it.length }?.let { return t.dropLast(it.length + 1).trim() to it }
        return t to null
    }
    /** The biggest one comes first from the service. A state or a country narrows it down. */
    fun best(found: List<Town>, area: String?): Town? = if (area == null) found.firstOrNull() else found.firstOrNull { it.area.equals(area, true) || it.country.equals(area, true) || it.code.equals(area, true) }

    const val WHICH = "Which town are you in? Only its name leaves your phone, to Open-Meteo, a weather service. I'll remember it for next time."
    fun unknown(town: String) = "I can't find a town called “$town”. Which one is near you?"
    fun asksTown(text: String?) = text == WHICH || text != null && text.startsWith("I can't find a town called")
    private val iAm = Regex("^((it's|its|im|i'm|i am|i live|we live|we're|we are|i'm near|near|in|at|from|living|currently|right|over|just|outside|ok|oh|um|yes|sure)[, ]+)+", RegexOption.IGNORE_CASE)
    private val noTown = Regex("\\b(never ?mind|nvm|forget|nothing|stop|skip|no|nah|why|you|your|that|this|don'?t|lol|haha|whatever|later|not|telling|private|secret)\\b|\\?", RegexOption.IGNORE_CASE)
    /** "I'm in Austin", right after Sema asked. */
    fun answered(text: String): String? { val t = iAm.replace(flat(text), "").trim().trimEnd('.', '!').replace(Regex(" (right now|now|today|please|area)$", RegexOption.IGNORE_CASE), "")
        return t.takeIf { it.length in 2..40 && it.split(Regex("\\s+")).size <= 4 && !noTown.containsMatchIn(it) && Regex("[\\p{L}\\d .,'-]+").matches(it) && mayName(it) } }

    private const val NOTE = "Town for the weather: "
    fun note(town: String) = NOTE + town
    fun isTown(note: String) = note.startsWith(NOTE)
    /** The one you said before. You can take it out in Settings. "I live in Austin", written down by you, counts as well. */
    fun known(world: World): String? = world.aboutYou.lastOrNull { isTown(it.text) }?.text?.removePrefix(NOTE) ?: world.aboutYou.firstNotNullOfOrNull { n -> Regex("^(?:that )?i(?:'m| am)? ?(?:live|living|based) in ([\\p{Lu}][\\p{L}'.-]+(?:,? [\\p{Lu}][\\p{L}'.-]+){0,2})\\.?$").find(flat(n.text).replaceFirstChar { it.lowercase() })?.groupValues?.get(1) }

    private val source = "https://open-meteo.com/"
    val page = WebPage("Open-Meteo", source)
    /** The forecast that Sema gave a moment ago. A few other words may have come in between. */
    fun before(said: Msg, world: World) = world.chat.filter { it.id < said.id && !it.mine }.takeLast(4).lastOrNull { m -> m.pages.any { it.address == source } }
    private val more = Regex("^((and|so|ok|okay|what about|how about|what if|now)[, ]+)*(on |for |the |this |next )*(tonight|tomorrow|today|(day after )?tomorrow|weekend|week|monday|tuesday|wednesday|thursday|friday|saturday|sunday)( (night|morning|evening|afternoon|then))?[?.! ]*$|^((and|so|ok|okay)[, ]+)*(and|what about|how about) in [\\p{L} .,'-]{3,40}\\??$", RegexOption.IGNORE_CASE)
    /** "And tomorrow?", "what about in Dallas?" */
    fun goesOn(said: Msg, world: World) = more.matches(flat(said.text)) && (before(said, world) != null || world.chat.filter { it.id < said.id && !it.mine }.takeLast(4).any { it.text == GONE })

    private val degrees = Regex("(-?\\d+) ?(°|degrees?\\b)|\\b(high|low|temperature) (of|around|near) (about |around )?(-?\\d+)|\\b(low|mid|high|upper)?[- ]?\\d0s\\b(?= (today|tomorrow|tonight|outside))", RegexOption.IGNORE_CASE)
    private val skyWord = Regex("\\b(sun|sunny|sunshine|clouds?|cloudy|clear(er)?|rain\\w*|showers?|snow\\w*|storm\\w*|wind(y|ier)?|humid|warm(er)?|cool(er)?|cold(er)?|hot(ter)?|forecast)\\b", RegexOption.IGNORE_CASE)
    /** A temperature that nobody looked up. Asked "and tomorrow?", the model once said 65° as if it knew, and another time "a bit clearer". */
    fun madeUp(answer: String, said: Msg, world: World): Boolean {
        val heard = (world.chat.filter { it.id < said.id }.takeLast(12).map { it.text } + said.text).flatMap { t -> number.findAll(t).map { it.value } }.toSet()
        val about = sky.containsMatchIn(answer) || Regex("\\b(today|tomorrow|tonight|outside|weather|sunny|rain\\w*|cloudy)\\b", RegexOption.IGNORE_CASE).containsMatchIn(answer)
        if (more.matches(flat(said.text)) && before(said, world) == null && skyWord.containsMatchIn(answer)) return true
        return about && degrees.findAll(answer).any { m -> number.findAll(m.value).any { it.value !in heard } }
    }

    /** The days the message is about, as places in the forecast. Null for a day that is too far away. */
    fun days(text: String, today: LocalDate): List<Int>? {
        val t = flat(text).lowercase()
        if (Regex("\\b(next month|in (two|three|\\d+) weeks|next week(end)?)\\b").containsMatchIn(t)) return null
        val out = sortedSetOf<Int>()
        if (Regex("\\bday after tomorrow\\b").containsMatchIn(t)) out += 2 else if (Regex("\\btomorrow\\b").containsMatchIn(t)) out += 1
        if (Regex("\\b(today|tonight|now|this (morning|afternoon|evening))\\b").containsMatchIn(t)) out += 0
        java.time.DayOfWeek.entries.forEach { d -> if (Regex("\\b${d.getDisplayName(TextStyle.FULL, Locale.US).lowercase()}\\b").containsMatchIn(t)) out += Math.floorMod(d.value - today.dayOfWeek.value, 7) }
        if ("weekend" in t) { val sat = Math.floorMod(6 - today.dayOfWeek.value, 7); if (today.dayOfWeek.value == 7) out += 0 else { out += sat; out += sat + 1 } }
        if (Regex("\\b(this week|the week|next (few|couple|\\d) days|coming days|7 days|seven days)\\b").containsMatchIn(t)) out += 0..6
        return out.ifEmpty { sortedSetOf(0) }.toList()
    }
    const val TOO_FAR = "I can only see a week ahead, and the weather isn't sure of itself much further than that. Ask me again closer to the day."
    const val GONE = "I couldn't get the forecast just now. Try me again in a minute."

    private fun kind(code: Int) = when (code) { 0 -> "clear and sunny"; 1 -> "mostly sunny"; 2 -> "partly cloudy"; 3 -> "cloudy"; 45, 48 -> "foggy"; in 51..57 -> "drizzly"; in 61..67, in 80..82 -> "rainy"; in 71..77, 85, 86 -> "snowy"; in 95..99 -> "stormy"; else -> "mixed" }
    private fun Forecast.t(n: Int) = "$n°" + if (fahrenheit) "F" else "C"
    private val hour = DateTimeFormatter.ofPattern("h:mm a", Locale.US)
    private fun day(i: Int, d: LocalDate) = when (i) { 0 -> "Today"; 1 -> "Tomorrow"; else -> d.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.US) }

    /** What the service says, in words. Everything Sema may say about it stands here. */
    fun facts(f: Forecast, days: List<Int>, text: String): String = "The forecast for ${f.town.full}:\n" + days.mapNotNull { i -> f.days.getOrNull(i)?.let { s ->
        "${day(i, s.day)}: ${kind(s.code)}, high ${f.t(s.high)}, low ${f.t(s.low)}" + (s.rain?.let { ", $it% chance of rain" } ?: "") + (s.wind?.takeIf { it >= (if (f.fahrenheit) 18 else 29) }?.let { ", windy, up to $it ${if (f.fahrenheit) "mph" else "km/h"}" } ?: "") +
            (if (Regex("\\bsun(set|rise)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)) listOfNotNull(s.rises?.let { "sunrise ${it.format(hour)}" }, s.sets?.let { "sunset ${it.format(hour)}" }).joinToString("") { ", $it" } else "") + "." } }.joinToString("\n") +
        (if (0 in days && f.now != null) "\nRight now: ${f.t(f.now)}" + (f.feels?.takeIf { kotlin.math.abs(it - f.now) >= 4 }?.let { ", feels like ${f.t(it)}" } ?: "") + "." else "")

    private fun warm(f: Forecast, n: Int) = if (f.fahrenheit) n else (n * 9 / 5 + 32)
    /** What to put on. A rule, because it always has the same answer. */
    fun wear(f: Forecast, i: Int, text: String = ""): String { val s = f.days[i]; val h = warm(f, if (Regex("\\b(tonight|this evening)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)) (s.high + s.low) / 2 else s.high); val l = warm(f, s.low)
        val base = when { h >= 82 -> "shorts and a light T-shirt"; h >= 70 -> "a T-shirt and light pants"; h >= 58 -> "jeans and a long-sleeve shirt"; h >= 45 -> "jeans, a sweater and a jacket"; h >= 32 -> "a warm coat over a sweater"; else -> "your warmest coat, a hat and gloves" }
        return base + (if (h >= 58 && l < 55) ", with a jacket for later" else "") + if ((s.rain ?: 0) >= 40) if (s.code in 71..77 || s.code in 85..86) ". Boots too, for the snow" else ". Take an umbrella" else "" }

    private val yesNo = Regex("\\b(is|will|gonna|going to|does|do|should|any|chance|supposed to|need)\\b.*\\b(rain|snow|umbrella)", RegexOption.IGNORE_CASE)
    /** "Is it gonna snow tomorrow?" got the temperature, and never a no. */
    fun verdict(f: Forecast, days: List<Int>, text: String): String? {
        val what = yesNo.find(text)?.groupValues?.get(2)?.lowercase() ?: return null; val some = days.mapNotNull { f.days.getOrNull(it) }; if (some.isEmpty()) return null
        fun snows(s: Sky) = s.code in 71..77 || s.code in 85..86
        val rain = some.maxOf { it.rain ?: 0 }; val falls = some.any { it.code >= 51 }
        return if (what == "snow") when { some.any(::snows) -> "Yes, there's snow in the forecast."; rain < 20 && !falls -> "No snow in the forecast."; else -> "It doesn't say snow, but there's a $rain% chance of rain." }
        else when { some.any(::snows) -> "Yes, snow."; rain >= 50 || falls && rain >= 30 -> "Yes, it looks like rain."; rain < 20 && !falls -> "No rain in the forecast."; else -> "Maybe: there's a $rain% chance of rain." }
    }

    /** The forecast in the app's own words. Dry, and always right. */
    fun plainly(f: Forecast, days: List<Int>, text: String): String {
        val lines = days.take(7).mapNotNull { i -> f.days.getOrNull(i)?.let { s -> "${day(i, s.day)}${if (i == days.first()) " in ${f.town.full}" else ""}: ${kind(s.code)}, ${f.t(s.high)} at most and ${f.t(s.low)} at the lowest" + (s.rain?.takeIf { it >= 20 }?.let { ", $it% chance of rain" } ?: "") + "." } }
        return (verdict(f, days, text)?.let { "$it " } ?: "") + lines.joinToString(if (lines.size > 2) "\n" else " ") + (if (days == listOf(0) && f.now != null) " Right now it's ${f.t(f.now)}." else "") + if (wantsAdvice(text)) " I'd wear ${wear(f, days.first().coerceAtMost(f.days.lastIndex), text)}." else ""
    }
    fun answer(f: Forecast, days: List<Int>, said: Msg): String = Prompts.turn("system", "You are Sema, texting with a friend. You just checked the weather for them. Write one to three short sentences, warm and plain, no lists. Say the temperature and the sky first, in your own words. Use only the numbers from the forecast and never mention rain, snow or wind that isn't in it." +
        if (wantsAdvice(said.text)) " Then give them one clear outfit, piece by piece, that fits those numbers. A good pick here: ${wear(f, days.first().coerceAtMost(f.days.lastIndex), said.text)}. Don't ask what they own." else "") +
        Prompts.turn("user", "${facts(f, days, said.text)}\n\nMy question: ${Prompts.plain(said.text, 400)}" + (verdict(f, days, said.text)?.let { "\nThe answer to it: $it Say that first, in your own words." } ?: "")) + Prompts.ANSWER

    private val bareNumber = Regex("\\b((?:high|low)s? (?:of |around |about |near )+)(-?\\d{1,3})\\b(?! ?(?:°|degrees|%|mph|km|[ap]m\\b|:|to \\d))", RegexOption.IGNORE_CASE)
    /** "A high of 70 and a low of 48": 70 what? */
    fun signed(answer: String) = bareNumber.replace(answer) { it.groupValues[1] + it.groupValues[2] + "°" }

    private val wet = Regex("\\b(rain\\w*|umbrella|showers?|wet|drizzl\\w*|storm\\w*|snow\\w*)\\b", RegexOption.IGNORE_CASE)
    private val dry = Regex("\\b(no|not|won't|without|isn't|zero|skip|leave|dry|don't|unlikely|low|slim|small|little|only|just|barely|hardly)\\b", RegexOption.IGNORE_CASE)
    private val number = Regex("-?\\d+")
    /** Every number stands in the forecast, one of the temperatures is there, and it doesn't rain when it doesn't. */
    fun holds(answer: String, f: Forecast, days: List<Int>, text: String): Boolean {
        val facts = facts(f, days, text); val there = number.findAll(facts).map { it.value }.toSet(); val said = number.findAll(answer.replace("−", "-")).map { it.value }.toList()
        val some = days.mapNotNull { f.days.getOrNull(it) }; val temps = (some.flatMap { listOf(it.high, it.low) } + listOfNotNull(f.now, f.feels)).map { it.toString() }
        // "In the 60s" and "mid-50s" are ways to say it too.
        val tens = Regex("\\b(\\d)0s\\b").findAll(answer).map { it.groupValues[1] }.toList(); val left = said.filter { n -> tens.none { "${it}0" == n } }
        if (left.any { it !in there } || tens.any { t -> temps.none { it.length == 2 && it.startsWith(t) } }) return false
        if (left.none { it in temps } && tens.isEmpty() && !Regex("\\bsun(set|rise)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)) return false
        if (some.all { (it.rain ?: 0) < 20 && it.code < 51 } && answer.split(Regex("(?<=[.!?])\\s+")).any { wet.containsMatchIn(it) && !dry.containsMatchIn(it.replace('’', '\'')) }) return false
        val first = verdict(f, days, text)
        if (first != null && first.startsWith("No") && answer.split(Regex("(?<=[.!?])\\s+")).none { wet.containsMatchIn(it) && dry.containsMatchIn(it.replace('’', '\'')) }) return false
        return !(some.any { (it.rain ?: 0) >= 60 } && !wet.containsMatchIn(answer))
    }
}
