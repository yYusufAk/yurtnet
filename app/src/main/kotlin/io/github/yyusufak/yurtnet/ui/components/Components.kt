package io.github.yyusufak.yurtnet.ui.components

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.yyusufak.yurtnet.R
import io.github.yyusufak.yurtnet.ui.YurtIcons
import io.github.yyusufak.yurtnet.ui.theme.YurtNetTheme

/** A tab screen: scrolling column under a 22 sp title, with the status bar and side insets applied. */
@Composable
fun TabScreen(
    @StringRes title: Int,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(title),
                Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.headlineMedium,
            )
            trailing?.invoke()
        }
        content()
    }
}

/** A screen opened over a tab: back arrow, 20 sp title, scrolling content, no bottom bar. */
@Composable
fun SubScreen(
    @StringRes title: Int,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    /** Right end of the title row (a refresh button, a progress spinner). */
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 12.dp, top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            val back = stringResource(R.string.nav_back)
            Surface(
                onClick = onBack,
                shape = RoundedCornerShape(24.dp),
                color = Color.Transparent,
                modifier = Modifier.size(48.dp).semantics { contentDescription = back },
            ) {
                Box(contentAlignment = Alignment.Center) { Icon(YurtIcons.Back, contentDescription = null, Modifier.size(24.dp)) }
            }
            Text(
                stringResource(title),
                Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.titleMedium.copy(fontSize = androidx.compose.ui.unit.TextUnit(20f, androidx.compose.ui.unit.TextUnitType.Sp)),
            )
            trailing?.invoke()
        }
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            content = content,
        )
    }
}

/** The small grey caption above a group of rows ("Bağlantı", "Görünüm"). */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.padding(start = 4.dp, top = 8.dp).semantics { heading() },
        style = MaterialTheme.typography.labelMedium,
        color = YurtNetTheme.colors.text2,
    )
}

/** White rounded card with a hairline border: the container of every group and panel. */
@Composable
fun YCard(
    modifier: Modifier = Modifier,
    radius: Dp = 24.dp,
    color: Color = MaterialTheme.colorScheme.surface,
    borderColor: Color = YurtNetTheme.colors.line,
    borderWidth: Dp = 1.dp,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier,
        shape = RoundedCornerShape(radius),
        color = color,
        border = BorderStroke(borderWidth, borderColor),
        content = content,
    )
}

/** A card of rows with hairlines between them; each row decides its own padding. */
@Composable
fun GroupCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    YCard(modifier.fillMaxWidth()) { Column(Modifier.fillMaxWidth(), content = content) }
}

@Composable
fun RowDivider() = HorizontalDivider(color = YurtNetTheme.colors.line)

enum class PillKind { PRIMARY, TONAL, OUTLINE, DANGER, SURFACE }

/** The design's pill button: 48/52 dp high, fully rounded, 15/16 sp semi-bold. */
@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: PillKind = PillKind.PRIMARY,
    enabled: Boolean = true,
    height: Dp = 48.dp,
    leadingIcon: ImageVector? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val colors = YurtNetTheme.colors
    val (container, content, border) = when (kind) {
        PillKind.PRIMARY -> Triple(scheme.primary, scheme.onPrimary, null)
        PillKind.TONAL -> Triple(scheme.primaryContainer, scheme.onPrimaryContainer, null)
        PillKind.OUTLINE -> Triple(Color.Transparent, scheme.onSurface, BorderStroke(1.dp, colors.line2))
        PillKind.DANGER -> Triple(scheme.surface, colors.bad, BorderStroke(1.dp, colors.badLine))
        PillKind.SURFACE -> Triple(scheme.surface, scheme.onSurface, null)
    }
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(height / 2),
        color = container,
        contentColor = content,
        border = border,
        modifier = modifier.heightIn(min = height),
    ) {
        Row(
            Modifier.heightIn(min = height).padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leadingIcon != null) Icon(leadingIcon, contentDescription = null, Modifier.size(20.dp))
            Text(text, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 2)
        }
    }
}

/** Switch in the design's colours: accent track when on, grey with a border when off. */
@Composable
fun YSwitch(checked: Boolean, modifier: Modifier = Modifier) {
    val colors = YurtNetTheme.colors
    Switch(
        checked = checked,
        onCheckedChange = null,
        modifier = modifier,
        colors = SwitchDefaults.colors(
            checkedTrackColor = MaterialTheme.colorScheme.primary,
            checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
            checkedBorderColor = MaterialTheme.colorScheme.primary,
            uncheckedTrackColor = MaterialTheme.colorScheme.surfaceVariant,
            uncheckedThumbColor = colors.text3,
            uncheckedBorderColor = colors.line2,
        ),
    )
}

/** Row with a title, a caption and a switch; the whole row toggles. */
@Composable
fun SwitchRow(
    @StringRes title: Int,
    @StringRes caption: Int?,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .heightIn(min = 64.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleSmall)
            if (caption != null) Text(stringResource(caption), style = MaterialTheme.typography.bodySmall, color = YurtNetTheme.colors.text2)
        }
        YSwitch(checked)
    }
}

/** Row that opens something: title, caption (own colour allowed), chevron. */
@Composable
fun NavRow(
    @StringRes title: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    @StringRes caption: Int? = null,
    captionColor: Color = YurtNetTheme.colors.text2,
) {
    Surface(onClick = onClick, color = MaterialTheme.colorScheme.surface, modifier = modifier.fillMaxWidth()) {
        Row(
            Modifier.heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(title), style = MaterialTheme.typography.titleSmall)
                if (caption != null) Text(stringResource(caption), style = MaterialTheme.typography.bodySmall, color = captionColor)
            }
            Icon(YurtIcons.ChevronRight, contentDescription = null, Modifier.size(20.dp), tint = YurtNetTheme.colors.text3)
        }
    }
}

/** Pill-shaped single choice (Sistem / Açık / Koyu): the chosen one is a white pill on the grey track. */
@Composable
fun <T> SegmentedChoice(options: List<Pair<T, Int>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    SegmentedTextChoice(options.map { (value, label) -> value to stringResource(label) }, selected, onSelect, modifier)
}

/** [SegmentedChoice] for labels that are already text, such as one carrying a count. */
@Composable
fun <T> SegmentedTextChoice(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    val colors = YurtNetTheme.colors
    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceVariant, modifier = modifier.fillMaxWidth()) {
        Row(Modifier.padding(4.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            for ((value, label) in options) {
                val on = value == selected
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = if (on) MaterialTheme.colorScheme.surface else Color.Transparent,
                    contentColor = if (on) MaterialTheme.colorScheme.onSurface else colors.text2,
                    shadowElevation = if (on) 1.dp else 0.dp,
                    modifier = Modifier.weight(1f).selectable(selected = on, role = Role.RadioButton, onClick = { onSelect(value) }),
                ) {
                    Box(Modifier.heightIn(min = 40.dp), contentAlignment = Alignment.Center) {
                        Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}
