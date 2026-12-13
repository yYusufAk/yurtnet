package io.github.yyusufak.yurtnet.service

import io.github.yyusufak.yurtnet.core.Action
import io.github.yyusufak.yurtnet.core.LoginResult
import io.github.yyusufak.yurtnet.core.Probe
import io.github.yyusufak.yurtnet.core.ReconnectPolicy
import io.github.yyusufak.yurtnet.core.StopReason
import io.github.yyusufak.yurtnet.data.Profile
import java.io.IOException
import kotlinx.coroutines.CancellationException

/** One connectivity probe as the quality history (Task 15) will want it. [latencyMs] is null when it did not succeed. */
data class ProbeSample(val atMs: Long, val latencyMs: Long?)

/** What the notification says. */
sealed interface ServiceStatus {
    data object Checking : ServiceStatus
    data class Connected(val latencyMs: Long?) : ServiceStatus
    data object LoggingIn : ServiceStatus
    data object RetryLater : ServiceStatus

    /** The account is open on another device and the budget of automatic tries is used up: probing only, no login. */
    data object DeviceLimitHeld : ServiceStatus
    data object NotOnGsb : ServiceStatus
}

/** Why the loop ended; the service decides what to tell the user. */
enum class LoopStop {
    /** The device left the GSB Wi-Fi. */
    LEFT_GSB,

    /** The selected profile's password is wrong (just now or earlier). Never retried. */
    WRONG_CREDENTIALS,

    /** The portal refused the login and it is not a recognised wrong password: not retried automatically either. */
    LOGIN_REFUSED,

    /** Session dropped but there is no profile to log in with. */
    NO_PROFILE,

    /** The user disconnected on purpose. */
    USER_PAUSED,

    /** Something unexpected failed (profile store, lock store, ...): nothing is logged in with a doubt. */
    ERROR,
}

sealed interface StepResult {
    data object Continue : StepResult
    data class Stop(val reason: LoopStop) : StepResult
}

/**
 * One round of the auto-reconnect loop, free of Android and of timing: the service calls [step] every 30 s.
 * Everything with side effects is injected, so the decisions are tested on the JVM.
 *
 * Per round: probe, hand the result to [ReconnectPolicy] and act on its answer. Safety rules on top of it:
 * - A profile whose password the portal refused ([isLocked]) is never logged in with; the loop stops instead.
 *   A WrongCredentials answer sets that lock ([lock]) before stopping.
 * - [isPaused] (the user disconnected on purpose) ends the loop before any probe or login, and again right after
 *   a login that ran meanwhile (its result is dropped, except that a refused password is still locked).
 * - A login that reported Success but is followed by a probe that is still captive counts as a failure for
 *   the back-off, so a portal that accepts and then ignores us is not hammered every minute.
 * - A login the portal refused without it being a recognised wrong password (`Rejected`: `?error=true` is a
 *   credential-side refusal) is treated like a wrong password for automation: the profile is blocked for automatic
 *   logins ([blockAuto]) and the loop stops ([LoopStop.LOGIN_REFUSED]); only the user may try again.
 * - After [deviceLimitBudget] device-limit answers in one episode no more credentials are sent ([ServiceStatus.DeviceLimitHeld]);
 *   probing goes on, but only every [HELD_INTERVAL_MS] ([nextDelayMs]): a captive probe also reads the portal page,
 *   and doing that every 30 s for days would load the site. Automatic logins resume only when the probe is online
 *   again (the user connected: the other device letting go does not bring this phone online by itself), the
 *   selected profile changes, or a new loop starts (a new GSB Wi-Fi join, Kes then Bağlan). [reset] also lifts it,
 *   but nothing in production calls it yet.
 * - A login that was not even sent (pre-flight check said no, see [LoginSkipped]) is not a failed attempt.
 * - Changing the selected profile starts the back-off from scratch.
 */
class ReconnectLoop(
    private val policy: ReconnectPolicy,
    private val probe: suspend () -> Probe,
    private val profile: suspend () -> Profile?,
    private val isLocked: suspend (String) -> Boolean,
    private val lock: suspend (String) -> Unit,
    /** The login of this profile was refused (not a wrong password) earlier; see [blockAuto]. */
    private val isRefused: suspend (String) -> Boolean = { false },
    private val blockAuto: suspend (String) -> Unit = {},
    private val login: suspend (Profile) -> LoginResult,
    private val onLoggedIn: suspend () -> Unit,
    private val isPaused: () -> Boolean,
    /** Monotonic milliseconds (SystemClock.elapsedRealtime): policy time and probe latency. */
    private val clock: () -> Long,
    /** Wall-clock milliseconds, only for [ProbeSample.atMs]. */
    private val wallClock: () -> Long,
    private val onSample: (ProbeSample) -> Unit,
    private val onStatus: (ServiceStatus) -> Unit,
    /** The account is open on another device. Called at most once per episode (until a login works or the probe is online). */
    private val onDeviceLimit: () -> Unit = {},
    /** How many device-limit answers of one episode are tried before the credentials are held back (the worker's budget). */
    private val deviceLimitBudget: Int = ReconnectPolicy().maxFailures,
) {
    private var deviceLimitNotified = false
    private var deviceLimitCount = 0

    /** True while the device-limit hold is on: no credentials are sent and the probing is slowed down. */
    val isHeld: Boolean get() = deviceLimitCount >= deviceLimitBudget

    /** How long to wait before the next [step]: [normalMs], or [HELD_INTERVAL_MS] while the device-limit hold is on. */
    fun nextDelayMs(normalMs: Long): Long = if (isHeld) maxOf(normalMs, HELD_INTERVAL_MS) else normalMs
    private var lastResult: LoginResult? = null
    private var lastProfileId: String? = null
    private var seenProfile = false

    @Volatile
    private var resetRequested = false

    /** Forget back-off and failures (e.g. the lock was cleared); applied at the start of the next [step]. */
    fun reset() { // also lifts the device-limit hold
        resetRequested = true
    }

    /**
     * One round. Any unexpected failure ends the loop ([LoopStop.ERROR]) instead of risking a login whose
     * safety checks could not be read. A failing probe is not such a case: it only skips the round.
     */
    suspend fun step(): StepResult = try {
        run()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        StepResult.Stop(LoopStop.ERROR)
    }

    private suspend fun run(): StepResult {
        if (isPaused()) return StepResult.Stop(LoopStop.USER_PAUSED)
        if (resetRequested) {
            resetRequested = false
            policy.reset()
            lastResult = null
            deviceLimitCount = 0
        }

        val started = clock()
        val result = try {
            probe()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            onSample(ProbeSample(wallClock(), null))
            return StepResult.Continue // unknown this round, try again next time
        }
        // Only a proven 204 is a success with a latency. OnlineUnverified (generate_204 failed, the portal page
        // looked fine) is a failed sample: its few seconds are a timeout, not a latency. CaptivePortal counts as a
        // failed probe too (the internet was not reachable).
        // NoWifi says nothing about the Wi-Fi's quality (there was none to measure), so it is not a sample.
        val latency = if (result == Probe.Online) clock() - started else null
        if (result != Probe.NoWifi) onSample(ProbeSample(wallClock(), latency))

        val current = profile()
        if (seenProfile && current?.id != lastProfileId) {
            policy.reset()
            lastResult = null
            deviceLimitCount = 0
            deviceLimitNotified = false
        }
        seenProfile = true
        lastProfileId = current?.id

        // Success followed by a captive probe means the login did not take: report it as a failure.
        val reported = lastResult.let {
            if (it == LoginResult.Success && result == Probe.CaptivePortal) {
                LoginResult.Error(IOException("login accepted but portal still captive"))
            } else {
                it
            }
        }
        lastResult = null
        if (result == Probe.Online) { // not OnlineUnverified: it proves nothing about the episode
            deviceLimitNotified = false
            deviceLimitCount = 0
        }

        if (result == Probe.CaptivePortal) {
            if (current == null) return StepResult.Stop(LoopStop.NO_PROFILE)
            if (isLocked(current.id)) return StepResult.Stop(LoopStop.WRONG_CREDENTIALS)
            if (isRefused(current.id)) return StepResult.Stop(LoopStop.LOGIN_REFUSED)
            if (deviceLimitCount >= deviceLimitBudget) {
                // No credentials are sent. The probe above does read the portal page when generate_204 fails (every
                // captive round), so the caller slows the rounds down while held (see [nextDelayMs]).
                onStatus(ServiceStatus.DeviceLimitHeld)
                return StepResult.Continue
            }
        }

        return when (val action = policy.next(result, reported, clock())) {
            Action.Wait -> {
                onStatus(
                    if (result == Probe.Online || result == Probe.OnlineUnverified) ServiceStatus.Connected(latency) else ServiceStatus.RetryLater,
                )
                StepResult.Continue
            }
            Action.Login -> {
                val p = checkNotNull(current) // Login is only returned for CaptivePortal, handled above
                onStatus(ServiceStatus.LoggingIn)
                val outcome = login(p)
                // A refused password is recorded even if the user paused meanwhile: it must never be retried.
                if (outcome is LoginResult.WrongCredentials) lock(p.id)
                if (outcome is LoginResult.Rejected) blockAuto(p.id)
                if (isPaused()) return StepResult.Stop(LoopStop.USER_PAUSED)
                // Nothing was sent (a pre-flight check said no): the policy hears of no attempt's result.
                lastResult = outcome.takeUnless { it.wasSkipped() }
                when (outcome) {
                    LoginResult.Success -> {
                        deviceLimitNotified = false
                        deviceLimitCount = 0
                        onStatus(ServiceStatus.Connected(null))
                        onLoggedIn()
                        StepResult.Continue
                    }
                    is LoginResult.WrongCredentials -> StepResult.Stop(LoopStop.WRONG_CREDENTIALS)
                    is LoginResult.DeviceLimit -> {
                        // Not a credential problem: no lock, no stop. The policy backs off like for any failure, and
                        // after [deviceLimitBudget] answers in this episode the next rounds only probe.
                        deviceLimitCount++
                        onStatus(if (deviceLimitCount >= deviceLimitBudget) ServiceStatus.DeviceLimitHeld else ServiceStatus.RetryLater)
                        if (!deviceLimitNotified) {
                            deviceLimitNotified = true
                            onDeviceLimit()
                        }
                        StepResult.Continue
                    }
                    // Refused, and not recognised as a wrong password: never retried by itself (see the class doc).
                    is LoginResult.Rejected -> StepResult.Stop(LoopStop.LOGIN_REFUSED)
                    is LoginResult.Error -> {
                        onStatus(ServiceStatus.RetryLater)
                        StepResult.Continue
                    }
                }
            }
            is Action.Stop -> {
                if (action.reason == StopReason.LEFT_GSB) onStatus(ServiceStatus.NotOnGsb)
                StepResult.Stop(
                    when (action.reason) {
                        StopReason.LEFT_GSB -> LoopStop.LEFT_GSB
                        StopReason.WRONG_CREDENTIALS -> LoopStop.WRONG_CREDENTIALS
                        StopReason.LOGIN_REFUSED -> LoopStop.LOGIN_REFUSED
                        StopReason.USER_DISABLED -> LoopStop.USER_PAUSED
                    },
                )
            }
        }
    }
}

/** Pace of the rounds while the device-limit hold is on (5 min instead of the normal 30 s). */
const val HELD_INTERVAL_MS = 5 * 60_000L
