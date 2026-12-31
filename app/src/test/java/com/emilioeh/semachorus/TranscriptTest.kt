package com.emilioeh.semachorus

import com.emilioeh.semachorus.talk.*
import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneId

class TranscriptTest {
    private val zone = ZoneId.of("America/Chicago"); private val t = 1_798_704_300_000 // December 31, 2026, 2:05 AM in Texas
    private val about = Transcript.About("Sema Chorus 0.1.165", "SM-F971U1, Android 17", "Gemma 4 E4B")
    private val page = WebPage("Tomatoes in pots", "https://example.org/tomatoes")
    private val world = World(
        projects = listOf(Project("tea", "Tea Timer", "")),
        chat = listOf(
            Msg(1, true, "how do I grow tomatoes on a balcony", t),
            Msg(2, false, "Give them a big pot.\nAnd sun.", t + 5_400, took = "5.4 seconds. B wrote it.", from = "1 page", searched = "tomatoes balcony", pages = listOf(page), study = 7, good = false, off = "Too short", chips = listOf("More", "Thanks"),
                did = listOf(Did(What.READ, ms = 400), Did(What.SEARCH, "tomatoes balcony", "Found 5 pages", ms = 1_200, pages = listOf(page)), Did(What.WRITE, thought = "Tomatoes hate sun."))),
            Msg(3, true, "my token is github_pat_11ABCDEFG0123456789abcdef and ghp_abcdefghij0123456789ABCD", t + 9_000),
            Msg(4, false, "Hey.", t + 10_000),
            Msg(5, true, "build me a tea timer", t + 20_000, projectId = "tea", waiting = true)),
        jobs = listOf(Job(1, "tea", "Tea timer", "build me a tea timer", answers = listOf("3 minutes"), asked = listOf("How long?"), phase = Phase.WORKING, steps = listOf(Step(1, "Write", "Write the page", group = 1, state = StepState.DONE, log = listOf("Wrote app.js"))))),
        studies = listOf(Study(7, "How do I grow tomatoes on a balcony?", listOf(Point("A pot of 20 liters is enough.", page)), missing = listOf("wind"))))

    @Test fun `everything that was said is in it, and how each answer came about`() {
        val text = Transcript.of(world, world.chat, about, t + 60_000, zone); println(text)
        for (has in listOf("# A chat with Sema\n\n- Saved: December 31, 2026, 2:06 AM\n- App: Sema Chorus 0.1.165\n- Phone: SM-F971U1, Android 17\n- Model: Gemma 4 E4B", "- Messages: 5", "## Thursday, December 31\n\n### You, 2:05:00 AM\n\nhow do I grow tomatoes on a balcony",
            "### Sema, 2:05:05 AM\n\nGive them a big pot.  \nAnd sun.\n\nButtons: “More”, “Thanks”", "#### How I got there\n\n- 5.4 seconds. B wrote it.\n- Came from: 1 page\n- Your thumb: down. Too short\n\n1. Read your message (0.4 s)\n2. Searched “tomatoes balcony” (1.2 s)\n   - Found 5 pages\n   - Page: [Tomatoes in pots](https://example.org/tomatoes)\n3. Wrote an answer\n   - What I almost said:\n\n     > Tomatoes hate sun.",
            "- A pot of 20 liters is enough. [Tomatoes in pots](https://example.org/tomatoes)", "- Nothing solid found on: wind", " (Tea Timer)", "(not answered yet)", "## What I worked on", "- You asked: build me a tea timer\n- I asked: How long?\n- You said: 3 minutes\n- Now: working\n\n1. Write the page: done\n   - Wrote app.js")) assertTrue("missing: $has\n$text", has in text)
        assertEquals("a page stands there once per place", 2, Regex("example\\.org/tomatoes").findAll(text).count())
    }
    @Test fun `no key gets into the file`() {
        val text = Transcript.of(world, world.chat, about, t, zone, clean = { it.replace("balcony", "[redacted]") })
        assertFalse(text, "11ABCDEFG" in text || "abcdefghij" in text); assertTrue("github_pat_…left out" in text && "ghp_…left out" in text); assertFalse("balcony" in text)
    }
    @Test fun `a file name that every folder takes`() { val name = Transcript.file(t, zone); assertEquals("Sema chat, Dec 31, 2.05 AM.md", name); assertFalse(Regex("[:/\\\\*?\"<>|]").containsMatchIn(name)) }
}
