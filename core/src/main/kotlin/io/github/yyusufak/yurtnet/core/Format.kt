package io.github.yyusufak.yurtnet.core

import java.util.Locale

private const val MB_PER_GB = 1024.0

/** En büyük iki birimle yazar, sıfır birimi atlar: "1 gün 2 sa", "2 sa 13 dk", "45 sn". */
fun formatDuration(seconds: Long): String {
    val total = seconds.coerceAtLeast(0)
    val units = listOf(
        total / 86_400 to "gün",
        total % 86_400 / 3_600 to "sa",
        total % 3_600 / 60 to "dk",
        total % 60 to "sn",
    )
    val first = units.indexOfFirst { it.first > 0 }
    if (first < 0) return "0 sn"
    return units.drop(first).take(2)
        .filter { it.first > 0 }
        .joinToString(" ") { "${it.first} ${it.second}" }
}

/** 1024 MB = 1 GB; GB bir ondalık ve virgülle yazılır: "422 MB", "1,8 GB". */
fun formatMegabytes(mb: Double): String {
    val rounded = Math.round(mb)
    if (rounded < MB_PER_GB) return "$rounded MB"
    return String.format(Locale.ROOT, "%.1f", mb / MB_PER_GB).replace('.', ',') + " GB"
}
