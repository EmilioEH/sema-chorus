package queue

class TaskQueue(private val maxRetries: Int = 2) {
    private data class Entry(var task: Task, val seq: Long)

    private val entries = linkedMapOf<String, Entry>()
    private var nextSeq = 0L

    fun enqueue(id: String, repo: String, priority: Int = 0): Boolean {
        if (id in entries) return false
        entries[id] = Entry(Task(id, repo, priority, Status.PENDING, 0), nextSeq++)
        return true
    }

    fun claimNext(): Task? {
        val busyRepos = entries.values
            .filter { it.task.status == Status.RUNNING }
            .map { it.task.repo }
            .toSet()
        val chosen = entries.values
            .filter { it.task.status == Status.PENDING && it.task.repo !in busyRepos }
            .sortedWith(compareByDescending<Entry> { it.task.priority }.thenBy { it.seq })
            .firstOrNull() ?: return null
        chosen.task = chosen.task.copy(status = Status.RUNNING, attempts = chosen.task.attempts + 1)
        return chosen.task
    }

    fun complete(id: String): Boolean {
        val e = entries[id] ?: return false
        if (e.task.status != Status.RUNNING) return false
        e.task = e.task.copy(status = Status.DONE)
        return true
    }

    fun fail(id: String): Status? {
        val e = entries[id] ?: return null
        if (e.task.status != Status.RUNNING) return null
        val next = if (e.task.attempts < maxRetries) Status.PENDING else Status.FAILED
        e.task = e.task.copy(status = next)
        return next
    }

    fun cancel(id: String): Boolean {
        val e = entries[id] ?: return false
        if (e.task.status != Status.PENDING && e.task.status != Status.RUNNING) return false
        e.task = e.task.copy(status = Status.CANCELLED)
        return true
    }

    fun pendingCount(repo: String? = null): Int =
        entries.values.count { it.task.status == Status.PENDING && (repo == null || it.task.repo == repo) }

    fun get(id: String): Task? = entries[id]?.task
}
