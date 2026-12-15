package io.github.yyusufak.yurtnet.ui.tools

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.yyusufak.yurtnet.R
import io.github.yyusufak.yurtnet.ui.YurtIcons
import io.github.yyusufak.yurtnet.ui.components.PillButton
import io.github.yyusufak.yurtnet.ui.components.SubScreen
import io.github.yyusufak.yurtnet.ui.components.YCard
import io.github.yyusufak.yurtnet.ui.copyText
import io.github.yyusufak.yurtnet.ui.settings.SettingsLinks
import io.github.yyusufak.yurtnet.ui.startSafely
import io.github.yyusufak.yurtnet.ui.theme.YurtNetTheme

/** AdGuard DNS: the host name with a copy button and where to enter it in the system settings. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun DnsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = YurtNetTheme.colors
    var copied by remember { mutableStateOf(false) }
    SubScreen(R.string.nav_dns, onBack) {
        Text(stringResource(R.string.dns_text), Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodyLarge, color = colors.text2)
        YCard(Modifier.fillMaxWidth(), radius = 20.dp) {
            Row(
                Modifier.fillMaxWidth().padding(start = 18.dp, top = 8.dp, end = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(SettingsLinks.ADGUARD_DNS_HOST, Modifier.weight(1f), fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyLarge)
                val copy = stringResource(if (copied) R.string.dns_copied else R.string.dns_copy)
                Surface(
                    onClick = {
                        copyText(context, SettingsLinks.ADGUARD_DNS_HOST)
                        copied = true
                    },
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(44.dp).semantics { contentDescription = copy },
                ) {
                    Box(contentAlignment = Alignment.Center) { Icon(YurtIcons.Copy, contentDescription = null, Modifier.size(20.dp)) }
                }
            }
        }
        YCard(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.dns_where), style = MaterialTheme.typography.titleSmall)
                // "Ağ ve internet › Özel DNS › Özel DNS sağlayıcı ana makine adı", one chip per step.
                val steps = stringResource(R.string.dns_steps).split("›").map { it.trim() }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    steps.forEachIndexed { i, step ->
                        if (i > 0) Text("›", Modifier.padding(vertical = 6.dp), color = colors.text3)
                        Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                            Text(step, Modifier.padding(horizontal = 10.dp, vertical = 6.dp), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
        PillButton(
            stringResource(R.string.dns_open_settings),
            {
                // Some builds have no wireless-settings screen: fall back to the main settings list.
                startSafely(context, listOf(Intent(Settings.ACTION_WIRELESS_SETTINGS), Intent(Settings.ACTION_SETTINGS)), R.string.msg_no_settings)
            },
            Modifier.fillMaxWidth(),
            height = 52.dp,
        )
    }
}
