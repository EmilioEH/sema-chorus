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

    private fun miniServer(handler: (String, Map<String, String>, java.io.OutputStream) -> Unit): java.net.ServerSocket {
        val server = java.net.ServerSocket(0, 16, java.net.InetAddress.getByName("127.0.0.1"))
        kotlin.concurrent.thread(isDaemon = true) {
            while (!server.isClosed) {
                val sock = try { server.accept() } catch (_: java.io.IOException) { break }
                try {
                    sock.soTimeout = 5_000
                    sock.use { s ->
                        val reader = java.io.BufferedReader(java.io.InputStreamReader(s.getInputStream(), Charsets.US_ASCII))
                        val firstLine = reader.readLine() ?: return@use
                        val path = firstLine.split(' ').getOrNull(1) ?: return@use
                        val headers = mutableMapOf<String, String>()
                        while (true) {
                            val line = reader.readLine()
                            if (line.isNullOrEmpty()) break
                            val colon = line.indexOf(':')
                            if (colon > 0) headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
                        }
                        handler(path, headers, s.getOutputStream())
                    }
                } catch (_: java.io.IOException) {
                    // Expected when simulating a dropped connection mid-transfer.
                }
            }
        }
        return server
    }

    @Test fun directDownloadFollowsRedirectsAndResumesAfterDrop() {
        val payload = ByteArray(131_072) { (it * 31 + 7).toByte() }
        val half = payload.size / 2
        val requests = java.util.concurrent.atomic.AtomicInteger(0)
        val sawRange = java.util.concurrent.atomic.AtomicReference<String?>(null)
        val server = miniServer { path, headers, out ->
            if (path == "/start") {
                out.write("HTTP/1.1 302 Found\r\nLocation: /file\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII))
                out.flush()
            } else if (path == "/file") {
                val n = requests.incrementAndGet()
                if (n == 1) {
                    out.write("HTTP/1.1 200 OK\r\nContent-Length: ${payload.size}\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII))
                    out.write(payload, 0, half)
                    out.flush()
                } else {
                    sawRange.set(headers["range"])
                    val rest = payload.copyOfRange(half, payload.size)
                    out.write("HTTP/1.1 206 Partial Content\r\nContent-Range: bytes $half-${payload.size - 1}/${payload.size}\r\nContent-Length: ${rest.size}\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII))
                    out.write(rest)
                    out.flush()
                }
            }
        }
        val f = File.createTempFile("direct", ".part").apply { deleteOnExit(); delete() }
        val states = mutableListOf<Net>()
        try {
            val url = "http://127.0.0.1:${server.localPort}/start"
            val result = directDownload(url, f, payload.size.toLong(), { true }, { _, net -> states += net }, retryDelayMs = 10L)
            assertEquals(DirectResult.Done, result)
            assertEquals("bytes=$half-", sawRange.get())
            assertTrue(Net.RETRYING in states)
            assertTrue(payload.contentEquals(f.readBytes()))
        } finally {
            server.close()
            f.delete()
        }
    }

    @Test fun directDownloadReportsHttpErrorAndCancel() {
        val server = miniServer { _, _, out ->
            out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII))
            out.flush()
        }
        val f = File.createTempFile("direct-err", ".part").apply { deleteOnExit(); delete() }
        try {
            val url = "http://127.0.0.1:${server.localPort}/missing"
            assertEquals(DirectResult.Failed(404), directDownload(url, f, 100L, { true }, { _, _ -> }, retryDelayMs = 10L))
            assertEquals(DirectResult.Cancelled, directDownload(url, f, 100L, { false }, { _, _ -> }, retryDelayMs = 10L))
        } finally {
            server.close()
            f.delete()
        }
    }
}
