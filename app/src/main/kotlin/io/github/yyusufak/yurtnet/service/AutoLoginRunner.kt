package io.github.yyusufak.yurtnet.service

import io.github.yyusufak.yurtnet.core.Action
import io.github.yyusufak.yurtnet.core.LoginResult
import io.github.yyusufak.yurtnet.core.Probe
import io.github.yyusufak.yurtnet.data.AutoAttempt
import io.github.yyusufak.yurtnet.data.Profile
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

enum class AutoLoginOutcome {
    DONE,

    /** The portal gate was busy (the app is talking to the portal): look again shortly. */
    RETRY,

    /** The closed-app setting is off: the worker unregisters the Wi-Fi watch and drops the fallback. */
    DISABLED,
}

/**
 * One closed-app auto-login pass, free of Android: everything with side effects is injected so the order of
 * the steps is tested on the JVM. The portal login itself is [ReconnectLogin] (same checks, marker, lock and
 * quota save as the service); this class only decides and sequences.
 *
 * Unexpected failures (unreadable stores, ...) propagate: the worker then does nothing (fail closed).
 */
class AutoLoginRunner(
    private val settingOn: suspend () -> Boolean,
    /** Kes pressed and not lifted since (persisted flag, or the in-memory one of a live process). */
    private val isPaused: suspend () -> Boolean,
    /** The reconnect service runs or is about to: it does all of this itself. */
    private val serviceActive: () -> Boolean,
    private val selectedProfile: suspend () -> Profile?,
    /** Locked for a wrong password, or its login was refused (see [io.github.yyusufak.yurtnet.data.CredentialLock.isAutoBlocked]): nothing automatic logs in. */
    private val isLocked: suspend (String) -> Boolean,
    private val isGsb: suspend () -> Boolean,
    private val probe: suspend () -> Probe,
    /** [ReconnectLogin.tryLogin]: null when the gate is busy. */
    private val tryLogin: suspend (Profile) -> LoginResult?,
    /** [ReconnectService.start]: false when the system refuses a background start. */
    private val startService: () -> Boolean,
    private val onWrongPassword: () -> Unit,
    /** The portal refused the login and it is not a recognised wrong password: no retry by itself, the user is told. */
    private val onLoginRefused: () -> Unit = {},
    private val onLoggedIn: () -> Unit,
    /** The account is open on another device (nothing is ended automatically; the user decides in the app). */
    private val onDeviceLimit: () -> Unit = {},
    /** Result of every service start attempt: the worker keeps the 15-minute fallback in step with it. */
    private val onServiceStart: suspend (started: Boolean) -> Unit,
    /** The persisted back-off state shared with the service ([AutoAttempt]). */
    private val loadAttempt: suspend () -> AutoAttempt,
    private val saveAttempt: suspend (AutoAttempt) -> Unit,
    /** Wall clock in milliseconds: [AutoAttempt] has to mean the same in every process. */
    private val wallClock: () -> Long,
) {
    suspend fun run(): AutoLoginOutcome {
        val enabled = settingOn()
        if (!enabled) return AutoLoginOutcome.DISABLED
        if (serviceActive()) return AutoLoginOutcome.DONE

        val paused = isPaused()
        val profile = selectedProfile()
        val locked = profile == null || isLocked(profile.id)
        when (AutoLoginDecision.decide(enabled, paused, locked, isGsb, probe)) {
            AutoLoginAction.Nothing -> return AutoLoginOutcome.DONE
            AutoLoginAction.StartWatch -> {
                // Online again: whatever failed before is over (ReconnectPolicy clears its counter on Online too).
                val attempt = loadAttempt()
                if (attempt.failures != 0) saveAttempt(attempt.copy(failures = 0))
            }
            AutoLoginAction.LogIn -> {
                val attempt = loadAttempt()
                // Too many automatic failures in a row: nothing more happens by itself, not even the service
                // (it would try again), until the user connects on purpose or a login/probe succeeds.
                if (attempt.gaveUp()) return AutoLoginOutcome.DONE
                val now = wallClock()
                // Same rate limit and back-off as the service, continued from the last attempt of any process.
                val mayLogIn = attempt.policy(now, now).next(Probe.CaptivePortal, null, now) == Action.Login
                if (mayLogIn) {
                    val result = tryLogin(checkNotNull(profile)) ?: return AutoLoginOutcome.RETRY
                    when (result) {
                        is LoginResult.WrongCredentials -> {
                            onWrongPassword()
                            return AutoLoginOutcome.DONE
                        }
                        // The profile is blocked for automatic logins (recorded by the login itself); only the user retries.
                        is LoginResult.Rejected -> {
                            onLoginRefused()
                            return AutoLoginOutcome.DONE
                        }
                        LoginResult.Success -> onLoggedIn()
                        is LoginResult.DeviceLimit -> onDeviceLimit()
                        // A failed attempt is not fatal: the service has the back-off for retrying.
                        is LoginResult.Error -> Unit
                    }
                    // A login that was not even sent (a pre-flight check said no) is not an attempt.
                    if (result.wasSkipped()) return AutoLoginOutcome.DONE
                    // Recorded even if the work is cancelled right now: the next run must see this attempt.
                    withContext(NonCancellable) { saveAttempt(attempt.after(result, wallClock())) }
                    // The account is open on another device: nothing to keep alive. The service would only try again;
                    // the budget (AutoAttempt.gaveUp) is shared by every automatic path, so stop here.
                    if (result is LoginResult.DeviceLimit) return AutoLoginOutcome.DONE
                }
                // Inside the rate-limit window the service takes over; its first step honours the same state.
            }
        }
        onServiceStart(startService())
        return AutoLoginOutcome.DONE
    }
}
