package io.github.yyusufak.yurtnet.service

import io.github.yyusufak.yurtnet.core.LoginResult
import kotlinx.coroutines.delay

/** Pauses between the tries of [loginPastOldSession]: 30 s in all. */
val OLD_SESSION_WAITS_MS: List<Long> = listOf(5_000, 5_000, 10_000, 10_000)

/**
 * Logs in, and tries again a few times while the portal says the account is open on another device. Right after
 * the phone rejoined the Wi-Fi that "other device" is this phone: its session of a moment ago takes a while to end
 * (seen live: refused 1 s after the join, accepted 18 s after it). A device that really holds the account still
 * holds it after the last try, and only then the caller hears of it.
 *
 * [login] is the checked login ([ReconnectLogin]): it looks again whether the user disconnected, switched profile or
 * left GSB before every try. Null means the portal gate was busy; for a later try the answer we have then stands.
 */
suspend fun loginPastOldSession(
    waitsMs: List<Long> = OLD_SESSION_WAITS_MS,
    login: suspend () -> LoginResult?,
): LoginResult? {
    var result = login()
    for (wait in waitsMs) {
        if (result !is LoginResult.DeviceLimit) return result
        delay(wait)
        result = login() ?: result
    }
    return result
}
