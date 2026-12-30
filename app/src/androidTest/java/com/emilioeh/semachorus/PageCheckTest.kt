package com.emilioeh.semachorus

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.emilioeh.semachorus.work.PageReport
import com.emilioeh.semachorus.work.PhonePageCheck
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** On a real Android: does the check see what breaks, and can a page get out? */
@RunWith(AndroidJUnit4::class)
class PageCheckTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private fun open(html: String, js: String = ""): PageReport {
        val root = File(context.cacheDir, "page-${System.nanoTime()}").apply { mkdirs() }
        File(root, "index.html").writeText("<!doctype html><html><head><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"></head><body>$html<script src=\"app.js\"></script></body></html>")
        File(root, "app.js").writeText(js)
        return runBlocking { PhonePageCheck(context).check(root) }
    }

    @Test fun aWorkingAppIsFine() {
        val said = open("<h1>Tips</h1><input type=\"number\" id=\"a\"><button id=\"b\">Add</button><button id=\"c\">Clear</button><p id=\"out\"></p>",
            "b.onclick = () => { localStorage.setItem('x', a.value); out.textContent = Number(localStorage.getItem('x')) * 2; if (out.textContent !== '24') throw new Error('it was ' + out.textContent) }; c.onclick = () => { if (confirm('Sure?')) out.textContent = '' }")
        assertEquals(said.toString(), emptyList<String>(), said.broken); assertEquals(2, said.pressed); assertTrue(said.shows > 3)
    }

    @Test fun whatBreaksIsSeen() {
        assertTrue(open("<p>Hi</p>", "nothing.here()").broken.single().let { "nothing is not defined" in it && "app.js, line 1" in it })
        assertTrue(open("<button onclick=\"boom()\">Go</button>").broken.single().let { "boom is not defined" in it })
        assertEquals(listOf("The page is empty."), open("").broken)
        assertTrue(open("<div style=\"width:900px\">Wide</div>").broken.single().let { "too wide" in it })
        assertTrue(open("<button onclick=\"for(;;){}\">Hang</button>").froze)
    }

    @Test fun aButtonThatDoesNothingIsSeen() {
        val said = open("<button id=\"b\">Split</button><div id=\"out\" style=\"display:none\"></div>", "b.onclick = () => { out.textContent = '3' }")
        assertEquals(said.toString(), listOf("Split"), said.quiet); assertEquals(listOf("out"), said.unseen); assertEquals(listOf("Split"), said.names)
        val fine = open("<button id=\"b\">Split</button><div id=\"out\"></div>", "b.onclick = () => { out.textContent = 0 / 0 }")
        assertEquals(fine.toString(), emptyList<String>(), fine.quiet); assertEquals(listOf("NaN"), fine.odd)
    }

    @Test fun aPageCanNotReachAnythingOutside() {
        val said = open("<p>Hi</p><img src=\"https://example.com/a.png\">", """
            fetch('https://example.com/').then(() => console.error('GOT OUT by fetch'), () => {});
            fetch('../app.js').then(r => { if (location.host !== 'check.sema.local') console.error('GOT OUT by address') });
            try { new WebSocket('wss://example.com/').onopen = () => console.error('GOT OUT by socket') } catch (e) {}
            if (window.RTCPeerConnection) console.error('GOT OUT by call');
            fetch('file:///data/data/com.emilioeh.semachorus.preview/files/sema.json').then(() => console.error('GOT OUT by file'), () => {});
        """)
        assertTrue(said.toString(), said.errors.none { "GOT OUT" in it }); assertTrue("it says what was refused", said.errors.isNotEmpty())
    }
}
