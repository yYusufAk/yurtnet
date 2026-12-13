package io.github.yyusufak.yurtnet.ui.home

/** Display helpers for the portal's raw device-limit strings. */
object DeviceLimitFormat {
    private val TIME = Regex("""\b\d{1,2}:\d{2}\b""")

    /** "13-12-2026 01:06:24" -> "01:06"; anything else is shown as the portal sent it. */
    fun startLabel(startedAt: String): String = TIME.find(startedAt)?.value ?: startedAt.trim()
}
