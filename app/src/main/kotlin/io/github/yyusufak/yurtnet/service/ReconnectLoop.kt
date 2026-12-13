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
    data object NotOnGsb : ServiceStatus
}

/** Why the loop ended; the service decides what to tell the user. */
enum class LoopStop {
    /** The device left the GSB Wi-Fi. */
    LEFT_GSB,

    /** The selected profile's password is wrong (just now or earlier). Never retried. */
    WRONG_CREDENTIALS,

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
 * - Changing the selected profile starts the back-off from scratch.
 */
class ReconnectLoop(
    private val policy: ReconnectPolicy,
    private val probe: suspend () -> Probe,
    private val profile: suspend () -> Profile?,
    private val isLocked: suspend (String) -> Boolean,
    private val lock: suspend (String) -> Unit,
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
) {
    private var deviceLimitNotified = false
    private var lastResult: LoginResult? = null
    private var lastProfileId: String? = null
    private var seenProfile = false

    @Volatile
    private var resetRequested = false

    /** Forget back-off and failures (e.g. the lock was cleared); applied at the start of the next [step]. */
    fun reset() {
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
        if (result == Probe.Online) deviceLimitNotified = false // not OnlineUnverified: it proves nothing about the episode

        if (result == Probe.CaptivePortal) {
            if (current == null) return StepResult.Stop(LoopStop.NO_PROFILE)
            if (isLocked(current.id)) return StepResult.Stop(LoopStop.WRONG_CREDENTIALS)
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
                if (isPaused()) return StepResult.Stop(LoopStop.USER_PAUSED)
                lastResult = outcome
                when (outcome) {
                    LoginResult.Success -> {
                        deviceLimitNotified = false
                        onStatus(ServiceStatus.Connected(null))
                        onLoggedIn()
                        StepResult.Continue
                    }
                    is LoginResult.WrongCredentials -> StepResult.Stop(LoopStop.WRONG_CREDENTIALS)
                    is LoginResult.DeviceLimit -> {
                        // Not a credential problem: no lock, no stop. The policy backs off like for any failure.
                        onStatus(ServiceStatus.RetryLater)
                        if (!deviceLimitNotified) {
                            deviceLimitNotified = true
                            onDeviceLimit()
                        }
                        StepResult.Continue
                    }
                    is LoginResult.Rejected, is LoginResult.Error -> {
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
                        StopReason.USER_DISABLED -> LoopStop.USER_PAUSED
                    },
                )
            }
        }
    }
}
