package io.github.yyusufak.yurtnet.service

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Runs at most one body at a time. [replace] cancels the current one and starts the new one only after the old
 * has completely finished, including a non-cancellable section: a login in flight still holds its pending
 * marker, and a new run must not see that live marker as a stale one.
 */
class SingleRun(private val scope: CoroutineScope) {
    private var job: Job? = null

    val isActive: Boolean @Synchronized get() = job?.isActive == true

    /**
     * Starts [block] unless one is already running. A previous body that was cancelled but is still finishing
     * (not [Job.isActive] any more) is waited for first, so safety does not depend on callers using [replace].
     */
    @Synchronized
    fun startIfIdle(block: suspend () -> Unit) {
        val old = job
        if (old?.isActive == true) return
        job = scope.launch {
            old?.join()
            block()
        }
    }

    /** Cancels the running body without starting another. */
    @Synchronized
    fun cancel() {
        job?.cancel()
    }

    /** Cancels the running body (if any), waits for it to finish, then runs [block]. */
    @Synchronized
    fun replace(block: suspend () -> Unit) {
        val old = job
        old?.cancel()
        job = scope.launch {
            old?.join()
            block()
        }
    }
}
