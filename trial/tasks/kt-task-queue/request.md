In package `queue`, `Task.kt` defines `Status` and `Task`. Add `class TaskQueue(private val maxRetries: Int = 2)` in a new file `TaskQueue.kt`:

- `fun enqueue(id: String, repo: String, priority: Int = 0): Boolean`
  - Adds a `PENDING` task (higher `priority` runs first; ties break by insertion order).
  - Returns `false` if a task with the same `id` already exists (any status).
- `fun claimNext(): Task?`
  - Finds the highest-priority `PENDING` task whose `repo` does **not** currently have a `RUNNING` task.
  - Marks it `RUNNING`, increments `attempts` by 1, and returns it (or `null` if nothing can run).
- `fun complete(id: String): Boolean` — only transitions `RUNNING` → `DONE`.
- `fun fail(id: String): Status?`
  - Only acts on `RUNNING` tasks (returns `null` otherwise).
  - If `attempts < maxRetries`, transitions back to `PENDING` (so it can be retried after later repos or same repo).
  - Otherwise transitions to `FAILED`. Returns the new `Status`.
- `fun cancel(id: String): Boolean` — transitions `PENDING` or `RUNNING` → `CANCELLED`. Returns `false` otherwise.
- `fun pendingCount(repo: String? = null): Int` — counts `PENDING` tasks (all repos or one `repo`).
- `fun get(id: String): Task?` — returns current task snapshot.
