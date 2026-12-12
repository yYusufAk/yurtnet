package io.github.yyusufak.yurtnet.core

sealed interface LoginResult {
    data object Success : LoginResult
    data class WrongCredentials(val message: String) : LoginResult

    /** Server refused the login for another reason (quota exhausted, device limit...). */
    data class Rejected(val message: String) : LoginResult

    /** Network or unexpected failure. */
    data class Error(val cause: Throwable) : LoginResult
}

/** Never throws for network failures: state() -> Unknown, login() -> Error, logout() -> false, activities() -> null. */
interface PortalApi {
    suspend fun state(): PortalState
    suspend fun login(tc: String, password: String): LoginResult
    suspend fun logout(): Boolean

    /** The site only returns the last 10 records. Null when the response cannot be parsed or fetched. */
    suspend fun activities(): ActivityPage?
}
