package io.github.yyusufak.yurtnet.core

/**
 * Remembers when this phone last ended its portal session. The portal answers "logged out" at once but goes on
 * closing the session for a moment, and a login accepted meanwhile is closed along with it: the login looks
 * successful and the next page is the login page again. Share one instance between all [PortalClient]s.
 */
class LogoutClock(private val nowMs: () -> Long = { System.nanoTime() / 1_000_000 }) {

    @Volatile
    private var endedAt: Long? = null

    fun markEnded() {
        endedAt = nowMs()
    }

    /** How long a login still has to wait; 0 when it may be sent now. */
    fun waitMs(): Long = endedAt?.let { (it + SETTLE_MS - nowMs()).coerceIn(0, SETTLE_MS) } ?: 0

    companion object {
        const val SETTLE_MS = 2_000L
    }
}
