package trial

import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

private val pool = Executors.newCachedThreadPool { r -> Thread(r).apply { isDaemon = true } }

/** Runs one check, at most 5 seconds, and prints one line the harness reads. */
fun check(name: String, block: () -> Unit) {
    val error: String? = try {
        pool.submit(Callable { block() }).get(5, TimeUnit.SECONDS)
        null
    } catch (e: java.util.concurrent.ExecutionException) {
        val c = e.cause ?: e
        (c.message ?: c.toString()).lineSequence().first().take(300)
    } catch (e: java.util.concurrent.TimeoutException) {
        "took too long"
    }
    println(if (error == null) "@@OK|$name" else "@@FAIL|$name|$error")
}

fun <T> same(expected: T, actual: T, what: String = "value") {
    if (expected != actual) throw AssertionError("$what: expected <$expected> but got <$actual>")
}

fun yes(condition: Boolean, what: String) {
    if (!condition) throw AssertionError(what)
}
