package io.github.yyusufak.yurtnet.core

import java.time.LocalDate

enum class PackageType { TOTAL, SOCIAL_MEDIA }

data class QuotaPackage(
    val type: PackageType,
    val totalMb: Double,
    val remainingMb: Double,
    val start: LocalDate,
    val end: LocalDate,
    val remainingTimeSec: Long,
)

/** One session that holds the account's single device slot: [startedAt] and [mac] are the portal's raw strings. */
data class ActiveSession(val startedAt: String, val mac: String)

sealed interface PortalState {
    data class LoggedIn(val fullName: String, val quotas: List<QuotaPackage>) : PortalState
    data object LoginRequired : PortalState

    /** The account is already logged in on another device ("maksimumCihazHakkiDolu"); this device is not online. */
    data class DeviceLimit(val sessions: List<ActiveSession>) : PortalState

    /** The page was fetched but not understood (site changed). */
    data class Unknown(val reason: String) : PortalState

    /** The portal could not be reached (timeout, connection error); says nothing about the site itself. */
    data class Unreachable(val reason: String) : PortalState
}
