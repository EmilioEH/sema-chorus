package com.emilioeh.semachorus.speedtest

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DownloadTest {
    private val total = 2_583_221_408

    @Test fun isReadyOnlyWhenTheFileWasChecked() {
        assertEquals(ModelState.Ready, modelState(true, Net.SUCCEEDED, total, false))
        for (net in Net.entries + null) for (bytes in listOf(0L, total))
            assertFalse("$net $bytes", modelState(false, net, bytes, false) == ModelState.Ready)
        assertEquals(ModelState.Checking, modelState(false, Net.SUCCEEDED, total, false))
        assertEquals(ModelState.Missing, modelState(false, null, 0, false))
        assertTrue(modelState(false, null, 0, true) is ModelState.Broken)
    }

    @Test fun saysHowFarItIs() {
        val going = ModelState.Downloading(645_805_352, Net.RUNNING)
        assertEquals("25% done, 0.6 GB of 2.6 GB.\nAbout 24 minutes left.", downloadText(going, total, 1440.0))
        assertTrue(downloadText(going, total, null).contains("Working out"))
        assertTrue(downloadText(going.copy(net = Net.WAITING_FOR_WIFI), total, 60.0).contains("Waiting for Wi-Fi"))
        assertTrue(failedBecause(403).contains("guest Wi-Fi"))
    }

    @Test fun worksOutTheTimeLeft() {
        val pace = Pace()
        assertNull(pace.secondsLeft(0, 0, 100_000))
        assertNull(pace.secondsLeft(1_000, 1_000, 100_000))
        assertEquals(95.0, pace.secondsLeft(5_000, 5_000, 100_000)!!, 0.01)
        for (t in 6..60) pace.secondsLeft(t * 1000L, 5_000L + (t - 5) * 500, 100_000)
        assertEquals((100_000 - 33_000) / 500.0, pace.secondsLeft(61_000, 33_000, 100_000)!!, 1.0)
        assertNull("a restart begins again", pace.secondsLeft(62_000, 0, 100_000))
    }

    @Test fun checksTheWholeFile() {
        val f = File.createTempFile("model", ".bin").apply { deleteOnExit(); writeBytes(ByteArray(40_000_000) { 65 }) }
        assertEquals(PRACTICE.sha256, sha256(f))
        assertNull(sha256(f) { false })
        assertTrue(MODELS.all { it.sha256.length == 64 })
    }

    @Test fun endsWithWhatToDoNext() {
        val none = ending(Results("m", problems = mapOf("a" to "b")), false)
        assertEquals("The test didn't work", none.first)
        val r = Results("m", readings = listOf(Reading(Chip.AI, Step.Kind.READ, 512, 1.0)))
        assertEquals("Finished", ending(r, false).first)
        assertEquals("Finished, but 1 part didn't work", ending(r.copy(problems = mapOf("a" to "b")), false).first)
        assertTrue(ending(r, true).second.contains("left the app"))
        assertTrue(ending(r, false).second.contains("Copy the results"))
    }
}
