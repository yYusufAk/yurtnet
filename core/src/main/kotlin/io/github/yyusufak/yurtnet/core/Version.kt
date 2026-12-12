package io.github.yyusufak.yurtnet.core

/**
 * True when [remote] is a strictly higher version than [local].
 *
 * Accepts dotted numeric versions with an optional leading "v"/"V" ("v1.2.0", "1.10.0").
 * Segments compare numerically ("1.10.0" > "1.9.2"); missing trailing segments count as 0
 * ("1.0" == "1.0.0", so "1.0" is not newer than "1.0.1"). Anything else (empty, pre-release
 * suffixes, non-numeric or overflowing segments) is treated as unparseable and yields false.
 * Never throws.
 */
fun isNewer(remote: String, local: String): Boolean {
    val r = parseVersion(remote) ?: return false
    val l = parseVersion(local) ?: return false
    for (i in 0 until maxOf(r.size, l.size)) {
        val a = r.getOrElse(i) { 0L }
        val b = l.getOrElse(i) { 0L }
        if (a != b) return a > b
    }
    return false
}

private fun parseVersion(raw: String): List<Long>? {
    val s = raw.trim().removePrefix("v").removePrefix("V")
    if (s.isEmpty()) return null
    val parts = s.split('.')
    val out = ArrayList<Long>(parts.size)
    for (p in parts) {
        if (p.isEmpty() || !p.all { it in '0'..'9' }) return null
        out.add(p.toLongOrNull() ?: return null)
    }
    return out
}
