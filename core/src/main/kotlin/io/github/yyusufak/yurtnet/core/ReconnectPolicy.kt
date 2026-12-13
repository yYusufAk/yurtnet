package io.github.yyusufak.yurtnet.core

/** What the periodic connectivity check found. */
sealed interface Probe {
    /** Internet reachable (generate_204 answered 204), nothing to do. */
    data object Online : Probe

    /**
     * Not captive and nothing to log in for, but internet access was NOT proven: generate_204 failed and the portal
     * page said logged in / was not understood / was unreachable. Acts like [Online] for every decision, yet its
     * timing is not a latency and counts as a failed sample in the quality history.
     */
    data object OnlineUnverified : Probe

    /** On GSBWIFI but the captive portal intercepts traffic: login needed. */
    data object CaptivePortal : Probe

    /** Not on Wi-Fi at all / not on the GSB network. */
    data object NoWifi : Probe
}

/** What the service must do now. */
sealed interface Action {
    /** Do nothing this round. */
    data object Wait : Action

    /** Attempt a login now, then pass its result as `lastResult` of the next [ReconnectPolicy.next] call. */
    data object Login : Action

    /** Stop auto-reconnect entirely (service should shut down / notify the user). */
    data class Stop(val reason: StopReason) : Action
}

enum class StopReason {
    /** Device left the GSB network ([Probe.NoWifi]). */
    LEFT_GSB,

    /** Portal said the TC/password is wrong. Retrying could lock the account, so we never retry. */
    WRONG_CREDENTIALS,

    /**
     * Portal refused the login and it was not recognised as a wrong password ([LoginResult.Rejected], e.g. a reworded
     * error or a locked account). Treated like [WRONG_CREDENTIALS]: automatic logins stop, only the user may retry.
     */
    LOGIN_REFUSED,

    /** User turned auto-reconnect off. Never produced by [ReconnectPolicy]; the service uses it itself. */
    USER_DISABLED,
}

/**
 * Pure reconnect decision logic. No clocks, threads or I/O: time is injected through `nowMs`.
 *
 * Service contract, call once per check (about every 30 s):
 * ```
 * var last: LoginResult? = null
 * loop {
 *     when (val a = policy.next(probe(), last, clock())) {
 *         Login -> last = portal.login(...)      // must be reported on the very next call
 *         Wait -> last = null
 *         is Stop -> stop(a.reason)
 *     }
 * }
 * ```
 * - Returning [Action.Login] is what records an attempt (its time is the `nowMs` of that call).
 *   The caller must then perform exactly one login and pass its outcome as `lastResult` in the
 *   next call; pass `null` for every other call. A `lastResult` is consumed once: it is ignored
 *   when no attempt is pending or when it was already reported, so replays cannot double count.
 * - [LoginResult.Success] clears the failure counter. [LoginResult.WrongCredentials] latches
 *   [Action.Stop] with [StopReason.WRONG_CREDENTIALS] for all later calls until [reset].
 *   [LoginResult.Rejected] (a refusal that is not recognised as a wrong password; `?error=true` is a credential-side
 *   refusal, so retrying could feed a lockout) latches [Action.Stop] with [StopReason.LOGIN_REFUSED] the same way.
 *   [LoginResult.Error] and [LoginResult.DeviceLimit] (account open on another device; never a lock) are transient
 *   failures and back off alike (the service additionally gives up on repeated device limits, see ReconnectLoop).
 * - Rate limiting: after an attempt the next [Action.Login] is not returned before
 *   [minLoginIntervalMs] has passed. Once [maxFailures] consecutive failures have happened the
 *   wait doubles with every further failure (min interval, x2, x4, ...), capped at 600 s.
 *   With the defaults: 3rd failure 60 s, then 120 s, 240 s, 480 s, 600 s, 600 s...
 * - [Probe.Online] means we are connected: it clears the failure counter and returns [Action.Wait].
 *   [Probe.NoWifi] returns [Action.Stop] with [StopReason.LEFT_GSB] (does not touch the
 *   wrong-credentials latch; that one takes priority while latched).
 * - Call [reset] when the user changes credentials or re-enables auto-reconnect.
 *
 * Not safe for concurrent use of one logical loop, but individual calls are synchronized.
 */
class ReconnectPolicy(
    val minLoginIntervalMs: Long = 60_000,
    val maxFailures: Int = 3,
) {
    private var lastAttemptAtMs: Long? = null
    private var attemptPending = false
    private var consecutiveFailures = 0
    private var wrongCredentials = false
    private var refused = false

    @Synchronized
    fun next(probe: Probe, lastResult: LoginResult?, nowMs: Long): Action {
        if (lastResult != null && attemptPending) {
            attemptPending = false
            when (lastResult) {
                LoginResult.Success -> consecutiveFailures = 0
                is LoginResult.WrongCredentials -> wrongCredentials = true
                is LoginResult.Rejected -> refused = true
                is LoginResult.DeviceLimit, is LoginResult.Error -> consecutiveFailures++
            }
        }
        if (wrongCredentials) return Action.Stop(StopReason.WRONG_CREDENTIALS)
        if (refused) return Action.Stop(StopReason.LOGIN_REFUSED)
        return when (probe) {
            Probe.NoWifi -> Action.Stop(StopReason.LEFT_GSB)
            Probe.Online, Probe.OnlineUnverified -> {
                consecutiveFailures = 0
                Action.Wait
            }
            Probe.CaptivePortal -> {
                val last = lastAttemptAtMs
                if (last != null && nowMs - last < requiredWaitMs()) {
                    Action.Wait
                } else {
                    lastAttemptAtMs = nowMs
                    attemptPending = true
                    Action.Login
                }
            }
        }
    }

    /**
     * Continues what an earlier run (another process, see AutoAttempt in the app) learned: the time of its last
     * automatic login (same clock as the `nowMs` of later calls) and how many in a row failed. Clears any
     * pending attempt and the wrong-credentials / refusal latches (the app blocks such a profile itself).
     */
    @Synchronized
    fun restore(lastAttemptAtMs: Long?, consecutiveFailures: Int) {
        this.lastAttemptAtMs = lastAttemptAtMs
        attemptPending = false
        this.consecutiveFailures = consecutiveFailures.coerceAtLeast(0)
        wrongCredentials = false
        refused = false
    }

    /** Forget every attempt, failure and the wrong-credentials / refusal latches. */
    @Synchronized
    fun reset() {
        lastAttemptAtMs = null
        attemptPending = false
        consecutiveFailures = 0
        wrongCredentials = false
        refused = false
    }

    private fun requiredWaitMs(): Long {
        if (consecutiveFailures < maxFailures) return minLoginIntervalMs
        val doublings = (consecutiveFailures - maxFailures).coerceAtMost(30)
        val wait = minLoginIntervalMs * (1L shl doublings)
        return if (wait < 0) MAX_BACKOFF_MS else minOf(wait, maxOf(MAX_BACKOFF_MS, minLoginIntervalMs))
    }

    private companion object {
        const val MAX_BACKOFF_MS = 600_000L
    }
}
