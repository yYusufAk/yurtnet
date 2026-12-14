package io.github.yyusufak.yurtnet.ui.home

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.yyusufak.yurtnet.R
import io.github.yyusufak.yurtnet.core.ActiveSession
import io.github.yyusufak.yurtnet.core.PackageType
import io.github.yyusufak.yurtnet.core.QuotaPackage
import io.github.yyusufak.yurtnet.core.formatDuration
import io.github.yyusufak.yurtnet.core.formatMegabytes
import io.github.yyusufak.yurtnet.ui.Route
import io.github.yyusufak.yurtnet.ui.currentLocale
import io.github.yyusufak.yurtnet.ui.durationUnits
import io.github.yyusufak.yurtnet.ui.theme.YurtNetTheme
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.delay

private val NavEntries = listOf(Route.PROFILES, Route.ACTIVITY, Route.QUALITY, Route.SETTINGS)

@Composable
fun HomeScreen(
    state: HomeUiState,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onSelectProfile: (String) -> Unit,
    onNavigate: (Route) -> Unit,
    modifier: Modifier = Modifier,
    onDismissDisclaimer: () -> Unit = {},
    /** Only called after the user confirmed in the dialog. */
    onEndOtherSession: (ActiveSession) -> Unit = {},
    onOpenWifiSettings: () -> Unit = {},
) {
    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Header(state.status, state.busy, onMenu = { onNavigate(Route.MENU) })
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (state.showDisclaimer) DisclaimerCard(onDismissDisclaimer)
            state.lockedProfiles.forEach { LockedBanner(it.alias, onFix = { onNavigate(Route.PROFILES) }) }
            if (state.connectStage == ConnectStage.WAITING_FOR_GSB) JoinWaiting(state.joinHint)
            if (state.message != null) Banner(state.message, state.messageDetail)
            if (state.connectStage == ConnectStage.TIMED_OUT) {
                TextButton(onClick = onOpenWifiSettings) { Text(stringResource(R.string.action_open_wifi_settings)) }
            }
            state.deviceLimit?.let { DeviceLimitCard(it, busy = state.busy, onEnd = onEndOtherSession) }
            if (state.profilesLoadFailed) {
                Text(
                    stringResource(R.string.msg_profiles_load_failed),
                    style = MaterialTheme.typography.bodySmall,
                    color = YurtNetTheme.colors.warn,
                )
            }
            ConnectButton(
                connected = state.status == Status.CONNECTED,
                waiting = state.connectStage == ConnectStage.WAITING_FOR_GSB,
                busy = state.busy,
                // The label follows the status, so the click must too (Kes when connected); a wait is cancelled by connect().
                onClick = if (state.primaryAction == PrimaryAction.DISCONNECT) onDisconnect else onConnect,
            )
            if (state.profilesLoaded) {
                ProfilePicker(state.profiles, state.selectedProfileId, onSelectProfile, onAdd = { onNavigate(Route.PROFILES) })
            }
            QuotaSection(state.quotas, state.updatedAtMs, state.cacheLoaded)
            MenuCard(state.menuLines, onClick = { onNavigate(Route.MENU) })
            NavGrid(onNavigate)
        }
    }
}

@Composable
private fun Header(status: Status, busy: Boolean, onMenu: () -> Unit) {
    val colors = YurtNetTheme.colors
    Column(
        Modifier
            .fillMaxWidth()
            .background(colors.headerBrush)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.app_name),
                    Modifier.clip(RoundedCornerShape(50)).background(colors.headerScrim).padding(horizontal = 12.dp, vertical = 2.dp),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = colors.headerText,
                )
            }
            val menuDescription = stringResource(R.string.nav_menu_description)
            Surface(
                onClick = onMenu,
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.semantics { contentDescription = menuDescription },
            ) {
                Text(
                    stringResource(R.string.nav_menu),
                    Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        StatusStrip(status, busy)
    }
}

@Composable
private fun StatusStrip(status: Status, busy: Boolean) {
    val colors = YurtNetTheme.colors
    val (label, dot) = when {
        status == Status.CONNECTED -> R.string.status_connected to colors.ok
        status == Status.LOGIN_REQUIRED -> R.string.status_login_required to colors.warn
        status == Status.DEVICE_LIMIT -> R.string.status_device_limit to colors.warn
        status == Status.NOT_ON_GSB -> R.string.status_not_on_gsb to colors.bad
        status == Status.SITE_CHANGED -> R.string.status_site_changed to colors.warn
        status == Status.UNREACHABLE -> R.string.status_unreachable to colors.warn
        busy -> R.string.status_checking to colors.warn
        else -> R.string.status_unknown to colors.warn
    }
    Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surface) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(dot))
            Spacer(Modifier.size(8.dp))
            Text(stringResource(label), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
private fun Banner(@StringRes message: Int, detail: String?) {
    val text = stringResource(message)
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, YurtNetTheme.colors.warn),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            if (detail == null) text else stringResource(R.string.msg_detail_format, text, detail),
            Modifier.padding(12.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

/**
 * The account is open on another device. Ending that session is offered, never done by itself: the button only
 * opens a confirmation, and [onEnd] runs after "Kapat ve bağlan".
 */
@Composable
private fun DeviceLimitCard(sessions: List<ActiveSession>, busy: Boolean, onEnd: (ActiveSession) -> Unit) {
    // The session the dialog names: that very one is what "Kapat ve bağlan" ends (never "whatever is first later").
    var confirming by remember { mutableStateOf<ActiveSession?>(null) }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, YurtNetTheme.colors.warn),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(start = 12.dp, top = 12.dp, end = 12.dp, bottom = 4.dp)) {
            if (sessions.isEmpty()) {
                // Nothing the portal listed can be ended; the message alone tells what is going on.
                Text(stringResource(R.string.device_limit_message), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                TextButton(onClick = {}, enabled = false, modifier = Modifier.align(Alignment.End)) {
                    Text(stringResource(R.string.device_limit_end_action))
                }
            }
            // One row per listed session (the portal can list two: another device and this phone's own stale one).
            sessions.forEach { session ->
                Text(
                    stringResource(R.string.device_limit_message_session, DeviceLimitFormat.startLabel(session.startedAt), session.mac),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                TextButton(onClick = { confirming = session }, enabled = !busy, modifier = Modifier.align(Alignment.End)) {
                    Text(stringResource(R.string.device_limit_end_action))
                }
            }
        }
    }
    confirming?.let { target ->
        AlertDialog(
            onDismissRequest = { confirming = null },
            title = { Text(stringResource(R.string.device_limit_confirm_title)) },
            text = {
                // A row without a MAC is identified by its start time instead (no "(MAC )" in the text).
                Text(
                    if (target.mac.isNotBlank()) stringResource(R.string.device_limit_confirm_text, target.mac)
                    else stringResource(R.string.device_limit_confirm_text_no_mac, target.startedAt)
                )
            },
            confirmButton = {
                TextButton(enabled = !busy, onClick = { confirming = null; onEnd(target) }) {
                    Text(stringResource(R.string.device_limit_confirm_yes))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirming = null }) { Text(stringResource(R.string.device_limit_confirm_no)) }
            },
        )
    }
}

/** Stays up until the password is updated (CredentialLock), unlike the transient [Banner]. */
@Composable
private fun LockedBanner(alias: String, onFix: () -> Unit) {
    val unnamed = stringResource(R.string.profile_unnamed)
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, YurtNetTheme.colors.bad),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(start = 12.dp, top = 12.dp, end = 12.dp, bottom = 4.dp)) {
            Text(
                stringResource(R.string.lock_banner, alias.ifBlank { unnamed }),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            TextButton(onClick = onFix, modifier = Modifier.align(Alignment.End)) {
                Text(stringResource(R.string.profile_locked_action))
            }
        }
    }
}

/** First-run notice; dismissed for good with one tap. */
@Composable
private fun DisclaimerCard(onDismiss: () -> Unit) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(14.dp),
    ) {
        Row(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.disclaimer_text), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.disclaimer_ok)) }
        }
    }
}

@Composable
private fun ConnectButton(connected: Boolean, waiting: Boolean, busy: Boolean, onClick: () -> Unit) {
    val colors = YurtNetTheme.colors
    // While waiting for GSBWIFI the same button cancels the wait.
    val label = stringResource(
        when {
            waiting -> R.string.action_cancel
            connected -> R.string.action_disconnect
            else -> R.string.action_connect
        },
    )
    Box(Modifier.size(168.dp), contentAlignment = Alignment.Center) {
        Surface(
            onClick = onClick,
            enabled = !busy,
            shape = CircleShape,
            color = if (connected) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.primaryContainer,
            contentColor = if (connected) colors.bad else MaterialTheme.colorScheme.onPrimaryContainer,
            border = if (connected) BorderStroke(3.dp, colors.bad) else null,
            shadowElevation = 6.dp,
            modifier = Modifier.size(156.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(label, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            }
        }
        if (busy || waiting) CircularProgressIndicator(Modifier.size(168.dp), color = colors.ok, strokeWidth = 4.dp)
    }
}

/** Minimal status line + hint while the one-tap connect waits for the user to join GSBWIFI (visual design comes later). */
@Composable
private fun JoinWaiting(@StringRes hint: Int?) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            stringResource(R.string.join_waiting),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
        )
        if (hint != null) {
            Text(
                stringResource(hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun ProfilePicker(
    profiles: List<ProfileChoice>,
    selectedId: String?,
    onSelect: (String) -> Unit,
    onAdd: () -> Unit,
) {
    if (profiles.isEmpty()) {
        TextButton(onClick = onAdd) { Text(stringResource(R.string.profile_none)) }
        return
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            stringResource(R.string.profile_label),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val unnamed = stringResource(R.string.profile_unnamed)
            profiles.forEach { choice ->
                val selected = choice.id == selectedId
                FilterChip(
                    selected = selected,
                    onClick = { onSelect(choice.id) },
                    label = { Text(choice.alias.ifBlank { unnamed }) },
                    leadingIcon = if (selected) {
                        { Icon(Icons.Filled.Check, contentDescription = null, Modifier.size(FilterChipDefaults.IconSize)) }
                    } else {
                        null
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ),
                )
            }
        }
    }
}

@Composable
private fun QuotaSection(quotas: List<QuotaPackage>, updatedAtMs: Long?, cacheLoaded: Boolean) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (quotas.isEmpty() && cacheLoaded) {
            Text(
                stringResource(R.string.quota_empty),
                Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
        }
        quotas.forEach { QuotaCard(it) }
        if (updatedAtMs != null) UpdatedLine(updatedAtMs)
    }
}

@Composable
private fun QuotaCard(quota: QuotaPackage) {
    val colors = YurtNetTheme.colors
    val title = stringResource(
        when (quota.type) {
            PackageType.TOTAL -> R.string.quota_title_total
            PackageType.SOCIAL_MEDIA -> R.string.quota_title_social
            PackageType.OTHER -> R.string.quota_title_other
        },
    )
    val fraction = if (quota.totalMb > 0) (quota.remainingMb / quota.totalMb).toFloat().coerceIn(0f, 1f) else 0f
    val locale = currentLocale()
    val dateFormat = remember(locale) { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale) }
    val remaining = stringResource(R.string.quota_remaining_of, formatMegabytes(quota.remainingMb, locale), formatMegabytes(quota.totalMb, locale))
    val ends = stringResource(R.string.quota_ends, dateFormat.format(quota.end), formatDuration(quota.remainingTimeSec, durationUnits()))
    val description = stringResource(R.string.quota_progress_description, remaining, (fraction * 100).toInt())
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(remaining, style = MaterialTheme.typography.headlineSmall)
            LinearProgressIndicator(
                progress = { fraction },
                modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).semantics { contentDescription = description },
                color = if (fraction < 0.1f) colors.bad else colors.ok,
                trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
            )
            Text(ends, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** The only part of the screen that re-reads the clock, so its 30 s tick recomposes just this line. */
@Composable
private fun UpdatedLine(updatedAtMs: Long) {
    val now by rememberNowMs()
    val seconds = ((now - updatedAtMs) / 1000).coerceAtLeast(0)
    Text(
        if (seconds < 60) {
            stringResource(R.string.updated_just_now)
        } else {
            stringResource(R.string.updated_ago, formatDuration(seconds, durationUnits()))
        },
        Modifier.fillMaxWidth(),
        textAlign = TextAlign.Center,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onBackground,
    )
}

@Composable
private fun rememberNowMs(): State<Long> = produceState(System.currentTimeMillis()) {
    while (true) {
        delay(30_000)
        value = System.currentTimeMillis()
    }
}

@Composable
private fun NavGrid(onNavigate: (Route) -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        NavEntries.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { route ->
                    Card(
                        onClick = { onNavigate(route) },
                        modifier = Modifier.weight(1f),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Text(
                            stringResource(route.title),
                            Modifier.fillMaxWidth().padding(vertical = 18.dp, horizontal = 8.dp),
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.titleSmall,
                        )
                    }
                }
            }
        }
    }
}

/** Today's dinner (first two items) or "Menü yok"; opens the meal menu. Keeps its height while the lookup runs. */
@Composable
private fun MenuCard(lines: List<String>?, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(14.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.home_menu_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            when {
                lines == null -> Text(" ", style = MaterialTheme.typography.bodyMedium)
                lines.isEmpty() -> Text(stringResource(R.string.home_menu_none), style = MaterialTheme.typography.bodyMedium)
                else -> lines.forEach {
                    Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
