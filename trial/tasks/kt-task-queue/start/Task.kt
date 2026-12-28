package queue

enum class Status { PENDING, RUNNING, DONE, FAILED, CANCELLED }

data class Task(
    val id: String,
    val repo: String,
    val priority: Int,
    val status: Status,
    val attempts: Int = 0,
)
