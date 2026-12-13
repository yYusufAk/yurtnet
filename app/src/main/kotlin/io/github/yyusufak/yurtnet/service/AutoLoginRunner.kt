package io.github.yyusufak.yurtnet.service

import io.github.yyusufak.yurtnet.core.LoginResult
import io.github.yyusufak.yurtnet.core.Probe
import io.github.yyusufak.yurtnet.data.Profile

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
    private val isLocked: suspend (String) -> Boolean,
    private val isGsb: suspend () -> Boolean,
    private val probe: suspend () -> Probe,
    /** [ReconnectLogin.tryLogin]: null when the gate is busy. */
    private val tryLogin: suspend (Profile) -> LoginResult?,
    /** [ReconnectService.start]: false when the system refuses a background start. */
    private val startService: () -> Boolean,
    private val onWrongPassword: () -> Unit,
    private val onLoggedIn: () -> Unit,
    /** Result of every service start attempt: the worker keeps the 15-minute fallback in step with it. */
    private val onServiceStart: suspend (started: Boolean) -> Unit,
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
            AutoLoginAction.StartWatch -> Unit
            AutoLoginAction.LogIn -> {
                val result = tryLogin(checkNotNull(profile)) ?: return AutoLoginOutcome.RETRY
                when (result) {
                    is LoginResult.WrongCredentials -> {
                        onWrongPassword()
                        return AutoLoginOutcome.DONE
                    }
                    LoginResult.Success -> onLoggedIn()
                    // A failed attempt is not fatal: the service has the back-off for retrying.
                    is LoginResult.Rejected, is LoginResult.Error -> Unit
                }
            }
        }
        onServiceStart(startService())
        return AutoLoginOutcome.DONE
    }
}
