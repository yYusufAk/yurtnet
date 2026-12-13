package io.github.yyusufak.yurtnet.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.Button
import androidx.glance.ButtonDefaults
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
import io.github.yyusufak.yurtnet.AppContainer
import io.github.yyusufak.yurtnet.MainActivity
import io.github.yyusufak.yurtnet.R
import io.github.yyusufak.yurtnet.YurtNetApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * Home screen widget: the remaining quota from the cache ([io.github.yyusufak.yurtnet.data.StateCache]) and a
 * Bağlan button. It makes no network request; [AppContainer] redraws it whenever the cache changes.
 * 2x1 shows the general package, 4x1 (wider than [WIDE_MIN]) shows both packages.
 */
class QuotaWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(setOf(SMALL, WIDE))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        // Disk and Keystore reads happen here, off the main thread, before the content is composed.
        val ui = withContext(Dispatchers.IO) { loadUi(context) }
        provideContent {
            GlanceTheme(colors = YurtNetGlanceColors) {
                WidgetContent(ui, wide = LocalSize.current.width >= WIDE_MIN)
            }
        }
    }

    private suspend fun loadUi(context: Context): WidgetUi {
        val labels = WidgetLabels(
            total = context.getString(R.string.widget_label_total),
            social = context.getString(R.string.widget_label_social),
            justNow = context.getString(R.string.widget_just_now),
            ago = { context.getString(R.string.widget_ago, it) },
            progressDescription = { line, percent -> context.getString(R.string.widget_progress_description, line, percent) },
        )
        val cache = try {
            readCache((context.applicationContext as YurtNetApp).container)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null // an unreadable store shows the empty state, which opens the app
        }
        return buildWidgetUi(cache, System.currentTimeMillis(), labels)
    }

    private suspend fun readCache(container: AppContainer): WidgetCache? {
        val (state, atMs) = container.stateCache.last().first() ?: return null
        // The lock only decides what the button says; failing to read it must not hide the quota.
        val locked = try {
            container.selectedProfile()?.let { container.credentialLock.isLocked(it.id) } ?: false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
        return WidgetCache(state.quotas, atMs, locked)
    }

    companion object {
        private val SMALL = DpSize(110.dp, 40.dp)
        private val WIDE = DpSize(250.dp, 40.dp)
        private val WIDE_MIN = 250.dp
    }
}

@Composable
private fun WidgetContent(ui: WidgetUi, wide: Boolean) {
    val openApp = openApp()
    Box(
        GlanceModifier.fillMaxSize()
            .appWidgetBackground()
            .background(GlanceTheme.colors.widgetBackground)
            .cornerRadius(16.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .clickable(openApp),
        contentAlignment = Alignment.CenterStart,
    ) {
        when (ui) {
            WidgetUi.Empty -> Text(
                str(R.string.widget_empty),
                GlanceModifier.fillMaxWidth(),
                style = TextStyle(color = GlanceTheme.colors.onBackground, fontSize = 13.sp, textAlign = TextAlign.Center),
            )
            is WidgetUi.Quota -> if (wide) WideBody(ui) else SmallBody(ui)
        }
    }
}

@Composable
private fun SmallBody(ui: WidgetUi.Quota) {
    Column(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        ui.lines.firstOrNull()?.let { QuotaLine(it) }
        Spacer(GlanceModifier.height(4.dp))
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                ui.ago,
                GlanceModifier.defaultWeight(),
                style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 11.sp),
                maxLines = 1,
            )
            ConnectArea(ui.locked)
        }
    }
}

@Composable
private fun WideBody(ui: WidgetUi.Quota) {
    Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(GlanceModifier.defaultWeight()) {
            ui.lines.forEachIndexed { index, line ->
                if (index > 0) Spacer(GlanceModifier.height(4.dp))
                QuotaLine(line)
            }
        }
        Spacer(GlanceModifier.width(10.dp))
        Column(horizontalAlignment = Alignment.End) {
            ConnectArea(ui.locked)
            Spacer(GlanceModifier.height(2.dp))
            Text(
                ui.ago,
                style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 11.sp),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun QuotaLine(line: WidgetUi.Line) {
    Column(GlanceModifier.fillMaxWidth().semantics { contentDescription = line.description }) {
        Text(
            line.text,
            style = TextStyle(color = GlanceTheme.colors.onBackground, fontSize = 13.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
        LinearProgressIndicator(
            progress = line.fraction,
            modifier = GlanceModifier.fillMaxWidth(),
            color = if (line.fraction < LOW) GlanceTheme.colors.error else GlanceTheme.colors.secondary,
            backgroundColor = GlanceTheme.colors.surfaceVariant,
        )
    }
}

/** Bağlan, or (the profile's password was refused) a text that opens the app: no button logs in with a locked profile. */
@Composable
private fun ConnectArea(locked: Boolean) {
    if (locked) {
        Text(
            str(R.string.widget_update_password),
            GlanceModifier.clickable(openApp()),
            style = TextStyle(color = GlanceTheme.colors.error, fontSize = 12.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
    } else {
        Button(
            str(R.string.action_connect),
            actionRunCallback<ConnectAction>(),
            colors = ButtonDefaults.buttonColors(
                backgroundColor = GlanceTheme.colors.primary,
                contentColor = GlanceTheme.colors.onPrimary,
            ),
            maxLines = 1,
        )
    }
}

private const val LOW = 0.1f

@Composable
private fun openApp(): Action = actionStartActivity(Intent(LocalContext.current, MainActivity::class.java))

@Composable
private fun str(id: Int): String = LocalContext.current.getString(id)
