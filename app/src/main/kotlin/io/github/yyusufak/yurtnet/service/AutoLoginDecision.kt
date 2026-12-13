package io.github.yyusufak.yurtnet.service

import io.github.yyusufak.yurtnet.core.Probe

/** What the closed-app auto-login does after a Wi-Fi event. */
enum class AutoLoginAction {
    Nothing,

    /** The portal is blocking us: log in with the selected profile, then start the service. */
    LogIn,

    /** Already online: only start the reconnect service, which keeps the session alive. */
    StartWatch,
}

/**
 * The pure decision of [AutoLoginWorker]. Cheap, local conditions come first and short-circuit, so a locked
 * profile, a switched-off setting or a deliberate disconnect never costs a network request, and a Wi-Fi that is
 * not the dorm's is never probed.
 */
object AutoLoginDecision {
    /**
     * @param settingOn "Düşünce otomatik bağlan" and "Uygulama kapalıyken de bağlan" are both on.
     * @param paused the user pressed Kes and has not connected on purpose since.
     * @param locked the profile to log in with is locked (wrong password, or an unknown login outcome), or there is none.
     */
    suspend fun decide(
        settingOn: Boolean,
        paused: Boolean,
        locked: Boolean,
        isGsb: suspend () -> Boolean,
        probe: suspend () -> Probe,
    ): AutoLoginAction {
        if (!settingOn || paused || locked) return AutoLoginAction.Nothing
        if (!isGsb()) return AutoLoginAction.Nothing
        return when (probe()) {
            Probe.CaptivePortal -> AutoLoginAction.LogIn
            Probe.Online, Probe.OnlineUnverified -> AutoLoginAction.StartWatch
            Probe.NoWifi -> AutoLoginAction.Nothing
        }
    }
}
