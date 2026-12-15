package io.github.yyusufak.yurtnet.ui.quality

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.yyusufak.yurtnet.R
import io.github.yyusufak.yurtnet.core.Bucket
import io.github.yyusufak.yurtnet.core.QualityLog
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class QualityUiState(
    /** The history was read at least once (successfully or not), so the empty state may be shown. */
    val loaded: Boolean = false,
    /** The slices of the last 24 hours, the chart's data. */
    val dayBuckets: List<Bucket> = emptyList(),
    val windowStartMs: Long = 0,
    val windowEndMs: Long = 0,
    val dayCount: Int = 0,
    val dayFailures: Int = 0,
    val dayMedianMs: Int? = null,
    /** Hours of the day (0-23), worst first; from the whole week. */
    val worstHours: List<Int> = emptyList(),
    /** Hours of the day (0-23), best first; from the whole week. */
    val bestHours: List<Int> = emptyList(),
    /** The 24 hours of the day over the whole week (the busy-hours chart). */
    val hours: List<io.github.yyusufak.yurtnet.core.HourStat> = emptyList(),
    val weekBucketCount: Int = 0,
    val weekCount: Int = 0,
    val weekFailures: Int = 0,
    val zone: ZoneId = ZoneId.systemDefault(),
    @StringRes val message: Int? = null,
) {
    /** "No data yet" only for a successful, truly empty history, never next to an error banner. */
    val showEmptyState: Boolean get() = loaded && weekCount == 0 && message == null
}

/**
 * Reads the stored connection-quality history and derives what the screen shows. [load] returns all slices
 * (stored plus not yet written), [clear] erases them. Nothing here touches the network.
 */
class QualityViewModel(
    private val load: suspend () -> List<Bucket>,
    private val clear: suspend () -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zone: ZoneId = ZoneId.systemDefault(),
) : ViewModel() {

    private val _ui = MutableStateFlow(QualityUiState(zone = zone))
    val ui: StateFlow<QualityUiState> = _ui.asStateFlow()

    private var job: Job? = null

    init {
        refresh()
    }

    /** Reads again (the screen was opened: samples have arrived meanwhile). */
    fun refresh() {
        job?.cancel()
        job = viewModelScope.launch {
            try {
                publish(load())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(loaded = true, message = R.string.msg_quality_failed) }
            }
        }
    }

    fun clearHistory() {
        job?.cancel()
        job = viewModelScope.launch {
            try {
                clear()
                publish(load())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(message = R.string.msg_quality_clear_failed) }
            }
        }
    }

    private fun publish(all: List<Bucket>) {
        val now = clock()
        val week = QualityLog.prune(all, now)
        val dayStart = now - DAY_MS
        val day = week.filter { it.startMs + QualityLog.BUCKET_MS > dayStart && it.startMs <= now }
        val dayTotals = QualityLog.summarize(day)
        val weekTotals = QualityLog.summarize(week)
        _ui.value = QualityUiState(
            loaded = true,
            dayBuckets = day,
            windowStartMs = dayStart,
            windowEndMs = now,
            dayCount = dayTotals.count,
            dayFailures = dayTotals.failures,
            dayMedianMs = dayTotals.medianMs,
            worstHours = QualityLog.worstHours(week, zone),
            bestHours = QualityLog.bestHours(week, zone),
            hours = QualityLog.byHour(week, zone),
            weekBucketCount = week.size,
            weekCount = weekTotals.count,
            weekFailures = weekTotals.failures,
            zone = zone,
        )
    }

    private companion object {
        const val DAY_MS = 24 * 3_600_000L
    }
}
