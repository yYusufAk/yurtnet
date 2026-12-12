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

sealed interface PortalState {
    data class LoggedIn(val fullName: String, val quotas: List<QuotaPackage>) : PortalState
    data object LoginRequired : PortalState
    data class Unknown(val reason: String) : PortalState
}
