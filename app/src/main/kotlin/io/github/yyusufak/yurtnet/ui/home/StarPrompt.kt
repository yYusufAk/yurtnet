package io.github.yyusufak.yurtnet.ui.home

/** What the user did with the star card so far. [done]: they went to GitHub, or said "not now" for the last time. */
data class StarAsks(val dismissals: Int = 0, val lastDismissedAtMs: Long = 0, val done: Boolean = false)

/** When the home screen asks for a GitHub star: 4 days after the install, once more 10 days after "not now", then never. */
object StarPrompt {
    private const val DAY_MS = 24 * 60 * 60_000L
    const val FIRST_AFTER_MS = 4 * DAY_MS
    const val AGAIN_AFTER_MS = 10 * DAY_MS

    fun shouldShow(asks: StarAsks, installedAtMs: Long, nowMs: Long): Boolean = when {
        asks.done -> false
        asks.dismissals == 0 -> nowMs - installedAtMs >= FIRST_AFTER_MS
        asks.dismissals == 1 -> nowMs - asks.lastDismissedAtMs >= AGAIN_AFTER_MS
        else -> false
    }
}
