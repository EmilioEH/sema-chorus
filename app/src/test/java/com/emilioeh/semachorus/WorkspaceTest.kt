package com.emilioeh.semachorus

import com.emilioeh.semachorus.work.Workspace
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class WorkspaceTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun writeReplaceDeleteAndUnifiedDiffTrackOriginals() {
        val ws = Workspace(tmp.newFolder("ws1"))
        val orig = File(ws.workDir, "src/App.kt").apply {
            parentFile?.mkdirs()
            writeText("fun greet() {\n    println(\"hi\")\n}\n")
        }
        ws.replace("src/App.kt", "\"hi\"", "\"hello\"")
        ws.write("src/New.kt", "val x = 1\n")
        ws.write("src/Temp.kt", "val t = 2\n")
        ws.delete("src/Temp.kt")

        val changes = ws.changes().associate { it.path to it.content }
        assertEquals(setOf("src/App.kt", "src/New.kt"), changes.keys)
        assertTrue(changes.getValue("src/App.kt")!!.contains("hello"))
        assertEquals("fun greet() {\n    println(\"hi\")\n}\n", File(ws.baseDir, "src/App.kt").readText())
        assertEquals("fun greet() {\n    println(\"hello\")\n}\n", orig.readText())

        val diff = ws.unifiedDiff()
        assertTrue(diff.contains("--- a/src/App.kt"))
        assertTrue(diff.contains("-\t".replace("\t", "    ") + "println(\"hi\")") || diff.contains("-    println(\"hi\")"))
        assertTrue(diff.contains("+    println(\"hello\")"))
        assertTrue(diff.contains("+++ b/src/New.kt"))
    }

    @Test fun blocksProtectedPathsAndEnforcesOwnership() {
        val ws = Workspace(tmp.newFolder("ws2"))
        val blocked = listOf(
            ".github/workflows/ci.yml",
            "gradlew",
            "gradle/wrapper/gradle-wrapper.properties",
            "app/release.keystore",
            "secret.jks",
            "cert.p12",
            "local.properties",
            "../outside.txt",
            ".git/config",
        )
        for (p in blocked) {
            assertTrue("expected blocked: $p", Workspace.isBlocked(p))
            assertThrows(IllegalArgumentException::class.java) { ws.write(p, "nope") }
        }
        assertThrows(IllegalArgumentException::class.java) {
            ws.write("src/Other.kt", "val a = 1", allowedPaths = setOf("src/Allowed.kt"))
        }
        ws.write("src/Allowed.kt", "val a = 1\n", allowedPaths = setOf("src/Allowed.kt"))
        assertEquals(listOf("src/Allowed.kt"), ws.list())
        assertEquals(listOf("src/Allowed.kt:1: val a = 1"), ws.search("val a"))
        assertEquals("1: val a = 1", ws.read("src/Allowed.kt", 1, 10))
    }

    @Test fun replaceRequiresSingleUniqueMatch() {
        val ws = Workspace(tmp.newFolder("ws3"))
        ws.write("a.kt", "val x = 1\nval x = 1\n")
        assertThrows(IllegalArgumentException::class.java) { ws.replace("a.kt", "val x = 1", "val y = 2") }
        assertThrows(IllegalArgumentException::class.java) { ws.replace("a.kt", "missing", "val y = 2") }
    }

    @Test fun staticSyntaxCheckAndWebRootDetectionWork() {
        val ws = Workspace(tmp.newFolder("ws4"))
        ws.initWebStarter("Timer")
        assertTrue(ws.staticSyntaxCheck().isEmpty())
        assertEquals(ws.workDir.canonicalFile, ws.webRoot()?.canonicalFile)

        ws.write("bad.json", "{ broken ")
        ws.write("bad.kt", "fun f() { println(1)")
        ws.write("bad.xml", "<root><open></root>")
        ws.write("page.html", "<script src=\"missing.js\"></script>")
        val issues = ws.staticSyntaxCheck()
        assertTrue(issues.any { it.startsWith("bad.json:") })
        assertTrue(issues.any { it.startsWith("bad.kt:") })
        assertTrue(issues.any { it.startsWith("bad.xml:") })
        assertTrue(issues.any { it.contains("missing.js") })

        val wsWrangler = Workspace(tmp.newFolder("ws5"))
        wsWrangler.write("wrangler.jsonc", "{\n  // static dir\n  \"assets\": { \"directory\": \"./dist\" }\n}\n")
        wsWrangler.write("dist/index.html", "<h1>Hi</h1>")
        assertEquals(File(wsWrangler.workDir, "dist").canonicalFile, wsWrangler.webRoot()?.canonicalFile)
    }

    @Test fun `right code isn't called broken`() {
        fun ok(js: String, ext: String = "js") = assertNull(js, Workspace.checkBalancedBrackets(js, ext))
        // The freezer list of December 30: written right three times, sent back three times.
        ok("function escapeHtml(str) {\n  return str.replace(/[&<>\"']/g, m => ({ '&': '&amp;', '\"': '&quot;', \"'\": '&#39;' })[m]);\n}")
        ok("x.innerHTML = `<ul>${'$'}{items.map(i => `<li class=\"${'$'}{i.done ? 'x' : ''}\">${'$'}{i.name}</li>`).join('')}</ul>`;")
        ok("const a = b / 2, c = (d + e) / f; const u = 'http://x'; // it's {"); ok("if (/^\\d{1,2}\\/[(]$/.test(v)) { go() }"); ok("return /[)]/.test(s) ? 1 / 2 : 0")
        ok("/* don't { */ a { background: url(http://x.y/z.png); font: 12px/1.5 'A' }", "css")
        for (bad in listOf("function f() { if (a) { b() }", "f(1, [2, 3)", "`${'$'}{a`", "a.map(x => ({ n: x }));}")) assertNotNull(bad, Workspace.checkBalancedBrackets(bad))
    }

    @Test fun cleanRemovesWorkspaceFolder() {
        val dir = tmp.newFolder("ws6")
        val ws = Workspace(dir)
        ws.write("a.txt", "hello")
        assertTrue(dir.exists())
        ws.clean()
        assertFalse(dir.exists())
    }
}
