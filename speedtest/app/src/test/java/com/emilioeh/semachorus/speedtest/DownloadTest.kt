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

    @Test fun directDownloadFollowsRedirectsAndResumesAfterDrop() {
        val payload = ByteArray(131_072) { (it * 31 + 7).toByte() }
        val half = payload.size / 2
        val requests = java.util.concurrent.atomic.AtomicInteger(0)
        val sawRange = java.util.concurrent.atomic.AtomicReference<String?>(null)
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/start") { ex ->
            ex.responseHeaders.add("Location", "/file")
            ex.sendResponseHeaders(302, -1)
            ex.close()
        }
        server.createContext("/file") { ex ->
            val n = requests.incrementAndGet()
            if (n == 1) {
                ex.sendResponseHeaders(200, payload.size.toLong())
                ex.responseBody.write(payload, 0, half)
                ex.responseBody.flush()
                ex.close() // simulate dropped connection mid-transfer
            } else {
                val range = ex.requestHeaders.getFirst("Range")
                sawRange.set(range)
                val rest = payload.copyOfRange(half, payload.size)
                ex.responseHeaders.add("Content-Range", "bytes $half-${payload.size - 1}/${payload.size}")
                ex.sendResponseHeaders(206, rest.size.toLong())
                ex.responseBody.write(rest)
                ex.close()
            }
        }
        server.start()
        val f = File.createTempFile("direct", ".part").apply { deleteOnExit(); delete() }
        val states = mutableListOf<Net>()
        try {
            val url = "http://127.0.0.1:${server.address.port}/start"
            val result = directDownload(url, f, payload.size.toLong(), { true }, { _, net -> states += net }, retryDelayMs = 10L)
            assertEquals(DirectResult.Done, result)
            assertEquals("bytes=$half-", sawRange.get())
            assertTrue(Net.RETRYING in states)
            assertTrue(payload.contentEquals(f.readBytes()))
        } finally {
            server.stop(0)
            f.delete()
        }
    }

    @Test fun directDownloadReportsHttpErrorAndCancel() {
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/missing") { ex ->
            ex.sendResponseHeaders(404, -1)
            ex.close()
        }
        server.start()
        val f = File.createTempFile("direct-err", ".part").apply { deleteOnExit(); delete() }
        try {
            val url = "http://127.0.0.1:${server.address.port}/missing"
            assertEquals(DirectResult.Failed(404), directDownload(url, f, 100L, { true }, { _, _ -> }, retryDelayMs = 10L))
            assertEquals(DirectResult.Cancelled, directDownload(url, f, 100L, { false }, { _, _ -> }, retryDelayMs = 10L))
        } finally {
            server.stop(0)
            f.delete()
        }
    }
}
