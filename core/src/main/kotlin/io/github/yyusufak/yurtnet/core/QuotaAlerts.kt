package io.github.yyusufak.yurtnet.core

enum class AlertKind { GENERAL_80, GENERAL_95, SOCIAL_EMPTY }

/** [key] = "${kind}:${type}:${end}": one alert per kind, package type and billing period. */
data class QuotaAlert(val kind: AlertKind, val key: String)

/** Which quota alerts are due now; pure, so the thresholds are testable on the JVM. */
object QuotaAlerts {
    private const val FIRST_PERCENT = 80
    private const val SECOND_PERCENT = 95

    /** Absorbs floating-point noise of MB values like 24280.82 so exactly 80 % used still counts. */
    private const val EPS = 1e-6

    /**
     * The alerts to show for [quotas] that are not in [sent] yet. A general package at 95 % or more used
     * gives only GENERAL_95 (never GENERAL_80 as well); one between 80 and 95 % gives GENERAL_80, unless the
     * 95 alert of that period went out already. A social package with nothing left gives SOCIAL_EMPTY.
     * Packages without a positive total, or with more remaining than total, never alert.
     */
    fun due(quotas: List<QuotaPackage>, sent: Set<String>): List<QuotaAlert> {
        val result = mutableListOf<QuotaAlert>()
        for (q in quotas) {
            if (q.totalMb <= 0.0 || q.remainingMb > q.totalMb) continue
            when (q.type) {
                PackageType.TOTAL -> {
                    val used = (q.totalMb - q.remainingMb) * 100
                    val kind = when {
                        used >= SECOND_PERCENT * q.totalMb - EPS -> AlertKind.GENERAL_95
                        used >= FIRST_PERCENT * q.totalMb - EPS -> AlertKind.GENERAL_80
                        else -> null
                    } ?: continue
                    // Once 95 went out, the 80 alert of that period must not come back.
                    if (key(kind, q) in sent || key(AlertKind.GENERAL_95, q) in sent) continue
                    result += QuotaAlert(kind, key(kind, q))
                }
                PackageType.OTHER -> Unit // no alert for a package that is not known by name
                PackageType.SOCIAL_MEDIA -> {
                    if (q.remainingMb <= 0.0 && key(AlertKind.SOCIAL_EMPTY, q) !in sent) {
                        result += QuotaAlert(AlertKind.SOCIAL_EMPTY, key(AlertKind.SOCIAL_EMPTY, q))
                    }
                }
            }
        }
        return result
    }

    private fun key(kind: AlertKind, q: QuotaPackage) = "$kind:${q.type}:${q.end}"
}
