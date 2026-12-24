package io.github.yyusufak.yurtnet.ui.home

import android.content.Intent
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.compose.ui.platform.LocalContext
import io.github.yyusufak.yurtnet.net.NetworkBlocker
import io.github.yyusufak.yurtnet.ui.settings.UpdateUiState
import io.github.yyusufak.yurtnet.ui.startSafely
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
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
import io.github.yyusufak.yurtnet.ui.YurtIcons
import io.github.yyusufak.yurtnet.ui.components.PillButton
import io.github.yyusufak.yurtnet.ui.components.PillKind
import io.github.yyusufak.yurtnet.ui.components.YCard
import io.github.yyusufak.yurtnet.ui.currentLocale
import io.github.yyusufak.yurtnet.ui.durationUnits
import io.github.yyusufak.yurtnet.ui.theme.YurtNetTheme
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.delay

@Composable
fun HomeScreen(
    state: HomeUiState,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onSelectProfile: (String) -> Unit,
    onNavigate: (Route) -> Unit,
    modifier: Modifier = Modifier,
    onDismissDisclaimer: () -> Unit = {},
    /** The star card: "Yıldız ver" (opens GitHub) and "Şimdi değil". */
    onStar: () -> Unit = {},
    onStarLater: () -> Unit = {},
    /** Only called after the user confirmed in the dialog. */
    onEndOtherSession: (ActiveSession) -> Unit = {},
    onOpenWifiSettings: () -> Unit = {},
    /** The refresh chip of the quota card: reads the portal again. */
    onRefresh: () -> Unit = {},
    /** Login time of the open session when the activity list has told us (else the card just says GSBWIFI). */
    connectedSince: LocalDateTime? = null,
    /** Median probe latency of the last 24 h, if any was recorded. */
    latencyMs: Int? = null,
    /** Phone settings that may keep the login page from opening; shown while not connected. */
    blockers: Set<NetworkBlocker> = emptySet(),
    /** The newer version a check found ("1.0.8"), how far its update is, and the card's buttons. */
    newVersion: String? = null,
    update: UpdateUiState = UpdateUiState.Idle,
    onUpdate: () -> Unit = {},
    onDownloadUpdate: () -> Unit = {},
) {
    Column(
        modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        TopBar(state, onSelectProfile, onManageProfiles = { onNavigate(Route.PROFILES) })
        if (state.showDisclaimer) DisclaimerCard(onDismissDisclaimer)
        state.lockedProfiles.forEach { LockedBanner(it.alias, onFix = { onNavigate(Route.PROFILES) }) }
        if (state.connectStage == ConnectStage.WAITING_FOR_GSB) JoinWaiting(state.joinHint)
        if (state.message != null) Banner(state.message, state.messageDetail)
        if (state.connectStage == ConnectStage.TIMED_OUT) {
            TextButton(onClick = onOpenWifiSettings) { Text(stringResource(R.string.action_open_wifi_settings)) }
        }
        if (state.status != Status.CONNECTED) blockers.forEach { BlockerCard(it) }
        state.deviceLimit?.let { DeviceLimitCard(it, busy = state.busy, onEnd = onEndOtherSession) }
        if (state.profilesLoadFailed) {
            Text(stringResource(R.string.msg_profiles_load_failed), style = MaterialTheme.typography.bodySmall, color = YurtNetTheme.colors.warn)
        }
        StatusCard(
            state = state,
            connectedSince = connectedSince,
            onConnect = onConnect,
            onDisconnect = onDisconnect,
            onSpeedTest = { onNavigate(Route.SPEED) },
        )
        if (newVersion != null) UpdateCard(newVersion, update, onUpdate, onDownloadUpdate)
        QuotaCard(state.quotas, state.updatedAtMs, state.cacheLoaded, busy = state.busy, onRefresh = onRefresh)
        MealRow(state.menuLines, state.menuBreakfast, state.menuFavorite, onClick = { onNavigate(Route.MENU) })
        if (state.showStar && state.status == Status.CONNECTED && newVersion == null) StarCard(onStar, onStarLater)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ShortcutTile(
                label = stringResource(R.string.home_latency_label),
                value = latencyMs?.let { stringResource(R.string.home_latency_value, it) } ?: stringResource(R.string.home_latency_none),
                modifier = Modifier.weight(1f),
                onClick = { onNavigate(Route.QUALITY) },
            )
            ShortcutTile(
                label = stringResource(R.string.nav_activity),
                value = stringResource(R.string.home_activity_value),
                modifier = Modifier.weight(1f),
                onClick = { onNavigate(Route.ACTIVITY) },
            )
        }
    }
}

@Composable
private fun TopBar(state: HomeUiState, onSelect: (String) -> Unit, onManageProfiles: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(R.string.app_name),
            Modifier.weight(1f),
            style = MaterialTheme.typography.headlineMedium,
        )
        if (state.profilesLoaded) ProfileButton(state.profiles, state.selectedProfileId, onSelect, onManageProfiles)
    }
}

/**
 * The profile in the top right. With several profiles it opens a menu to switch (the same switch as before: log out
 * of the old one, log in with the new one) and a way to the profile list; with one or none it goes straight there.
 */
@Composable
private fun ProfileButton(profiles: List<ProfileChoice>, selectedId: String?, onSelect: (String) -> Unit, onManage: () -> Unit) {
    val colors = YurtNetTheme.colors
    var open by remember { mutableStateOf(false) }
    val unnamed = stringResource(R.string.profile_unnamed)
    val selected = profiles.firstOrNull { it.id == selectedId } ?: profiles.firstOrNull()
    val description = stringResource(R.string.home_profile_button)
    Box {
        Surface(
            onClick = { if (profiles.size > 1) open = true else onManage() },
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, colors.line),
            modifier = Modifier.heightIn(min = 44.dp).semantics { contentDescription = description },
        ) {
            Row(
                Modifier.padding(start = 4.dp, end = 10.dp, top = 5.dp, bottom = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (selected == null) {
                    Text(stringResource(R.string.profile_none), Modifier.padding(start = 10.dp), style = MaterialTheme.typography.labelLarge)
                } else {
                    val name = selected.alias.ifBlank { unnamed }
                    Avatar(name, 34)
                    Text(name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 140.dp))
                    Icon(YurtIcons.ChevronDown, contentDescription = null, Modifier.size(18.dp), tint = colors.text2)
                }
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            profiles.forEach { choice ->
                val name = choice.alias.ifBlank { unnamed }
                DropdownMenuItem(
                    text = { Text(name) },
                    leadingIcon = { Avatar(name, 28) },
                    trailingIcon = if (choice.id == selected?.id) {
                        { Icon(Icons.Filled.Check, contentDescription = null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary) }
                    } else {
                        null
                    },
                    onClick = {
                        open = false
                        if (choice.id != selected?.id) onSelect(choice.id)
                    },
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.home_manage_profiles), color = colors.primaryText) },
                onClick = {
                    open = false
                    onManage()
                },
            )
        }
    }
}

@Composable
private fun Avatar(name: String, size: Int) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = Modifier.size(size.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(name.take(1).uppercase(), fontSize = (size * 0.41f).sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** What the connection is, at a glance, with the one action that fits: Bağlan, or Bağlantıyı kes and Hız testi. */
@Composable
private fun StatusCard(
    state: HomeUiState,
    connectedSince: LocalDateTime?,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onSpeedTest: () -> Unit,
) {
    val colors = YurtNetTheme.colors
    val scheme = MaterialTheme.colorScheme
    val connected = state.status == Status.CONNECTED
    val waiting = state.connectStage == ConnectStage.WAITING_FOR_GSB
    val title = stringResource(
        when {
            connected -> R.string.status_connected
            state.status == Status.LOGIN_REQUIRED -> R.string.status_disconnected
            state.status == Status.DEVICE_LIMIT -> R.string.status_device_limit
            state.status == Status.NOT_ON_GSB -> R.string.status_not_on_gsb
            state.status == Status.SITE_CHANGED -> R.string.status_site_changed
            state.status == Status.UNREACHABLE -> R.string.status_unreachable
            state.busy -> R.string.status_checking
            else -> R.string.status_unknown
        },
    )
    val alias = state.profiles.firstOrNull { it.id == state.selectedProfileId }?.alias?.ifBlank { null }
    val subtitle: String? = when {
        connected && connectedSince != null -> stringResource(R.string.home_connected_since, connectedSince.format(DateTimeFormatter.ofPattern("HH:mm")))
        connected -> stringResource(R.string.home_network_name)
        state.status == Status.LOGIN_REQUIRED && alias != null -> stringResource(R.string.home_login_as, alias)
        else -> null
    }
    val container = if (connected) scheme.primaryContainer else scheme.surface
    val onContainer = if (connected) scheme.onPrimaryContainer else scheme.onSurface
    YCard(Modifier.fillMaxWidth(), color = container, borderColor = if (connected) container else colors.line) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Surface(
                    shape = CircleShape,
                    color = if (connected) scheme.primary else scheme.surfaceVariant,
                    contentColor = if (connected) scheme.onPrimary else colors.text2,
                    modifier = Modifier.size(52.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (state.busy || waiting) {
                            CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp, color = LocalContentColorOrPrimary())
                        } else {
                            Icon(if (connected) YurtIcons.Wifi else YurtIcons.WifiOff, contentDescription = null, Modifier.size(26.dp))
                        }
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(title, style = MaterialTheme.typography.headlineMedium, color = onContainer)
                    if (subtitle != null) {
                        Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = if (connected) onContainer.copy(alpha = 0.85f) else colors.text2)
                    }
                }
            }
            if (connected && !waiting) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PillButton(stringResource(R.string.action_disconnect_long), onDisconnect, Modifier.weight(1f), kind = PillKind.DANGER, enabled = !state.busy)
                    PillButton(stringResource(R.string.speed_title), onSpeedTest, Modifier.weight(1f), kind = PillKind.SURFACE)
                }
            } else {
                // While waiting for GSBWIFI the same button cancels the wait (connect() handles the second tap).
                PillButton(
                    stringResource(if (waiting) R.string.action_cancel else R.string.action_connect),
                    onConnect,
                    Modifier.fillMaxWidth(),
                    kind = if (waiting) PillKind.OUTLINE else PillKind.PRIMARY,
                    enabled = waiting || !state.busy,
                    height = 52.dp,
                )
            }
        }
    }
}

@Composable
private fun LocalContentColorOrPrimary(): Color = androidx.compose.material3.LocalContentColor.current

/** Both quota bars in one card; the bar colours tell them apart (total accent, social blue). */
@Composable
private fun QuotaCard(quotas: List<QuotaPackage>, updatedAtMs: Long?, cacheLoaded: Boolean, busy: Boolean, onRefresh: () -> Unit) {
    val colors = YurtNetTheme.colors
    YCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.quota_card_title), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                RefreshChip(updatedAtMs, enabled = !busy, onClick = onRefresh)
            }
            if (quotas.isEmpty() && cacheLoaded) {
                Text(stringResource(R.string.quota_empty), style = MaterialTheme.typography.bodyMedium, color = colors.text2)
            }
            // Total first, then social media, then anything else.
            quotas.sortedBy { it.type.ordinal.let { o -> if (it.type == PackageType.TOTAL) -1 else o } }.forEach { QuotaBar(it) }
            // One date for the card: the total package's if there is one (the packages end together in practice).
            val ends = quotas.firstOrNull { it.type == PackageType.TOTAL } ?: quotas.firstOrNull()
            if (ends != null) {
                val locale = currentLocale()
                val dateFormat = remember(locale) { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale) }
                androidx.compose.material3.HorizontalDivider(color = colors.line)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(YurtIcons.Calendar, contentDescription = null, Modifier.size(16.dp), tint = colors.text2)
                    Text(
                        stringResource(R.string.quota_ends, dateFormat.format(ends.end), formatDuration(ends.remainingTimeSec, durationUnits())),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.text2,
                    )
                }
            }
        }
    }
}

@Composable
private fun QuotaBar(quota: QuotaPackage) {
    val colors = YurtNetTheme.colors
    val title = stringResource(
        when (quota.type) {
            PackageType.TOTAL -> R.string.quota_label_total
            PackageType.SOCIAL_MEDIA -> R.string.quota_label_social
            PackageType.OTHER -> R.string.quota_title_other
        },
    )
    val fraction = if (quota.totalMb > 0) (quota.remainingMb / quota.totalMb).toFloat().coerceIn(0f, 1f) else 0f
    val locale = currentLocale()
    val remaining = formatMegabytes(quota.remainingMb, locale)
    val total = formatMegabytes(quota.totalMb, locale)
    val description = stringResource(R.string.quota_progress_description, stringResource(R.string.quota_remaining_of, remaining, total), (fraction * 100).toInt())
    val barColor = when {
        fraction < 0.1f -> colors.bad
        quota.type == PackageType.SOCIAL_MEDIA -> colors.social
        else -> MaterialTheme.colorScheme.primary
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = colors.text2)
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(remaining, style = MaterialTheme.typography.displaySmall)
                Text(stringResource(R.string.quota_of_total, total), Modifier.padding(bottom = 1.dp), style = MaterialTheme.typography.bodyMedium, color = colors.text2)
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(colors.track)
                .semantics { contentDescription = description },
        ) {
            Box(Modifier.fillMaxWidth(fraction).height(8.dp).clip(RoundedCornerShape(4.dp)).background(barColor))
        }
    }
}

/** "Az önce ⟳": when the numbers were read; tapping reads the portal again. Re-reads the clock only every 30 s. */
@Composable
private fun RefreshChip(updatedAtMs: Long?, enabled: Boolean, onClick: () -> Unit) {
    val now by rememberNowMs()
    val label = if (updatedAtMs == null) {
        null
    } else {
        val seconds = ((now - updatedAtMs) / 1000).coerceAtLeast(0)
        if (seconds < 60) stringResource(R.string.quota_updated_now) else stringResource(R.string.quota_updated_ago, formatDuration(seconds, durationUnits()))
    }
    val description = stringResource(R.string.quota_refresh_description) + ". " + stringResource(R.string.quota_refresh_note)
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(18.dp),
        color = Color.Transparent,
        contentColor = YurtNetTheme.colors.text2,
        modifier = Modifier.heightIn(min = 36.dp).semantics { contentDescription = description },
    ) {
        Row(Modifier.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (label != null) Text(label, style = MaterialTheme.typography.bodySmall)
            Icon(YurtIcons.Refresh, contentDescription = null, Modifier.size(16.dp))
        }
    }
}

@Composable
private fun rememberNowMs(): State<Long> = produceState(System.currentTimeMillis()) {
    while (true) {
        delay(30_000)
        value = System.currentTimeMillis()
    }
}

/** Today's breakfast or dinner (first two items) or "Menü yok"; opens the meal tab. Keeps its height while the lookup runs. */
@Composable
private fun MealRow(lines: List<String>?, breakfast: Boolean, favorite: Boolean, onClick: () -> Unit) {
    val colors = YurtNetTheme.colors
    // A favourite dish today: a bright frame and a small star in the corner, so the dishes keep their full width.
    YCard(
        Modifier.fillMaxWidth(),
        borderColor = if (favorite) FavoriteYellow else colors.line,
        borderWidth = if (favorite) 2.dp else 1.dp,
    ) {
        Surface(onClick = onClick, color = MaterialTheme.colorScheme.surface) {
          Box {
            if (favorite) {
                Icon(
                    Icons.Filled.Star,
                    contentDescription = stringResource(R.string.home_menu_favorite),
                    Modifier.align(Alignment.TopStart).padding(start = 12.dp, top = 9.dp).size(17.dp),
                    tint = FavoriteYellow,
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Surface(shape = RoundedCornerShape(14.dp), color = colors.warnContainer, contentColor = colors.warn, modifier = Modifier.size(44.dp)) {
                    Icon(YurtIcons.Restaurant, contentDescription = null, Modifier.padding(11.dp))
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(stringResource(if (breakfast) R.string.home_menu_title_breakfast else R.string.home_menu_title), style = MaterialTheme.typography.bodySmall, color = colors.text2)
                    when {
                        lines == null -> Text(" ", style = MaterialTheme.typography.bodyMedium)
                        lines.isEmpty() -> Text(stringResource(R.string.home_menu_none), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        else -> lines.forEach {
                            Text(it, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                Icon(YurtIcons.ChevronRight, contentDescription = null, Modifier.size(20.dp), tint = colors.text3)
            }
          }
        }
    }
}

private val FavoriteYellow = Color(0xFFFFC400)

@Composable
private fun ShortcutTile(label: String, value: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    YCard(modifier, radius = 20.dp) {
        Surface(onClick = onClick, color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(label, style = MaterialTheme.typography.bodySmall, color = YurtNetTheme.colors.text2)
                Text(value, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** "Private DNS / a VPN is on and may be why you cannot connect", with a way to the setting. */
@Composable
private fun BlockerCard(blocker: NetworkBlocker) {
    val context = LocalContext.current
    val dns = blocker == NetworkBlocker.PRIVATE_DNS
    val colors = YurtNetTheme.colors
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = colors.warnContainer,
        border = BorderStroke(1.dp, colors.warn),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                stringResource(if (dns) R.string.blocker_dns_title else R.string.blocker_vpn_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                stringResource(if (dns) R.string.blocker_dns_text else R.string.blocker_vpn_text),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            TextButton(
                onClick = {
                    // Private DNS has no public deep link; the network settings are where it lives.
                    val action = if (dns) Settings.ACTION_WIRELESS_SETTINGS else Settings.ACTION_VPN_SETTINGS
                    startSafely(context, listOf(Intent(action), Intent(Settings.ACTION_SETTINGS)), R.string.msg_no_app_settings)
                },
                modifier = Modifier.align(Alignment.End),
            ) {
                Text(stringResource(R.string.blocker_open_settings), color = colors.primaryText, fontWeight = FontWeight.SemiBold)
            }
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

/** A newer version is out: updates from here, and after a failed install also offers the download page. */
@Composable
private fun UpdateCard(version: String, update: UpdateUiState, onUpdate: () -> Unit, onDownload: () -> Unit) {
    val busy = update == UpdateUiState.Running || update == UpdateUiState.Downloading
    YCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.update_card_title, version), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(
                    when (update) {
                        UpdateUiState.Idle -> R.string.update_card_text
                        UpdateUiState.Running -> R.string.update_check_running
                        UpdateUiState.Downloading -> R.string.update_check_downloading
                        is UpdateUiState.Done -> update.message
                    },
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = YurtNetTheme.colors.text2,
            )
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                if ((update as? UpdateUiState.Done)?.failed == true) {
                    TextButton(onClick = onDownload, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.update_download), color = YurtNetTheme.colors.text2)
                    }
                }
                PillButton(stringResource(R.string.update_card_button), onUpdate, Modifier.weight(1f), height = 44.dp, enabled = !busy)
            }
        }
    }
}

/** Asks for a GitHub star, only while the app is doing its job (connected). See [StarPrompt] for how often. */
@Composable
private fun StarCard(onStar: () -> Unit, onLater: () -> Unit) {
    YCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.star_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.star_text), style = MaterialTheme.typography.bodyMedium, color = YurtNetTheme.colors.text2)
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onLater, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.star_later), color = YurtNetTheme.colors.text2)
                }
                PillButton(stringResource(R.string.star_yes), onStar, Modifier.weight(1f), height = 44.dp, leadingIcon = YurtIcons.Star)
            }
        }
    }
}

/** First-run notice; dismissed for good with one tap. */
@Composable
private fun DisclaimerCard(onDismiss: () -> Unit) {
    YCard(Modifier.fillMaxWidth(), radius = 16.dp) {
        Row(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.disclaimer_text), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.disclaimer_ok)) }
        }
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

