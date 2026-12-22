package io.github.yyusufak.yurtnet.core

enum class AlertKind { GENERAL_LOW, SOCIAL_EMPTY }

/** [key] is one alert per kind, package type, billing period and (for the general package) threshold. */
data class QuotaAlert(val kind: AlertKind, val key: String, val remainingMb: Double = 0.0)

/** Which quota alerts are due now; pure, so the thresholds are testable on the JVM. */
object QuotaAlerts {
    /** The "warn me below" choices, in GB. */
    val THRESHOLDS_GB = listOf(1, 2, 5, 10)
    const val DEFAULT_THRESHOLD_GB = 5

    /**
     * The alerts to show for [quotas] that are not in [sent] yet. A general package with [thresholdGb] or less
     * left gives GENERAL_LOW; choosing another threshold arms it again. A social package with nothing left gives
     * SOCIAL_EMPTY. Packages without a positive total, or with more remaining than total, never alert.
     */
    fun due(quotas: List<QuotaPackage>, sent: Set<String>, thresholdGb: Int = DEFAULT_THRESHOLD_GB): List<QuotaAlert> =
        quotas.mapNotNull { q ->
            if (q.totalMb <= 0.0 || q.remainingMb > q.totalMb) return@mapNotNull null
            val alert = when (q.type) {
                PackageType.TOTAL ->
                    QuotaAlert(AlertKind.GENERAL_LOW, "${AlertKind.GENERAL_LOW}:$thresholdGb:${q.type}:${q.end}", q.remainingMb.coerceAtLeast(0.0))
                        .takeIf { q.remainingMb <= thresholdGb * 1024.0 }
                PackageType.SOCIAL_MEDIA ->
                    QuotaAlert(AlertKind.SOCIAL_EMPTY, "${AlertKind.SOCIAL_EMPTY}:${q.type}:${q.end}").takeIf { q.remainingMb <= 0.0 }
                PackageType.OTHER -> null // no alert for a package that is not known by name
            }
            alert?.takeIf { it.key !in sent }
        }
}
