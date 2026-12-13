package io.github.yyusufak.yurtnet.net

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * One per process: every sequence of portal requests (login, logout, state fetch, profile switch, later the
 * background service) runs inside it, so two of them can never overlap and e.g. send two logins at once.
 */
class PortalGate {
    private val mutex = Mutex()
    private val _busy = MutableStateFlow(false)

    /** True while some sequence holds the gate. */
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    /** Waits for the gate (user actions must not be dropped), then runs [block]. */
    suspend fun <T> withPortal(block: suspend () -> T): T = mutex.withLock { run(block) }

    /** For passive work: runs [block] only if the gate is free right now, otherwise returns null without waiting. */
    suspend fun <T : Any> tryWithPortal(block: suspend () -> T): T? {
        if (!mutex.tryLock()) return null
        try {
            return run(block)
        } finally {
            mutex.unlock()
        }
    }

    private suspend fun <T> run(block: suspend () -> T): T {
        _busy.value = true
        try {
            return block()
        } finally {
            _busy.value = false
        }
    }
}
