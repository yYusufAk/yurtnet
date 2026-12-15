package io.github.yyusufak.yurtnet.ui.tools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.yyusufak.yurtnet.R
import io.github.yyusufak.yurtnet.speed.SpeedPhase
import io.github.yyusufak.yurtnet.ui.YurtIcons
import io.github.yyusufak.yurtnet.ui.components.PillButton
import io.github.yyusufak.yurtnet.ui.components.PillKind
import io.github.yyusufak.yurtnet.ui.components.SubScreen
import io.github.yyusufak.yurtnet.ui.components.YCard
import io.github.yyusufak.yurtnet.ui.currentLocale
import io.github.yyusufak.yurtnet.ui.settings.SpeedUiState
import io.github.yyusufak.yurtnet.ui.theme.YurtNetTheme

/** Speed test: idle explainer, running status, then the result with the download figure first. */
@Composable
fun SpeedScreen(speed: SpeedUiState, onStart: () -> Unit, onCancel: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    // Leaving the screen ends a running test (it spends quota); rotating does not.
    DisposableEffect(Unit) {
        onDispose {
            val rotating = (context as? android.app.Activity)?.isChangingConfigurations == true
            if (!rotating) onCancel()
        }
    }
    val colors = YurtNetTheme.colors
    val locale = currentLocale()
    SubScreen(R.string.speed_title, onBack) {
        when (speed) {
            is SpeedUiState.Done -> {
                val r = speed.result
                YCard(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.primaryContainer, borderColor = MaterialTheme.colorScheme.primaryContainer) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(stringResource(R.string.speed_label_down), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                "%.1f".format(locale, r.downMbps),
                                fontSize = 40.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                            Text("Mbps", Modifier.padding(bottom = 6.dp), fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ResultTile(R.string.speed_label_up, "%.1f Mbps".format(locale, r.upMbps), Modifier.weight(1f))
                    ResultTile(R.string.speed_label_ping, "${r.pingMs} ms", Modifier.weight(1f))
                }
                Text(
                    stringResource(R.string.speed_used, r.usedMb),
                    Modifier.padding(horizontal = 4.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.text2,
                )
            }
            is SpeedUiState.Running -> {
                YCard(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.fillMaxWidth().padding(20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp, color = MaterialTheme.colorScheme.primary)
                        Text(
                            stringResource(
                                when (speed.phase) {
                                    SpeedPhase.PING -> R.string.speed_phase_ping
                                    SpeedPhase.DOWNLOAD -> R.string.speed_phase_download
                                    SpeedPhase.UPLOAD -> R.string.speed_phase_upload
                                },
                            ),
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
            }
            else -> {
                YCard(Modifier.fillMaxWidth()) {
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Surface(shape = RoundedCornerShape(32.dp), color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(64.dp)) {
                            Icon(YurtIcons.Speed, contentDescription = null, Modifier.padding(17.dp))
                        }
                        Text(stringResource(R.string.speed_idle_title), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.speed_note), style = MaterialTheme.typography.bodyMedium, color = colors.text2, textAlign = TextAlign.Center)
                        Surface(shape = RoundedCornerShape(14.dp), color = colors.warnContainer, contentColor = colors.warn) {
                            Text(
                                stringResource(R.string.tool_speed_caption),
                                Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
                if (speed is SpeedUiState.Failed) {
                    Text(stringResource(speed.message), Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodyMedium, color = colors.bad)
                }
            }
        }
        if (speed is SpeedUiState.Running) {
            PillButton(stringResource(R.string.speed_cancel), onCancel, Modifier.fillMaxWidth(), kind = PillKind.OUTLINE, height = 52.dp)
        } else {
            PillButton(
                stringResource(if (speed is SpeedUiState.Done) R.string.speed_restart else R.string.speed_start),
                onStart,
                Modifier.fillMaxWidth(),
                height = 52.dp,
            )
        }
    }
}

@Composable
private fun ResultTile(label: Int, value: String, modifier: Modifier = Modifier) {
    YCard(modifier, radius = 20.dp) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(label), style = MaterialTheme.typography.bodySmall, color = YurtNetTheme.colors.text2)
            Text(value, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
    }
}
