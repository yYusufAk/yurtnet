package io.github.yyusufak.yurtnet.core

import java.time.LocalDate

/** An address registered at GSB BİZ that a leave can be taken to. */
data class LeaveAddress(val id: String, val text: String, val cityId: String?)

data class BizCity(val id: String, val name: String)

enum class LeaveStatus { PENDING, APPROVED, REJECTED, CANCELLED }

/** One row of the student's leave list. [requestId] cancels a pending request, [leaveId] ends an approved leave. */
data class Leave(val requestId: String?, val leaveId: String?, val range: LeaveRange, val status: LeaveStatus) {
    /** Waiting or granted, and not over yet. */
    fun isCurrent(today: LocalDate): Boolean =
        (status == LeaveStatus.PENDING || status == LeaveStatus.APPROVED) && range.end >= today

    fun canCancel(): Boolean = status == LeaveStatus.PENDING && requestId != null

    /** GSB allows ending an approved leave only while it is running. */
    fun canEnd(today: LocalDate): Boolean = status == LeaveStatus.APPROVED && leaveId != null && today in range
}

/** Leave days of the school year. */
data class LeaveDays(val used: Int, val total: Int)

/** [inDorm] false: GSB BİZ knows no dorm for this account, [message] says why in its own words. */
data class Student(val inDorm: Boolean, val message: String?, val addresses: List<LeaveAddress>)

data class LeaveRequest(val range: LeaveRange, val note: String, val phone: String, val addressId: String)

/** The access token of a signed-in student. */
data class BizSession(val token: String, val expiresAtMs: Long?) {
    /** The token must not end up in a log through string building. */
    override fun toString() = "BizSession(expiresAtMs=$expiresAtMs)"
}

sealed interface BizResult<out T> {
    data class Ok<T>(val value: T) : BizResult<T>

    /** GSB BİZ answered and said no; [message] is its own wording. */
    data class Refused(val message: String?) : BizResult<Nothing>

    /** The session has ended: the student has to sign in again. */
    data object SignedOut : BizResult<Nothing>

    /** No usable answer. After a request that changes something it is unknown whether it was carried out. */
    data object Failed : BizResult<Nothing>
}

/** The leave part of GSB BİZ (`gsbbizapi.gsb.gov.tr`), the service behind the official app and biz.gsb.gov.tr. */
interface BizApi {
    /** Where the browser starts the e-Devlet sign-in. */
    suspend fun signInUrl(): BizResult<String>

    /** Trades the token that the sign-in page hands back for a session. */
    suspend fun openSession(signInToken: String): BizResult<BizSession>

    suspend fun student(token: String): BizResult<Student>
    suspend fun leaves(token: String): BizResult<List<Leave>>

    /** Null when the service gives no count. */
    suspend fun leaveDays(token: String): BizResult<LeaveDays?>
    suspend fun cities(token: String): BizResult<List<BizCity>>
    suspend fun addAddress(token: String, cityId: String, text: String): BizResult<Unit>

    /** The value is the service's own message, if any. Never repeated by itself: it files an official request. */
    suspend fun requestLeave(token: String, request: LeaveRequest): BizResult<String?>
    suspend fun cancelRequest(token: String, requestId: String): BizResult<Unit>
    suspend fun endLeave(token: String, leaveId: String): BizResult<Unit>
}
