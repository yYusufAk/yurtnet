package io.github.yyusufak.yurtnet.core

import kotlinx.coroutines.delay

sealed interface LoginResult {
    data object Success : LoginResult
    data class WrongCredentials(val message: String) : LoginResult

    /** Server refused the login for another reason (quota exhausted, device limit...). */
    data class Rejected(val message: String) : LoginResult

    /**
     * The account is already logged in on another device (only one at a time is allowed). Not a password problem
     * and not a reason to lock the profile; [sessions] are the sessions the portal lists (possibly empty).
     */
    data class DeviceLimit(val sessions: List<ActiveSession>) : LoginResult

    /** Network or unexpected failure. */
    data class Error(val cause: Throwable) : LoginResult
}

/** Never throws for network failures: state() -> Unknown, login() -> Error, logout() -> false, endOtherSession() -> false, activities() -> null. */
interface PortalApi {
    suspend fun state(): PortalState
    suspend fun login(tc: String, password: String): LoginResult
    suspend fun logout(): Boolean

    /**
     * From the device-limit page: asks the portal to end the first listed session (the row's "Sonlandır" button,
     * as a PrimeFaces AJAX post). True when the request was sent and answered; the session closes with a delay, so
     * log in again afterwards (see [takeOverSession]). False when this is not the device-limit page, the page
     * could not be understood or any request failed. Never call it without the user's explicit consent.
     */
    suspend fun endOtherSession(): Boolean

    /** The site only returns the last 10 records. Null when the response cannot be parsed or fetched. */
    suspend fun activities(): ActivityPage?
}

/** Cumulative moments (ms after the session was ended) at which [takeOverSession] tries to log in. */
val TAKE_OVER_SCHEDULE_MS: List<Long> = listOf(2_000, 5_000, 10_000, 20_000, 30_000)

/**
 * Ends the other device's session ([PortalApi.endOtherSession]) and then logs in, retrying while the portal still
 * answers with the device-limit page: [wait] is called with the gap before each attempt, so the attempts fall at
 * [schedule] (default 2, 5, 10, 20 and 30 s). Returns the last login result: [LoginResult.DeviceLimit] when the
 * other session did not go away in time, [LoginResult.Error] when the end request itself failed (no login is tried).
 * Explicit user consent is the caller's business.
 */
suspend fun PortalApi.takeOverSession(
    tc: String,
    password: String,
    schedule: List<Long> = TAKE_OVER_SCHEDULE_MS,
    wait: suspend (Long) -> Unit = { delay(it) },
): LoginResult {
    if (!endOtherSession()) return LoginResult.Error(IllegalStateException("Diğer oturum kapatılamadı"))
    var last: LoginResult = LoginResult.Error(IllegalStateException("Giriş denenmedi"))
    var elapsed = 0L
    for (at in schedule) {
        wait(at - elapsed)
        elapsed = at
        last = login(tc, password)
        if (last !is LoginResult.DeviceLimit) return last
    }
    return last
}
