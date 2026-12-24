package io.github.yyusufak.yurtnet.ui.leave

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.autofill.AutofillManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.yyusufak.yurtnet.R
import io.github.yyusufak.yurtnet.core.Leave
import io.github.yyusufak.yurtnet.core.LeaveDates
import io.github.yyusufak.yurtnet.core.LeaveDays
import io.github.yyusufak.yurtnet.core.LeaveMode
import io.github.yyusufak.yurtnet.core.LeavePick
import io.github.yyusufak.yurtnet.core.LeaveRange
import io.github.yyusufak.yurtnet.core.LeaveStatus
import io.github.yyusufak.yurtnet.data.LeaveProfile
import io.github.yyusufak.yurtnet.ui.YurtIcons
import io.github.yyusufak.yurtnet.ui.components.GroupCard
import io.github.yyusufak.yurtnet.ui.components.PillButton
import io.github.yyusufak.yurtnet.ui.components.PillKind
import io.github.yyusufak.yurtnet.ui.components.RowDivider
import io.github.yyusufak.yurtnet.ui.components.SectionLabel
import io.github.yyusufak.yurtnet.ui.components.SegmentedChoice
import io.github.yyusufak.yurtnet.ui.components.SubScreen
import io.github.yyusufak.yurtnet.ui.components.YCard
import io.github.yyusufak.yurtnet.ui.theme.YurtNetTheme
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** "Yurt izni": pick a saved place, pick the days, check the summary, send. */
@Composable
fun LeaveScreen(state: LeaveUiState, vm: LeaveViewModel, onBack: () -> Unit, modifier: Modifier = Modifier) {
    // Null: closed. Empty: a new profile. Otherwise the id of the one being changed.
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    val url = state.signInUrl
    if (url != null) {
        LeaveSignIn(url, vm::onSignInToken, { editing = null; vm.closeSignIn() }, modifier)
        return
    }
    if (editing != null && state.signIn == SignIn.IN) {
        LeaveEditor(
            profile = state.profiles.firstOrNull { it.id == editing },
            state = state,
            onSave = vm::saveProfile,
            onDelete = vm::deleteProfile,
            onLoadCities = vm::loadCities,
            onAddAddress = vm::addAddress,
            onClose = { editing = null },
            modifier = modifier,
        )
        return
    }
    SubScreen(
        R.string.leave_title,
        onBack,
        modifier,
        trailing = {
            when {
                state.loading || state.busy -> CircularProgressIndicator(Modifier.padding(end = 8.dp).size(22.dp), strokeWidth = 2.dp)
                state.signIn == SignIn.IN -> IconButton(onClick = vm::refresh) {
                    Icon(YurtIcons.Refresh, contentDescription = stringResource(R.string.leave_refresh), Modifier.size(22.dp))
                }
            }
        },
    ) {
        when (state.signIn) {
            SignIn.UNKNOWN -> Unit
            SignIn.OUT, SignIn.EXPIRED -> {
                if (state.profiles.isEmpty() || state.canFinishSignIn) SignedOut(state, vm::startSignIn, vm::startSignInAgain)
                else SignInLine(state, vm::startSignIn)
                // The addresses are at GSB, so changing a place signs in first and then opens the editor.
                if (state.profiles.isNotEmpty()) Form(state, vm) { editing = it; vm.startSignIn() }
            }
            SignIn.IN -> if (state.inDorm == false) NoDorm(state) else Form(state, vm) { editing = it }
        }
        if (state.signIn == SignIn.IN) SessionLine(vm::signOut)
        Text(
            stringResource(R.string.leave_disclaimer),
            Modifier.padding(horizontal = 4.dp),
            style = MaterialTheme.typography.bodySmall,
            color = YurtNetTheme.colors.text3,
        )
    }
    state.draft?.let { ConfirmDialog(it, vm::confirm, vm::dismissDraft) }
}

@Composable
private fun SignedOut(state: LeaveUiState, onSignIn: () -> Unit, onSignInAgain: () -> Unit) {
    val (title, text) = when {
        state.canFinishSignIn -> R.string.leave_unanswered_title to R.string.leave_unanswered_text
        state.signIn == SignIn.EXPIRED -> R.string.leave_expired_title to R.string.leave_expired_text
        else -> R.string.leave_intro_title to R.string.leave_intro_text
    }
    YCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Tile(YurtIcons.Suitcase)
            Text(
                stringResource(title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                stringResource(text),
                style = MaterialTheme.typography.bodyMedium,
                color = YurtNetTheme.colors.text2,
            )
            if (state.busy) {
                Waiting()
            } else {
                PillButton(
                    stringResource(if (state.canFinishSignIn) R.string.leave_retry else R.string.leave_sign_in),
                    onSignIn, Modifier.fillMaxWidth(), height = 52.dp,
                )
                if (state.canFinishSignIn) {
                    TextButton(onClick = onSignInAgain, Modifier.fillMaxWidth()) { Text(stringResource(R.string.leave_sign_in_again), color = Color.Unspecified) }
                }
            }
            if (state.profiles.isEmpty()) state.message?.let { MessageLine(it) } // otherwise the form shows it
            AutofillHint()
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(YurtIcons.Lock, contentDescription = null, Modifier.size(16.dp), tint = YurtNetTheme.colors.text3)
                Text(stringResource(R.string.leave_sign_in_privacy), style = MaterialTheme.typography.bodySmall, color = YurtNetTheme.colors.text3)
            }
        }
    }
}

/** With saved places the form comes first; the sign-in is asked for when it is needed. */
@Composable
private fun SignInLine(state: LeaveUiState, onSignIn: () -> Unit) {
    YCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (state.busy) {
                Waiting()
            } else {
                Text(stringResource(R.string.leave_form_first), style = MaterialTheme.typography.bodyMedium, color = YurtNetTheme.colors.text2)
                TextButton(onClick = onSignIn, contentPadding = PaddingValues(0.dp)) { Text(stringResource(R.string.leave_sign_in_now), color = Color.Unspecified) }
                AutofillHint()
            }
        }
    }
}

@Composable
private fun Waiting() {
    Row(Modifier.heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
        Text(stringResource(R.string.leave_waiting), style = MaterialTheme.typography.bodyMedium)
    }
}

/** Offers the phone's own password manager while none is chosen. The app has no part in what it stores or fills. */
@Composable
private fun AutofillHint() {
    val context = LocalContext.current
    var off by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        val manager = context.getSystemService(AutofillManager::class.java)
        off = manager != null && manager.isAutofillSupported && !manager.isEnabled
        onPauseOrDispose { }
    }
    if (!off) return
    Text(stringResource(R.string.leave_autofill), style = MaterialTheme.typography.bodySmall, color = YurtNetTheme.colors.text2)
    TextButton(
        onClick = {
            val pick = Intent(Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE, Uri.parse("package:com.google.android.gms"))
            runCatching { context.startActivity(pick) }.onFailure { runCatching { context.startActivity(Intent(Settings.ACTION_SETTINGS)) } }
        },
        contentPadding = PaddingValues(0.dp),
    ) { Text(stringResource(R.string.leave_autofill_open), color = Color.Unspecified) }
}

@Composable
private fun NoDorm(state: LeaveUiState) {
    YCard(Modifier.fillMaxWidth()) {
        Text(
            state.studentMessage ?: stringResource(R.string.leave_no_dorm),
            Modifier.padding(20.dp),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun ColumnScope.Form(state: LeaveUiState, vm: LeaveViewModel, onEdit: (String) -> Unit) {
    state.leaveDays?.let { DaysCard(it) }

    val (current, past) = remember(state.leaves, state.today) { state.leaves.partition { it.isCurrent(state.today) } }
    // What came of a cancellation is said next to the list, not down by the "İzin iste" button.
    var fromList by rememberSaveable { mutableStateOf(false) }
    if (current.isNotEmpty()) {
        SectionLabel(stringResource(R.string.leave_mine))
        LeaveList(
            current.sortedBy { it.range.start },
            state.today,
            onCancel = { fromList = true; vm.cancel(it) },
            onEnd = { fromList = true; vm.end(it) },
        )
    }
    if (fromList) state.message?.let { MessageLine(it) }

    SectionLabel(stringResource(R.string.leave_where))
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        for (p in state.profiles) ProfileTile(p, p.id == state.selectedId) { vm.select(p.id) }
        NewTile { onEdit("") }
    }
    state.selected?.let { ProfileDetails(it) { onEdit(it.id) } }

    SectionLabel(stringResource(R.string.leave_when))
    LeaveModeChoice(state.mode, vm::setMode)
    when (state.mode) {
        LeaveMode.WEEKEND -> Unit
        LeaveMode.DAYS -> DayStepper(state.days, vm::setDays)
        LeaveMode.DATES -> LeaveCalendar(state.pick, state.today, vm::tapDay)
    }
    RangeCard(state.range, state.pick, state.today)

    PillButton(
        stringResource(if (state.busy && state.signIn == SignIn.IN) R.string.leave_sending else R.string.leave_ask),
        { fromList = false; if (state.profiles.isEmpty()) onEdit("") else vm.ask() },
        Modifier.fillMaxWidth(),
        enabled = !state.busy && !state.canFinishSignIn,
        height = 52.dp,
    )
    if (!fromList) state.message?.let { MessageLine(it) }

    if (past.isNotEmpty()) {
        var all by rememberSaveable { mutableStateOf(false) }
        SectionLabel(stringResource(R.string.leave_past))
        LeaveList(if (all) past else past.take(PAST_ROWS), state.today, onCancel = {}, onEnd = {})
        if (past.size > PAST_ROWS) {
            TextButton(onClick = { all = !all }) {
                Text(stringResource(if (all) R.string.leave_past_less else R.string.leave_past_all, past.size), color = Color.Unspecified)
            }
        }
    }
}

private const val PAST_ROWS = 3

@Composable
private fun LeaveList(leaves: List<Leave>, today: LocalDate, onCancel: (Leave) -> Unit, onEnd: (Leave) -> Unit) {
    GroupCard {
        leaves.forEachIndexed { i, leave ->
            if (i > 0) RowDivider()
            key(leave.requestId ?: i) { LeaveRow(leave, today, onCancel, onEnd) }
        }
    }
}

@Composable
private fun DaysCard(days: LeaveDays) {
    val colors = YurtNetTheme.colors
    YCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.leave_days_left), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = colors.text2)
                Text(
                    stringResource(R.string.leave_days_count, (days.total - days.used).coerceAtLeast(0)),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            LinearProgressIndicator(
                progress = { if (days.total > 0) (days.used.toFloat() / days.total).coerceIn(0f, 1f) else 0f },
                Modifier.fillMaxWidth().height(8.dp),
                color = MaterialTheme.colorScheme.primary,
                trackColor = colors.track,
                gapSize = 0.dp,
                drawStopIndicator = {},
            )
            Text(stringResource(R.string.leave_days_used, days.used, days.total), style = MaterialTheme.typography.bodySmall, color = colors.text2)
            Text(stringResource(R.string.leave_days_free), style = MaterialTheme.typography.bodySmall, color = colors.text3)
        }
    }
}

@Composable
private fun Tile(icon: ImageVector, on: Boolean = true) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (on) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
        contentColor = if (on) MaterialTheme.colorScheme.onPrimaryContainer else YurtNetTheme.colors.text2,
        modifier = Modifier.size(40.dp),
    ) { Icon(icon, contentDescription = null, Modifier.padding(10.dp)) }
}

@Composable
private fun ProfileTile(profile: LeaveProfile, on: Boolean, onClick: () -> Unit) {
    PlaceTile(YurtIcons.Home, profile.name, on, onClick)
}

@Composable
private fun NewTile(onClick: () -> Unit) = PlaceTile(YurtIcons.Plus, stringResource(R.string.leave_new_tile), false, onClick)

@Composable
private fun PlaceTile(icon: ImageVector, name: String, on: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        color = scheme.surface,
        border = if (on) BorderStroke(2.dp, scheme.primary) else BorderStroke(1.dp, YurtNetTheme.colors.line),
        modifier = Modifier.width(112.dp).semantics { selected = on },
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Tile(icon, on)
            Text(name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ProfileDetails(profile: LeaveProfile, onEdit: () -> Unit) {
    val colors = YurtNetTheme.colors
    YCard(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(profile.address, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text("${profile.phone} · ${profile.note}", style = MaterialTheme.typography.bodySmall, color = colors.text2, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = onEdit) {
                Icon(YurtIcons.Pencil, contentDescription = stringResource(R.string.leave_profile_edit), Modifier.size(20.dp), tint = colors.text2)
            }
        }
    }
}

@Composable
internal fun LeaveModeChoice(mode: LeaveMode, onSelect: (LeaveMode) -> Unit) = SegmentedChoice(
    listOf(LeaveMode.WEEKEND to R.string.leave_mode_weekend, LeaveMode.DAYS to R.string.leave_mode_days, LeaveMode.DATES to R.string.leave_mode_dates),
    mode,
    onSelect,
)

@Composable
internal fun DayStepper(days: Int, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Step("−", R.string.leave_days_less, days > LeaveDates.MIN_DAYS) { onChange(days - 1) }
        Text(
            stringResource(R.string.leave_days_count, days),
            Modifier.width(120.dp),
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        Step("+", R.string.leave_days_more, days < LeaveDates.MAX_DAYS) { onChange(days + 1) }
    }
}

@Composable
private fun Step(sign: String, label: Int, enabled: Boolean, onClick: () -> Unit) {
    val description = stringResource(label)
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface,
        contentColor = if (enabled) MaterialTheme.colorScheme.onSurface else YurtNetTheme.colors.text3,
        border = BorderStroke(1.dp, YurtNetTheme.colors.line2),
        modifier = Modifier.size(48.dp).semantics { contentDescription = description },
    ) { Box(contentAlignment = Alignment.Center) { Text(sign, style = MaterialTheme.typography.titleLarge) } }
}

/** The dates in words: when it starts, whether today counts, and the day the student must be back. */
@Composable
private fun RangeCard(range: LeaveRange?, pick: LeavePick, today: LocalDate) {
    YCard(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Tile(YurtIcons.Calendar)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (range == null) {
                    // Says which of the two taps comes next.
                    val start = pick.start
                    if (start == null) {
                        Text(stringResource(R.string.leave_pick_start), style = MaterialTheme.typography.titleSmall)
                    } else {
                        Text(stringResource(R.string.leave_pick_from, start.format(rememberDayFormat())), style = MaterialTheme.typography.titleSmall)
                        Text(stringResource(R.string.leave_pick_end), style = MaterialTheme.typography.bodySmall, color = YurtNetTheme.colors.text2)
                    }
                } else {
                    val day = rememberDayFormat()
                    Text("${range.start.format(day)} → ${range.end.format(day)}", style = MaterialTheme.typography.titleSmall)
                    Text(rangeNote(range, today), style = MaterialTheme.typography.bodySmall, color = YurtNetTheme.colors.text2)
                }
            }
        }
    }
}

@Composable
private fun rangeNote(range: LeaveRange, today: LocalDate): String {
    val back = stringResource(R.string.leave_back_on, range.end.format(rememberDayFormat("d MMMM")))
    val length = stringResource(R.string.leave_length, range.days, range.nights)
    return listOfNotNull(length, if (today in range) stringResource(R.string.leave_today_included) else null, back).joinToString(" ")
}

@Composable
internal fun rememberDayFormat(pattern: String = "d MMMM EEEE"): DateTimeFormatter {
    val locale = LocalConfiguration.current.locales[0]
    return remember(locale, pattern) { DateTimeFormatter.ofPattern(pattern, locale) }
}

@Composable
private fun LeaveRow(leave: Leave, today: LocalDate, onCancel: (Leave) -> Unit, onEnd: (Leave) -> Unit) {
    val colors = YurtNetTheme.colors
    var asking by rememberSaveable { mutableStateOf(false) }
    val (label, color) = when (leave.status) {
        LeaveStatus.PENDING -> R.string.leave_status_pending to colors.warn
        LeaveStatus.APPROVED -> R.string.leave_status_approved to colors.primaryText
        LeaveStatus.REJECTED -> R.string.leave_status_rejected to colors.bad
        LeaveStatus.CANCELLED -> R.string.leave_status_cancelled to colors.text3
    }
    val day = rememberDayFormat("d MMM")
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("${leave.range.start.format(day)} – ${leave.range.end.format(day)}", style = MaterialTheme.typography.titleSmall)
            Text(stringResource(label), style = MaterialTheme.typography.bodySmall, color = color, fontWeight = FontWeight.SemiBold)
        }
        if (leave.canCancel() || leave.canEnd(today)) {
            TextButton(onClick = { asking = true }) {
                Text(stringResource(if (leave.canCancel()) R.string.leave_cancel else R.string.leave_end), color = colors.bad)
            }
        }
    }
    if (asking) {
        val cancel = leave.canCancel()
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text(stringResource(if (cancel) R.string.leave_cancel_title else R.string.leave_end_title)) },
            text = { Text(stringResource(if (cancel) R.string.leave_cancel_text else R.string.leave_end_text)) },
            confirmButton = {
                TextButton(onClick = { asking = false; if (cancel) onCancel(leave) else onEnd(leave) }) {
                    Text(stringResource(if (cancel) R.string.leave_cancel else R.string.leave_end), color = colors.bad)
                }
            },
            dismissButton = { TextButton(onClick = { asking = false }) { Text(stringResource(R.string.leave_keep)) } },
        )
    }
}

@Composable
private fun ConfirmDialog(draft: LeaveDraft, onSend: () -> Unit, onDismiss: () -> Unit) {
    val day = rememberDayFormat()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.leave_confirm_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Fact(R.string.leave_confirm_start, draft.range.start.format(day))
                Fact(R.string.leave_confirm_end, draft.range.end.format(day))
                Fact(R.string.leave_profile_address, draft.profile.address)
                Fact(R.string.leave_profile_phone, draft.profile.phone)
                Fact(R.string.leave_profile_note, draft.profile.note)
                if (draft.overlaps) Text(stringResource(R.string.leave_overlap), style = MaterialTheme.typography.bodySmall, color = YurtNetTheme.colors.warn)
            }
        },
        confirmButton = { TextButton(onClick = onSend) { Text(stringResource(R.string.leave_send), fontWeight = FontWeight.SemiBold) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun Fact(label: Int, value: String) = Column {
    Text(stringResource(label), style = MaterialTheme.typography.bodySmall, color = YurtNetTheme.colors.text2)
    Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
}

@Composable
internal fun MessageLine(message: LeaveMessage) {
    val text = stringResource(message.text)
    Text(
        if (message.detail == null) text else stringResource(R.string.msg_detail_format, text, message.detail),
        style = MaterialTheme.typography.bodyMedium,
        color = if (message.good) YurtNetTheme.colors.primaryText else YurtNetTheme.colors.bad,
    )
}

@Composable
private fun SessionLine(onSignOut: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(R.string.leave_session_open),
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = YurtNetTheme.colors.text2,
        )
        TextButton(onClick = onSignOut) { Text(stringResource(R.string.leave_sign_out), color = Color.Unspecified) }
    }
}
