package io.github.yyusufak.yurtnet.service

/**
 * Process-wide knowledge of whether the reconnect service is alive or about to be, so a stop request never
 * starts it just to stop it (which would flash its notification). "Active" means: a start was requested or the
 * service instance exists, and it has not been destroyed since.
 */
class ServiceActivity {
    @Volatile
    private var active = false

    /** A start was handed to the system (the instance may not exist yet). */
    fun markStartRequested() {
        active = true
    }

    fun markCreated() {
        active = true
    }

    fun markDestroyed() {
        active = false
    }

    /** False when nothing runs and nothing is pending: the stop is then a no-op. */
    fun shouldSendStop(): Boolean = active
}
