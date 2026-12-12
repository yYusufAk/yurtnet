package io.github.yyusufak.yurtnet.core

/**
 * Hides rows that transferred nothing (download and upload both 0).
 * Exception: the newest row is kept when its duration is null (a still-open session).
 */
fun visibleActivities(rows: List<ActivityRow>, showEmpty: Boolean): List<ActivityRow> {
    if (showEmpty) return rows
    val newest = rows.maxByOrNull { it.loginTime }
    return rows.filter { r ->
        r.downloadMb != 0L || r.uploadMb != 0L || (r === newest && r.durationSec == null)
    }
}
