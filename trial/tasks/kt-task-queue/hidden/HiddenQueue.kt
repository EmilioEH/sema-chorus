package queue

import trial.check
import trial.same

fun main() {
    check("enqueue rejects duplicate ids") {
        val q = TaskQueue()
        same(true, q.enqueue("t1", "r1"))
        same(false, q.enqueue("t1", "r2", 10))
        same(1, q.pendingCount())
    }
    check("priority and fifo ordering") {
        val q = TaskQueue()
        q.enqueue("low", "r1", 1)
        q.enqueue("high1", "r2", 5)
        q.enqueue("high2", "r3", 5)
        same("high1", q.claimNext()?.id)
        same("high2", q.claimNext()?.id)
        same("low", q.claimNext()?.id)
    }
    check("same repo serialized") {
        val q = TaskQueue()
        q.enqueue("a1", "repoA", 10)
        q.enqueue("a2", "repoA", 9)
        q.enqueue("b1", "repoB", 1)
        same("a1", q.claimNext()?.id)
        same("b1", q.claimNext()?.id)
        same(null, q.claimNext())
    }
    check("complete frees repo for next task") {
        val q = TaskQueue()
        q.enqueue("a1", "repoA", 10)
        q.enqueue("a2", "repoA", 1)
        q.claimNext()
        same(true, q.complete("a1"))
        same("a2", q.claimNext()?.id)
    }
    check("complete only works on running") {
        val q = TaskQueue()
        q.enqueue("a1", "repoA")
        same(false, q.complete("a1"))
        q.claimNext()
        same(true, q.complete("a1"))
        same(false, q.complete("a1"))
        same(false, q.complete("missing"))
    }
    check("fail retries up to maxRetries") {
        val q = TaskQueue(maxRetries = 2)
        q.enqueue("a1", "repoA")
        same(1, q.claimNext()?.attempts)
        same(Status.PENDING, q.fail("a1"))
        same(2, q.claimNext()?.attempts)
        same(Status.FAILED, q.fail("a1"))
        same(null, q.claimNext())
    }
    check("fail ignores non-running") {
        val q = TaskQueue()
        q.enqueue("a1", "repoA")
        same(null, q.fail("a1"))
        same(null, q.fail("missing"))
    }
    check("retry does not lose original repo serialization") {
        val q = TaskQueue(maxRetries = 2)
        q.enqueue("a1", "repoA", 5)
        q.enqueue("a2", "repoA", 1)
        q.claimNext()
        same(Status.PENDING, q.fail("a1"))
        same("a1", q.claimNext()?.id)
    }
    check("cancel pending and running") {
        val q = TaskQueue()
        q.enqueue("p", "r1")
        q.enqueue("r", "r2")
        q.enqueue("r2next", "r2")
        q.claimNext() // p running
        q.claimNext() // r running
        same(true, q.cancel("p"))
        same(true, q.cancel("r"))
        same(Status.CANCELLED, q.get("p")?.status)
        same("r2next", q.claimNext()?.id)
    }
    check("cancel refuses done or failed or cancelled") {
        val q = TaskQueue(maxRetries = 1)
        q.enqueue("d", "r1")
        q.claimNext()
        q.complete("d")
        same(false, q.cancel("d"))
        q.enqueue("f", "r2")
        q.claimNext()
        q.fail("f")
        same(false, q.cancel("f"))
        same(false, q.cancel("missing"))
    }
    check("duplicate id stays rejected after done") {
        val q = TaskQueue()
        q.enqueue("x", "r1")
        q.claimNext()
        q.complete("x")
        same(false, q.enqueue("x", "r1"))
    }
    check("pendingCount filters by repo") {
        val q = TaskQueue()
        q.enqueue("a1", "repoA")
        q.enqueue("a2", "repoA")
        q.enqueue("b1", "repoB")
        q.claimNext()
        same(2, q.pendingCount())
        same(1, q.pendingCount("repoA"))
        same(1, q.pendingCount("repoB"))
        same(0, q.pendingCount("repoC"))
    }
}
