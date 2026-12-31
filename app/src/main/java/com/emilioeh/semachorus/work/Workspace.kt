package com.emilioeh.semachorus.work

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.ByteArrayInputStream
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

@Serializable
private data class WorkspaceMeta(
    val created: Set<String> = emptySet(),
    val modified: Set<String> = emptySet(),
    val deleted: Set<String> = emptySet(),
)

/**
 * Per-job local file workspace with copy-on-write originals in base/, hard-blocked paths,
 * lookup/edit helpers, diff generation, static syntax checks, and local web preview detection.
 */
class Workspace(private val rootDir: File) {
    val workDir = File(rootDir, "work")
    val baseDir = File(rootDir, "base")
    private val metaFile = File(rootDir, "meta.json")
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = false }

    init {
        workDir.mkdirs()
        baseDir.mkdirs()
    }

    private fun loadMeta(): WorkspaceMeta =
        metaFile.takeIf { it.exists() }?.let { runCatching { json.decodeFromString<WorkspaceMeta>(it.readText()) }.getOrNull() }
            ?: WorkspaceMeta()

    private fun saveMeta(meta: WorkspaceMeta) {
        rootDir.mkdirs()
        metaFile.writeText(json.encodeToString(WorkspaceMeta.serializer(), meta))
    }

    fun list(path: String = "", limit: Int = 120): List<String> {
        val dir = if (path.isBlank()) workDir else resolveSafe(path)
        if (!dir.exists()) return emptyList()
        val rootPath = workDir.canonicalFile.path
        return dir.walkTopDown()
            .filter { it.isFile && !it.path.contains("${File.separator}.git${File.separator}") }
            .map { it.canonicalFile.path.removePrefix(rootPath + File.separator).replace(File.separatorChar, '/') }
            .sorted()
            .take(limit)
            .toList()
    }

    fun search(query: String, path: String = "", limit: Int = 50): List<String> {
        if (query.isBlank()) return emptyList()
        val dir = if (path.isBlank()) workDir else resolveSafe(path)
        if (!dir.exists()) return emptyList()
        val rootPath = workDir.canonicalFile.path
        val q = query.lowercase()
        val hits = mutableListOf<String>()
        for (file in dir.walkTopDown()) {
            if (hits.size >= limit) break
            if (!file.isFile || file.length() > 512_000L) continue
            val rel = file.canonicalFile.path.removePrefix(rootPath + File.separator).replace(File.separatorChar, '/')
            if (rel.startsWith(".git/") || isBinaryExt(rel)) continue
            val lines = runCatching { file.readLines() }.getOrNull() ?: continue
            for ((idx, line) in lines.withIndex()) {
                if (q in line.lowercase()) {
                    hits += "$rel:${idx + 1}: ${line.trim().take(160)}"
                    if (hits.size >= limit) break
                }
            }
        }
        return hits
    }

    fun read(path: String, startLine: Int = 1, endLine: Int = 200): String {
        val file = resolveSafe(path)
        if (!file.isFile) throw IllegalArgumentException("File not found: $path")
        val lines = file.readLines()
        val start = startLine.coerceAtLeast(1)
        val end = endLine.coerceAtMost(lines.size).coerceAtLeast(start - 1)
        if (start > lines.size) return ""
        return (start..end).joinToString("\n") { "$it: ${lines[it - 1]}" }
    }

    fun write(path: String, content: String, allowedPaths: Set<String>? = null) {
        val rel = checkWritable(path, allowedPaths)
        val target = File(workDir, rel)
        val meta = loadMeta()
        val existed = target.exists()
        if (existed && rel !in meta.created && rel !in meta.modified) backupBase(rel, target)
        target.parentFile?.mkdirs()
        target.writeText(content, Charsets.UTF_8)
        saveMeta(
            when {
                rel in meta.deleted -> meta.copy(deleted = meta.deleted - rel, modified = meta.modified + rel)
                existed || rel !in meta.created && File(baseDir, rel).exists() -> meta.copy(modified = meta.modified + rel)
                else -> meta.copy(created = meta.created + rel)
            },
        )
    }

    fun replace(path: String, oldText: String, newText: String, allowedPaths: Set<String>? = null) {
        val rel = checkWritable(path, allowedPaths)
        val target = File(workDir, rel)
        if (!target.isFile) throw IllegalArgumentException("File not found: $rel")
        require(oldText.isNotEmpty()) { "oldText must not be empty" }
        val current = target.readText(Charsets.UTF_8)
        var count = 0
        var from = 0
        while (true) {
            val hit = current.indexOf(oldText, from)
            if (hit < 0) break
            count++
            if (count > 1) break
            from = hit + oldText.length
        }
        if (count == 0) loosely(current, oldText, newText)?.let { write(rel, it, allowedPaths); return }
        require(count == 1) { "Expected exactly 1 match in $rel, found $count" }
        write(rel, current.replace(oldText, newText), allowedPaths)
    }

    /** The right lines with other spaces in front still count, when they stand in the file only once. */
    private fun loosely(text: String, old: String, new: String): String? {
        fun flat(s: String) = s.trim().replace(Regex("\\s+"), " ")
        val want = old.trim('\n').lines().map(::flat); if (want.all { it.isEmpty() }) return null
        val lines = text.lines()
        val at = (0..lines.size - want.size).filter { i -> want.indices.all { flat(lines[i + it]) == want[it] } }.singleOrNull() ?: return null
        return (lines.take(at) + new.trim('\n').lines() + lines.drop(at + want.size)).joinToString("\n")
    }

    fun delete(path: String, allowedPaths: Set<String>? = null) {
        val rel = checkWritable(path, allowedPaths)
        val target = File(workDir, rel)
        if (!target.exists()) return
        val meta = loadMeta()
        if (rel !in meta.created && !File(baseDir, rel).exists()) backupBase(rel, target)
        target.delete()
        saveMeta(
            if (rel in meta.created) meta.copy(created = meta.created - rel)
            else meta.copy(modified = meta.modified - rel, deleted = meta.deleted + rel),
        )
    }

    fun changes(): List<FileChange> {
        val meta = loadMeta()
        val out = mutableListOf<FileChange>()
        for (rel in (meta.created + meta.modified).sorted()) {
            val f = File(workDir, rel)
            if (f.isFile) out += FileChange(rel, f.readText(Charsets.UTF_8))
        }
        for (rel in meta.deleted.sorted()) {
            out += FileChange(rel, null)
        }
        return out
    }

    fun unifiedDiff(maxChars: Int = 40_000): String {
        val meta = loadMeta()
        val all = (meta.created + meta.modified + meta.deleted).sorted()
        val sb = StringBuilder()
        for (rel in all) {
            if (sb.length >= maxChars) break
            val oldLines = when {
                rel in meta.created -> emptyList()
                File(baseDir, rel).isFile -> File(baseDir, rel).readLines()
                else -> emptyList()
            }
            val newLines = when {
                rel in meta.deleted -> emptyList()
                File(workDir, rel).isFile -> File(workDir, rel).readLines()
                else -> emptyList()
            }
            sb.appendLine("--- a/$rel")
            sb.appendLine("+++ b/$rel")
            when {
                rel in meta.created -> {
                    sb.appendLine("@@ -0,0 +1,${newLines.size} @@")
                    newLines.forEach { sb.appendLine("+$it") }
                }
                rel in meta.deleted -> {
                    sb.appendLine("@@ -1,${oldLines.size} +0,0 @@")
                    oldLines.forEach { sb.appendLine("-$it") }
                }
                else -> {
                    var start = 0
                    while (start < oldLines.size && start < newLines.size && oldLines[start] == newLines[start]) start++
                    var oldEnd = oldLines.size
                    var newEnd = newLines.size
                    while (oldEnd > start && newEnd > start && oldLines[oldEnd - 1] == newLines[newEnd - 1]) {
                        oldEnd--; newEnd--
                    }
                    val ctxStart = (start - 2).coerceAtLeast(0)
                    val ctxOldEnd = (oldEnd + 2).coerceAtMost(oldLines.size)
                    val ctxNewEnd = (newEnd + 2).coerceAtMost(newLines.size)
                    sb.appendLine("@@ -${ctxStart + 1},${ctxOldEnd - ctxStart} +${ctxStart + 1},${ctxNewEnd - ctxStart} @@")
                    for (i in ctxStart until start) sb.appendLine(" ${oldLines[i]}")
                    for (i in start until oldEnd) sb.appendLine("-${oldLines[i]}")
                    for (i in start until newEnd) sb.appendLine("+${newLines[i]}")
                    for (i in oldEnd until ctxOldEnd) sb.appendLine(" ${oldLines[i]}")
                }
            }
        }
        return sb.toString().take(maxChars)
    }

    /** Deterministic on-device checks run before pushing or previewing changes. */
    fun staticSyntaxCheck(): List<String> {
        val problems = mutableListOf<String>()
        val meta = loadMeta()
        val touched = (meta.created + meta.modified).sorted()
        for (rel in touched) {
            val file = File(workDir, rel)
            if (!file.isFile) continue
            val text = file.readText(Charsets.UTF_8)
            val ext = file.extension.lowercase()
            when (ext) {
                "json" -> runCatching { json.parseToJsonElement(text) }
                    .onFailure { problems += "$rel: invalid JSON (${it.message?.lineSequence()?.firstOrNull()})" }
                "xml" -> runCatching {
                    val factory = DocumentBuilderFactory.newInstance().apply {
                        setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
                    }
                    factory.newDocumentBuilder().parse(ByteArrayInputStream(text.toByteArray(Charsets.UTF_8)))
                }.onFailure { problems += "$rel: invalid XML (${it.message?.lineSequence()?.firstOrNull()})" }
                "kt", "java", "js", "mjs", "ts", "css" -> checkBalancedBrackets(text, ext)?.let { problems += "$rel: $it" }
                "html", "htm" -> checkHtmlLocalAssets(rel, text, file.parentFile ?: workDir).forEach { problems += it }
            }
        }
        return problems
    }

    /** Seeds a minimal blank web app workspace for "+ New App" flows. */
    fun initWebStarter(title: String) {
        val safeTitle = title.replace("<", "&lt;").replace(">", "&gt;")
        write(
            "index.html",
            """
            <!doctype html>
            <html lang="en">
            <head>
              <meta charset="utf-8" />
              <meta name="viewport" content="width=device-width,initial-scale=1" />
              <title>$safeTitle</title>
              <link rel="stylesheet" href="${Kit.LOOK}" />
              <link rel="stylesheet" href="style.css" />
            </head>
            <body>
              <main id="app"><h1>$safeTitle</h1></main>
              <script src="${Kit.FILE}"></script>
              <script src="app.js"></script>
            </body>
            </html>
            """.trimIndent() + "\n",
        )
        write("style.css", "/* What only this app needs. */\n"); write(Kit.LOOK, Kit.CSS)
        write("app.js", "console.log('ready');\n"); write(Kit.FILE, Kit.JS)
        settled()
    }

    /** Starts from files that are fine as they are, so only what is done from here on counts as a change. */
    fun startFrom(files: File) {
        workDir.deleteRecursively(); baseDir.deleteRecursively()
        files.copyRecursively(workDir, overwrite = true)
        settled()
    }

    /** Everything up to here is where the work starts, not a change. */
    fun settled() {
        baseDir.deleteRecursively()
        workDir.mkdirs(); baseDir.mkdirs()
        metaFile.delete()
    }

    /** Throws the files away, to get them again. */
    fun empty() { workDir.deleteRecursively(); settled() }

    /** Detects a static web app root (work/, work/public/, or wrangler.jsonc assets.directory). */
    fun webRoot(): File? {
        if (File(workDir, "index.html").isFile) return workDir
        val wrangler = File(workDir, "wrangler.jsonc").takeIf { it.isFile } ?: File(workDir, "wrangler.json").takeIf { it.isFile }
        if (wrangler != null) {
            val cleaned = wrangler.readText().replace(Regex("""//.*$""", RegexOption.MULTILINE), "")
            runCatching {
                val dir = json.parseToJsonElement(cleaned).jsonObject["assets"]?.jsonObject?.get("directory")?.jsonPrimitive?.content
                if (!dir.isNullOrBlank()) {
                    val candidate = File(workDir, dir.removePrefix("./")).canonicalFile
                    if (candidate.path.startsWith(workDir.canonicalFile.path) && File(candidate, "index.html").isFile) return candidate
                }
            }
        }
        val pub = File(workDir, "public")
        if (File(pub, "index.html").isFile) return pub
        return null
    }

    fun clean() {
        rootDir.deleteRecursively()
    }

    private fun backupBase(rel: String, source: File) {
        val copy = File(baseDir, rel)
        copy.parentFile?.mkdirs()
        source.copyTo(copy, overwrite = true)
    }

    private fun checkWritable(path: String, allowedPaths: Set<String>?): String {
        val rel = normalize(path)
        require(!isBlocked(rel)) { "Blocked path: $rel" }
        if (allowedPaths != null) {
            val normAllowed = allowedPaths.map(::normalize).toSet()
            require(rel in normAllowed) { "Path outside milestone ownership: $rel" }
        }
        return rel
    }

    private fun resolveSafe(path: String): File {
        val rel = normalize(path)
        val file = File(workDir, rel).canonicalFile
        val root = workDir.canonicalFile
        require(file.path == root.path || file.path.startsWith(root.path + File.separator)) {
            "Path escapes workspace: $path"
        }
        return file
    }

    companion object {
        private val binaryExts = setOf("png", "jpg", "jpeg", "webp", "gif", "ico", "mp3", "wav", "ogg", "ttf", "otf", "woff", "woff2", "so", "jar", "zip", "apk", "gguf", "pdf")

        fun normalize(path: String): String {
            val clean = path.replace('\\', '/').trim().removePrefix("./").trimStart('/')
            require(clean.isNotEmpty() && clean.split('/').none { it == ".." || it == "." || it.isEmpty() }) {
                "Invalid path: $path"
            }
            return clean
        }

        fun isBlocked(path: String): Boolean {
            val rel = runCatching { normalize(path) }.getOrElse { return true }
            val lower = rel.lowercase()
            return lower == ".git" || lower.startsWith(".git/") ||
                lower.startsWith(".github/workflows/") ||
                lower == "gradlew" || lower == "gradlew.bat" ||
                lower.startsWith("gradle/wrapper/") ||
                lower == "local.properties" ||
                lower.endsWith(".keystore") || lower.endsWith(".jks") || lower.endsWith(".p12")
        }

        private fun isBinaryExt(rel: String): Boolean = rel.substringAfterLast('.', "").lowercase() in binaryExts

        /**
         * Counts brackets, and steps over what only looks like one: comments, text, patterns like /[&<>"']/g and text with
         * code in it. That pattern is in nearly every small app, and the quote in it once made a right freezer list "unclosed", three times.
         */
        internal fun checkBalancedBrackets(text: String, ext: String = "js"): String? {
            val css = ext == "css"; val script = ext in setOf("js", "mjs", "ts")
            val stack = ArrayDeque<Char>() // '`' stands for the ${ of a text with code in it
            var i = 0
            fun template() { // from after the ` or the } to the closing ` or the next ${
                while (i < text.length) {
                    if (text[i] == '\\') { i += 2; continue }
                    if (text[i] == '`') { i++; return }
                    if (text[i] == '$' && text.getOrNull(i + 1) == '{') { i += 2; stack.addLast('`'); return }
                    i++
                }
            }
            /** The end of a pattern that starts here, or null when this is only a division. */
            fun pattern(): Int? {
                var b = i - 1; while (b >= 0 && text[b].isWhitespace()) b--
                if (b >= 0 && (text[b].isLetterOrDigit() || text[b] in "_$)]}\"'`") && !Regex("\\b(return|typeof|case|in|of|delete|void|throw|new|else|do)$").containsMatchIn(text.substring(maxOf(0, b - 7), b + 1))) return null
                var k = i + 1; var inside = false
                while (k < text.length && text[k] != '\n') {
                    when { text[k] == '\\' -> k++; text[k] == '[' -> inside = true; text[k] == ']' -> inside = false; text[k] == '/' && !inside -> return k + 1 }
                    k++
                }
                return null
            }
            while (i < text.length) {
                val c = text[i]; val next = text.getOrNull(i + 1)
                if (c == '/' && next == '/' && !css) { while (i < text.length && text[i] != '\n') i++; continue }
                if (c == '/' && next == '*') { i = text.indexOf("*/", i + 2).let { if (it < 0) text.length else it + 2 }; continue }
                if (c == '/' && script) pattern()?.let { i = it; continue }
                if (c == '`' && script) { i++; template(); continue }
                if (c == '"' || c == '\'' || c == '`') {
                    i++
                    while (i < text.length && text[i] != c && (c == '`' || text[i] != '\n')) i += if (text[i] == '\\') 2 else 1
                    i++; continue
                }
                when (c) {
                    '{', '(', '[' -> stack.addLast(c)
                    '}', ')', ']' -> {
                        if (c == '}' && stack.lastOrNull() == '`') { stack.removeLast(); i++; template(); continue }
                        val expected = when (c) { '}' -> '{'; ')' -> '('; else -> '[' }
                        if (stack.isEmpty() || stack.removeLast() != expected) return "unmatched '$c'"
                    }
                }
                i++
            }
            return stack.lastOrNull()?.let { if (it == '`') "unclosed '\${'" else "unclosed '$it'" }
        }

        private val assetRef = Regex("""<(?:script|link)\b[^>]*?\b(?:src|href)\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)

        private fun checkHtmlLocalAssets(rel: String, html: String, parent: File): List<String> {
            val issues = mutableListOf<String>()
            val root = parent.canonicalFile
            for (m in assetRef.findAll(html)) {
                val ref = m.groupValues[1].trim()
                if (ref.isEmpty() || ref.startsWith("http://") || ref.startsWith("https://") || ref.startsWith("//") || ref.startsWith("data:") || ref.startsWith("#")) continue
                val cleanRef = ref.substringBefore('?').substringBefore('#')
                val target = File(root, cleanRef).canonicalFile
                if (!target.exists()) issues += "$rel: missing local asset '$cleanRef'"
            }
            return issues
        }
    }
}
