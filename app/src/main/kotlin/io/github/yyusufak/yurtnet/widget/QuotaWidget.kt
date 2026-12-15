package io.github.yyusufak.yurtnet.widget

import android.content.Context
import android.content.Intent
import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import io.github.yyusufak.yurtnet.MainActivity
import io.github.yyusufak.yurtnet.R
import io.github.yyusufak.yurtnet.YurtNetApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import java.util.Date

/**
 * Home screen widget: the remaining quota from the cache ([io.github.yyusufak.yurtnet.data.StateCache]) and a
 * Bağlan chip. It makes no network request. The data is read *inside* the composition ([widgetUiFlow]), so a
 * widget whose Glance session is still alive follows every change by itself; [AppContainer] only calls
 * `updateAll` so that a widget whose session ended is drawn again.
 *
 * Sizes: 2x1 (110 x 40 dp minimum, text only, no progress bar: general package value, Bağlan chip, time of the
 * fetch; about 44 dp of content, a real 1-cell launcher row is 57 dp or more) and 4x1 (250 dp and wider: both
 * packages with a progress bar each, chip and time on the right).
 */
class QuotaWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(setOf(SMALL, WIDE, WIDE_TALL))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val app = context.applicationContext as YurtNetApp
        val container = app.container
        // Restarted on a language change: the labels, number format and time format are read again for the new locale.
        val live = app.localeTag.flatMapLatest {
            val labels = WidgetLabels(
                total = context.getString(R.string.widget_label_total),
                social = context.getString(R.string.widget_label_social),
                other = context.getString(R.string.widget_label_other),
                progressDescription = { line, percent -> context.getString(R.string.widget_progress_description, line, percent) },
                locale = context.resources.configuration.locales[0],
            )
            val timeFormat = DateFormat.getTimeFormat(context) // follows the phone's 12/24 hour setting
            widgetUiFlow(
                cache = container.stateCache.last(),
                lockedIds = container.credentialLock.lockedIds,
                selectedId = flow { emitAll(container.profiles().selectedId) }.catch { emit(null) },
                status = container.widgetStatus,
                labels = labels,
                formatTime = { synchronized(timeFormat) { timeFormat.format(Date(it)) } },
                conn = container.connState,
                clock = System::currentTimeMillis,
            )
        }.flowOn(Dispatchers.IO).catch { emit(WidgetUi.Empty) } // an unreadable store shows the empty state
        // The first frame is ready before the content is composed, so nothing flashes empty.
        val first = try {
            live.first()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            WidgetUi.Empty
        }
        provideContent {
            val ui by live.collectAsState(first)
            GlanceTheme(colors = YurtNetGlanceColors) {
                WidgetContent(ui, wide = LocalSize.current.width >= WIDE_MIN, tall = LocalSize.current.height >= TALL_MIN)
            }
        }
    }

    companion object {
        private val SMALL = DpSize(110.dp, 40.dp)
        private val WIDE = DpSize(250.dp, 40.dp)
        private val WIDE_TALL = DpSize(250.dp, 110.dp)
        private val WIDE_MIN = 250.dp
        private val TALL_MIN = 100.dp
    }
}

@Composable
private fun WidgetContent(ui: WidgetUi, wide: Boolean, tall: Boolean) {
    val openApp = openApp()
    Box(
        GlanceModifier.fillMaxSize()
            .appWidgetBackground()
            .background(GlanceTheme.colors.widgetBackground)
            .cornerRadius(16.dp)
            // The wide layout's button brings its own 8 dp of touch margin on the right: take it off here, so nothing moves.
            .padding(start = 12.dp, end = if (wide) 4.dp else 12.dp, top = 4.dp, bottom = 4.dp)
            .clickable(openApp),
        contentAlignment = Alignment.CenterStart,
    ) {
        when (ui) {
            WidgetUi.Empty -> Text(
                str(R.string.widget_empty),
                GlanceModifier.fillMaxWidth(),
                style = TextStyle(color = GlanceTheme.colors.onBackground, fontSize = 13.sp, textAlign = TextAlign.Center),
            )
            is WidgetUi.Quota -> if (wide) WideBody(ui, tall) else SmallBody(ui)
        }
    }
}

/** The short failure hint of the last tap, or null. */
@Composable
private fun hint(status: WidgetStatus): String? = when (status) {
    WidgetStatus.NOT_ON_GSB -> str(R.string.widget_not_on_gsb)
    WidgetStatus.DEVICE_LIMIT -> str(R.string.widget_device_limit)
    WidgetStatus.FAILED -> str(R.string.widget_failed)
    WidgetStatus.IDLE, WidgetStatus.CONNECTING -> null
}

@Composable
private fun SmallBody(ui: WidgetUi.Quota) {
    val hint = hint(ui.status)
    Column(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        // No progress bar here: it would not fit the 40 dp minimum height.
        val first = ui.lines.firstOrNull()
        Text(
            hint ?: first?.value.orEmpty(),
            GlanceModifier.fillMaxWidth().semantics { first?.let { contentDescription = it.description } },
            style = TextStyle(
                color = if (hint != null) GlanceTheme.colors.error else GlanceTheme.colors.onBackground,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
            ),
            maxLines = 1,
        )
        Spacer(GlanceModifier.height(2.dp))
        val rowAction = chipAction(ui.chip)
        Row(
            GlanceModifier.fillMaxWidth().let { if (rowAction != null) it.clickable(rowAction) else it },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ConnectArea(ui)
            if (!ui.locked) {
                Spacer(GlanceModifier.width(6.dp))
                Text(
                    ui.updated,
                    GlanceModifier.defaultWeight(),
                    style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 11.sp),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun WideBody(ui: WidgetUi.Quota, tall: Boolean) {
    val hint = hint(ui.status)
    Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(GlanceModifier.defaultWeight()) {
            // Status in words first (it is not carried by a colour alone), then the quotas.
            val status = when {
                hint != null -> hint
                ui.chip == WidgetChip.CONNECTING -> str(R.string.widget_connecting)
                ui.chip == WidgetChip.CONNECTED -> strf(R.string.widget_status_connected, ui.updated)
                ui.chip == WidgetChip.CONNECT -> str(R.string.widget_status_disconnected)
                else -> strf(R.string.widget_status_plain, ui.updated)
            }
            Text(
                status,
                GlanceModifier.fillMaxWidth(),
                style = TextStyle(
                    color = if (hint != null) GlanceTheme.colors.error else GlanceTheme.colors.onBackground,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                ),
                maxLines = 1,
            )
            Spacer(GlanceModifier.height(if (tall) 6.dp else 2.dp))
            ui.lines.forEachIndexed { index, line ->
                if (index > 0) Spacer(GlanceModifier.height(if (tall) 6.dp else 1.dp))
                QuotaLine(line, bar = tall)
            }
        }
        Spacer(GlanceModifier.width(2.dp))
        ConnectArea(ui, wide = true)
    }
}

@Composable
private fun QuotaLine(line: WidgetUi.Line, bar: Boolean) {
    Column(GlanceModifier.fillMaxWidth().semantics { contentDescription = line.description }) {
        Text(
            line.text,
            style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp, fontWeight = FontWeight.Medium),
            maxLines = 1,
        )
        if (bar) {
            LinearProgressIndicator(
                progress = line.fraction,
                modifier = GlanceModifier.fillMaxWidth(),
                color = if (line.fraction < LOW) GlanceTheme.colors.error else GlanceTheme.colors.secondary,
                backgroundColor = TrackColor, // visible on both the light and the dark background
            )
        }
    }
}

/**
 * The tap target. Compact text chip instead of the Glance Button (which has a large minimum size):
 * Bağlan; "● Bağlı" while connected and recently confirmed (tapping it runs the same action as Bağlan, which
 * sends no login when already logged in and so just re-checks the truth); "Bağlanıyor…"
 * (not tappable) while a run is going; or, when the profile's password was refused, a text that opens the app,
 * because no button may log in with a locked profile. The mapping is [widgetChip].
 */
/** What a tap on the chip does; null while a run is going (nothing to press). */
@Composable
private fun chipAction(chip: WidgetChip): Action? = when (chip) {
    WidgetChip.UPDATE_PASSWORD -> openApp()
    WidgetChip.CONNECTING -> null
    WidgetChip.CONNECTED, WidgetChip.CONNECT -> actionRunCallback<ConnectAction>()
}

/**
 * The chip. In the wide layouts the button sits in a transparent frame of [HIT_MARGIN] that takes the tap too, so
 * pressing just beside the button counts as pressing it; the frame has no background, so the widget looks the same.
 */
@Composable
private fun ConnectArea(ui: WidgetUi.Quota, wide: Boolean = false) {
    if (!wide) {
        ConnectChip(ui, wide = false, tappable = true)
        return
    }
    val action = chipAction(ui.chip)
    Box(GlanceModifier.padding(HIT_MARGIN).let { if (action != null) it.clickable(action) else it }) {
        ConnectChip(ui, wide = true, tappable = false)
    }
}

/** The chip itself; [tappable] false when a frame around it takes the tap. */
@Composable
private fun ConnectChip(ui: WidgetUi.Quota, wide: Boolean, tappable: Boolean) {
    val colors = GlanceTheme.colors
    fun GlanceModifier.tap(action: Action?): GlanceModifier = if (tappable && action != null) clickable(action) else this
    when (ui.chip) {
        WidgetChip.UPDATE_PASSWORD -> Text(
            str(R.string.widget_update_password),
            GlanceModifier.tap(openApp()),
            style = TextStyle(color = colors.error, fontSize = 12.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
        WidgetChip.CONNECTING -> Text(
            str(R.string.widget_connecting),
            GlanceModifier.padding(vertical = 3.dp),
            style = TextStyle(color = colors.onBackground, fontSize = 12.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
        WidgetChip.CONNECTED -> if (wide) {
            // Same action as Bağlan (it sends no login when already logged in: it only re-checks), so it says "Yenile".
            Text(
                str(R.string.widget_refresh),
                GlanceModifier.background(colors.primaryContainer).cornerRadius(20.dp)
                    .padding(horizontal = 16.dp, vertical = 9.dp)
                    .tap(actionRunCallback<ConnectAction>()),
                style = TextStyle(color = colors.onPrimaryContainer, fontSize = 14.sp, fontWeight = FontWeight.Bold),
                maxLines = 1,
            )
        } else {
            Text(
                str(R.string.widget_connected),
                GlanceModifier.padding(vertical = 3.dp).tap(actionRunCallback<ConnectAction>()),
                style = TextStyle(color = colors.secondary, fontSize = 12.sp, fontWeight = FontWeight.Bold),
                maxLines = 1,
            )
        }
        WidgetChip.CONNECT -> Text(
            str(R.string.action_connect),
            GlanceModifier.background(colors.primary).cornerRadius(if (wide) 20.dp else 14.dp)
                .padding(horizontal = if (wide) 16.dp else 10.dp, vertical = if (wide) 9.dp else 3.dp)
                .tap(actionRunCallback<ConnectAction>()),
            style = TextStyle(color = colors.onPrimary, fontSize = if (wide) 14.sp else 12.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
    }
}

/** Extra touch area around the wide layouts' button. */
private val HIT_MARGIN = 8.dp

private const val LOW = 0.1f

@Composable
private fun openApp(): Action = actionStartActivity(Intent(LocalContext.current, MainActivity::class.java))

@Composable
private fun str(id: Int): String = LocalContext.current.getString(id)

@Composable
private fun strf(id: Int, vararg args: Any): String = LocalContext.current.getString(id, *args)
