package io.github.yyusufak.yurtnet.ui.leave

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.yyusufak.yurtnet.R
import io.github.yyusufak.yurtnet.core.LeavePick
import io.github.yyusufak.yurtnet.ui.YurtIcons
import io.github.yyusufak.yurtnet.ui.components.YCard
import io.github.yyusufak.yurtnet.ui.theme.YurtNetTheme
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle

private const val WEEKS_SHOWN = 5

/** One week less than is shown, so the last row of a page is the first of the next and a pick is not lost between them. */
private const val WEEKS_STEP = 4L
private const val LAST_PAGE = 12

/**
 * Weeks running on without a break between months, so a leave from 28 December to 3 January is seen whole.
 * Tap the day of leaving, then the day of coming back.
 */
@Composable
internal fun LeaveCalendar(pick: LeavePick, today: LocalDate, onTap: (LocalDate) -> Unit) {
    val locale = LocalConfiguration.current.locales[0]
    var page by rememberSaveable { mutableIntStateOf(0) }
    val first = today.minusDays(today.dayOfWeek.value - 1L).plusWeeks(page * WEEKS_STEP)
    val last = first.plusDays(WEEKS_SHOWN * 7L - 1)
    val lastMonth = last.format(rememberDayFormat("LLLL yyyy"))
    val firstMonth = first.format(rememberDayFormat("LLLL"))
    YCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Arrow(R.string.leave_weeks_earlier, page > 0, back = true) { page-- }
                Text(
                    if (first.month == last.month) lastMonth else "$firstMonth – $lastMonth",
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall,
                    textAlign = TextAlign.Center,
                )
                Arrow(R.string.leave_weeks_later, page < LAST_PAGE, back = false) { page++ }
            }
            Row {
                for (d in DayOfWeek.entries) {
                    Text(
                        d.getDisplayName(TextStyle.SHORT, locale),
                        Modifier.weight(1f).padding(vertical = 6.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = YurtNetTheme.colors.text3,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            for (week in 0 until WEEKS_SHOWN) {
                Row {
                    for (column in 0..6) {
                        Box(Modifier.weight(1f).height(46.dp), contentAlignment = Alignment.Center) {
                            Day(first.plusDays(week * 7L + column), pick, today, onTap)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Arrow(label: Int, enabled: Boolean, back: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled) {
        Icon(
            YurtIcons.ChevronRight,
            contentDescription = stringResource(label),
            Modifier.size(22.dp).rotate(if (back) 180f else 0f),
            tint = if (enabled) MaterialTheme.colorScheme.onSurface else YurtNetTheme.colors.line2,
        )
    }
}

@Composable
private fun Day(day: LocalDate, pick: LeavePick, today: LocalDate, onTap: (LocalDate) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val end = day == pick.start || day == pick.end
    val range = pick.range
    val spoken = day.format(rememberDayFormat())
    Box(Modifier.fillMaxWidth().fillMaxHeight(), contentAlignment = Alignment.Center) {
        // The band joining the two ends: half a cell at each end, a whole one between.
        if (range != null && day in range) {
            Row(Modifier.fillMaxWidth().height(40.dp)) {
                val band = scheme.primaryContainer
                Box(Modifier.weight(1f).fillMaxHeight().background(if (day == range.start) Color.Transparent else band))
                Box(Modifier.weight(1f).fillMaxHeight().background(if (day == range.end) Color.Transparent else band))
            }
        }
        Box(
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(if (end) scheme.primary else Color.Transparent)
                .then(if (day == today && !end) Modifier.border(1.dp, scheme.primary, CircleShape) else Modifier)
                .clickable(enabled = day >= today, role = Role.Button) { onTap(day) }
                .semantics { contentDescription = spoken; selected = end },
            contentAlignment = Alignment.Center,
        ) {
            val ink = when {
                end -> scheme.onPrimary
                day < today -> YurtNetTheme.colors.line2
                range != null && day in range -> scheme.onPrimaryContainer
                else -> scheme.onSurface
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                // Where a new month begins.
                if (day.dayOfMonth == 1) {
                    Text(
                        day.format(rememberDayFormat("LLL")),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 11.sp),
                        color = if (end) ink else scheme.primary,
                    )
                }
                Text(
                    day.dayOfMonth.toString(),
                    style = MaterialTheme.typography.bodyLarge.let { if (day.dayOfMonth == 1) it.copy(lineHeight = 18.sp) else it },
                    fontWeight = if (end || day == today) FontWeight.SemiBold else FontWeight.Normal,
                    color = ink,
                )
            }
        }
    }
}
