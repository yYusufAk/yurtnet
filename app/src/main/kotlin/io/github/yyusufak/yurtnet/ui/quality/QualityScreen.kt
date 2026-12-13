package io.github.yyusufak.yurtnet.ui.quality

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.yyusufak.yurtnet.R
import io.github.yyusufak.yurtnet.core.Bucket
import io.github.yyusufak.yurtnet.core.QualityLog
import io.github.yyusufak.yurtnet.ui.currentLocale
import io.github.yyusufak.yurtnet.ui.theme.YurtNetTheme
import java.util.Locale

@Composable
fun QualityScreen(
    state: QualityUiState,
    onClear: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    Column(
        modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)),
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text(stringResource(R.string.nav_back)) }
            Text(stringResource(R.string.nav_quality), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
        }
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (state.message != null) Banner(state.message)
            if (state.showEmptyState) {
                Text(
                    stringResource(R.string.quality_empty),
                    Modifier.fillMaxWidth().padding(vertical = 24.dp),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (state.weekCount > 0) {
                ChartCard(state)
                SummaryCard(state)
            }
            Text(
                stringResource(R.string.quality_privacy),
                Modifier.fillMaxWidth().padding(top = 4.dp),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodySmall,
            )
            if (state.weekCount > 0) {
                TextButton(onClick = { confirmClear = true }, Modifier.align(Alignment.CenterHorizontally)) {
                    Text(stringResource(R.string.quality_clear), color = YurtNetTheme.colors.bad)
                }
            }
        }
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.quality_clear_title)) },
            text = { Text(stringResource(R.string.quality_clear_message)) },
            confirmButton = {
                TextButton(onClick = { confirmClear = false; onClear() }) {
                    Text(stringResource(R.string.quality_clear), color = YurtNetTheme.colors.bad)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}

@Composable
private fun Banner(@StringRes message: Int) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, YurtNetTheme.colors.warn),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            stringResource(message),
            Modifier.padding(12.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun daySummary(state: QualityUiState, locale: Locale = currentLocale()): String = when {
    state.dayCount == 0 -> stringResource(R.string.quality_summary_day_none)
    state.dayMedianMs == null ->
        stringResource(R.string.quality_summary_day_no_latency, formatPercent(state.dayFailures.toDouble() / state.dayCount, locale))
    else -> stringResource(
        R.string.quality_summary_day,
        state.dayMedianMs.toString(),
        formatPercent(state.dayFailures.toDouble() / state.dayCount, locale),
    )
}

@Composable
private fun ChartCard(state: QualityUiState) {
    val summary = daySummary(state)
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(14.dp),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.quality_chart_title), style = MaterialTheme.typography.titleSmall)
            val chartShown = state.dayBuckets.isNotEmpty()
            // The chart carries the description itself, so the visible line is hidden from TalkBack only then;
            // with no chart (empty day) this line is the only thing that says so.
            Text(
                summary,
                if (chartShown) Modifier.clearAndSetSemantics { } else Modifier,
                style = MaterialTheme.typography.bodyMedium,
            )
            if (chartShown) {
                QualityChart(state, Modifier.fillMaxWidth().height(190.dp).semantics { contentDescription = summary })
                Text(stringResource(R.string.quality_chart_legend), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun SummaryCard(state: QualityUiState) {
    val hourLabels = state.worstHours.map { stringResource(R.string.quality_axis_hour, it) }
    val worst = if (hourLabels.isEmpty()) {
        stringResource(R.string.quality_worst_hours_none)
    } else {
        stringResource(R.string.quality_worst_hours, hourLabels.joinToString(", "))
    }
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(14.dp),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(worst, style = MaterialTheme.typography.bodyMedium)
            Text(
                stringResource(
                    R.string.quality_week_failed,
                    formatPercent(state.weekFailures.toDouble() / state.weekCount, currentLocale()),
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

/** Slices further apart than this are not joined by the latency line. */
private const val MAX_LINE_GAP_MS = 3 * QualityLog.BUCKET_MS

/**
 * Last 24 hours: median latency as a line (y axis in ms), failed probes as bars rising from the bottom
 * (height = share of failed probes in that slice), hour marks along the x axis.
 */
@Composable
private fun QualityChart(state: QualityUiState, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val axisMax = niceAxisMax(state.dayBuckets.maxOfOrNull { it.medianMs ?: 0 } ?: 0)
    val yLabels = listOf(axisMax, axisMax / 2, 0).map { stringResource(R.string.quality_axis_ms, it.toString()) }
    val ticks = hourTicks(state.windowStartMs, state.windowEndMs, state.zone)
    val tickLabels = ticks.map {
        stringResource(R.string.quality_axis_hour, java.time.Instant.ofEpochMilli(it).atZone(state.zone).hour)
    }
    val lineColor = MaterialTheme.colorScheme.secondary
    val barColor = YurtNetTheme.colors.bad
    val textColor = MaterialTheme.colorScheme.onSurface
    val gridColor = textColor.copy(alpha = 0.18f)
    val labelStyle = TextStyle(color = textColor.copy(alpha = 0.8f), fontSize = 11.sp)

    Canvas(modifier) {
        val gap = 6.dp.toPx()
        val yLayouts = yLabels.map { measurer.measure(it, labelStyle) }
        val xLayouts = tickLabels.map { measurer.measure(it, labelStyle) }
        val left = (yLayouts.maxOfOrNull { it.size.width } ?: 0) + gap
        val top = (yLayouts.firstOrNull()?.size?.height ?: 0) / 2f
        val bottom = size.height - (xLayouts.maxOfOrNull { it.size.height } ?: 0) - gap
        val right = size.width - 4.dp.toPx()
        val plotW = right - left
        val plotH = bottom - top
        if (plotW <= 0f || plotH <= 0f) return@Canvas
        val span = (state.windowEndMs - state.windowStartMs).coerceAtLeast(1L).toFloat()
        fun xAt(ms: Long) = left + (ms - state.windowStartMs) / span * plotW
        fun yAt(latency: Int) = bottom - latency.coerceAtMost(axisMax) / axisMax.toFloat() * plotH

        // Grid and y labels: top, middle, bottom.
        for (i in 0..2) {
            val y = top + plotH * i / 2f
            drawLine(gridColor, Offset(left, y), Offset(right, y), strokeWidth = 1.dp.toPx())
            val layout = yLayouts[i]
            drawText(layout, topLeft = Offset(left - gap - layout.size.width, y - layout.size.height / 2f))
        }
        // Hour marks.
        ticks.forEachIndexed { i, t ->
            val x = xAt(t)
            drawLine(gridColor, Offset(x, top), Offset(x, bottom), strokeWidth = 1.dp.toPx())
            val layout = xLayouts[i]
            val lx = (x - layout.size.width / 2f).coerceIn(0f, size.width - layout.size.width)
            drawText(layout, topLeft = Offset(lx, bottom + gap / 2))
        }
        // Failure bars: at most 40 % of the plot height, at least 2 dp so a single failure shows.
        val barW = (QualityLog.BUCKET_MS / span * plotW).coerceAtLeast(2.dp.toPx())
        state.dayBuckets.forEach { b ->
            if (b.failures == 0) return@forEach
            val h = (b.failures.toFloat() / b.count * plotH * 0.4f).coerceAtLeast(2.dp.toPx())
            val x = xAt(b.startMs).coerceAtLeast(left)
            val w = minOf(barW, right - x) // the newest slice may reach past "now": keep it inside the plot
            if (w > 0f) drawRect(barColor, Offset(x, bottom - h), Size(w, h))
        }
        // Latency line, broken where there is no data.
        val stroke = Stroke(width = 2.dp.toPx())
        var path: Path? = null
        var prev: Bucket? = null
        fun finish() {
            path?.let { drawPath(it, lineColor, style = stroke) }
            path = null
        }
        state.dayBuckets.forEach { b ->
            val m = b.medianMs
            if (m == null) {
                finish()
                prev = null
                return@forEach
            }
            val x = xAt(b.startMs + QualityLog.BUCKET_MS / 2)
            val y = yAt(m)
            val p = prev
            if (path == null || p == null || b.startMs - p.startMs > MAX_LINE_GAP_MS) {
                finish()
                path = Path().apply { moveTo(x, y) }
                drawCircle(lineColor, 2.dp.toPx(), Offset(x, y)) // a lone point must still be visible
            } else {
                path!!.lineTo(x, y)
            }
            prev = b
        }
        finish()
    }
}
