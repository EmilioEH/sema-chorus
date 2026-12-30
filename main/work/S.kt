package com.emilioeh.semachorus.work
object SecretScrubber {
    private val tokenPattern = Regex("""\b(?:ghp|gho|ghu|ghs)_[A-Za-z0-9_]{20,}|\bgithub_pat_[A-Za-z0-9_]{20,}""")

    fun scrub(text: String, knownToken: String? = null): String {
        var out = text
        val t = knownToken?.trim().orEmpty()
        if (t.length >= 6) out = out.replace(t, "[redacted]")
        return tokenPattern.replace(out, "[redacted]")
    }
}
interface TokenStore {
    fun get(): String?
    fun set(token: String?)
    fun hasToken(): Boolean = !get().isNullOrBlank()
}
class MemoryTokenStore(private var value: String? = null) : TokenStore {
    override fun get(): String? = value?.takeIf { it.isNotBlank() }
    override fun set(token: String?) { value = token?.trim()?.takeIf { it.isNotEmpty() } }
}
