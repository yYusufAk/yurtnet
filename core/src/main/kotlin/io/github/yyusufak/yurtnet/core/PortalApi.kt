package io.github.yyusufak.yurtnet.core

sealed interface LoginResult {
    data object Success : LoginResult
    data class WrongCredentials(val message: String) : LoginResult

    /**
     * The portal refused the login and the answer is not recognised as a wrong password (`?error=true` with other
     * wording, a locked account, ...), or the login page came back without a message. Still a refusal of the
     * credentials' side: the automatic paths never retry it (see ReconnectPolicy); only the user may.
     */
    data class Rejected(val message: String) : LoginResult

    /**
     * The account is already logged in on another device (only one at a time is allowed). Not a password problem
     * and not a reason to lock the profile; [sessions] are the sessions the portal lists (possibly empty).
     */
    data class DeviceLimit(val sessions: List<ActiveSession>) : LoginResult

    /** Network or unexpected failure. */
    data class Error(val cause: Throwable) : LoginResult
}

/** What the password reset form answered. */
sealed interface ResetResult {
    data object Success : ResetResult

    /** The portal refused; [message] is its own wording. */
    data class Rejected(val message: String) : ResetResult

    /** The form was sent but the answer is not recognised: the password may or may not have changed. */
    data object Unconfirmed : ResetResult

    /** Nothing was sent. */
    data class Error(val cause: Throwable) : ResetResult
}

/** What [PortalApi.takeOver] ended with. */
sealed interface TakeOverResult {
    /** The final login result: Success, or why not (still [LoginResult.DeviceLimit] after the last retry, ...). */
    data class Done(val login: LoginResult) : TakeOverResult

    /** The portal's list no longer has the session the user confirmed: nothing was ended. [sessions] is the fresh list. */
    data class ListChanged(val sessions: List<ActiveSession>) : TakeOverResult

    /** The end request could not be sent or was not answered like a success; no further login was tried. */
    data object EndFailed : TakeOverResult
}

/** Never throws for network failures: state() -> Unknown, login() -> Error, logout() -> false, takeOver() -> Done(Error), activities() -> null. */
interface PortalApi {
    suspend fun state(): PortalState
    suspend fun login(tc: String, password: String): LoginResult

    /** Sets a new password with the temporary one from e-Devlet, through the portal's "forgot password" form. */
    suspend fun resetPassword(username: String, temporary: String, new: String): ResetResult =
        ResetResult.Error(UnsupportedOperationException())
    suspend fun logout(): Boolean

    /**
     * The confirmed takeover, as ONE operation in ONE web session: the device-limit page belongs to the session
     * the login POST created, so the end request has to be made there. Logs in; when that lands on the device-limit
     * page, ends the listed session whose MAC is [confirmed]'s (nothing else: [TakeOverResult.ListChanged] when
     * it is gone from the list), and then logs in again at 2, 5, 10, 20 and 30 s while the portal still answers
     * with the limit (or a hop fails). Only ever called after the user confirmed that very session.
     */
    suspend fun takeOver(tc: String, password: String, confirmed: ActiveSession): TakeOverResult

    /** The site only returns the last 10 records. Null when the response cannot be parsed or fetched. */
    suspend fun activities(): ActivityPage?

    /**
     * Page [page] (0 = the newest 10) of the activity list; the site pages server-side. Null when there is no such
     * page or it could not be read. The default only knows the first page.
     */
    suspend fun activitiesPage(page: Int): ActivityPage? = if (page == 0) activities() else null
}
