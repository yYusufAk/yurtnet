package io.github.yyusufak.yurtnet.ui.reset

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import io.github.yyusufak.yurtnet.R
import io.github.yyusufak.yurtnet.ui.components.PillButton
import io.github.yyusufak.yurtnet.ui.components.PillKind
import io.github.yyusufak.yurtnet.ui.components.SubScreen
import io.github.yyusufak.yurtnet.ui.components.YCard
import io.github.yyusufak.yurtnet.ui.openUrl
import io.github.yyusufak.yurtnet.ui.settings.SettingsLinks
import io.github.yyusufak.yurtnet.ui.theme.YurtNetTheme

@Composable
fun ResetScreen(
    state: ResetUiState,
    onUsername: (String) -> Unit,
    onSubmit: (temporary: String, new: String, again: String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    // Not saveable on purpose: passwords never go into saved instance state.
    var temporary by remember { mutableStateOf("") }
    var new by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    var show by remember { mutableStateOf(false) }
    var seenDone by rememberSaveable { mutableStateOf(state.doneVersion) }
    LaunchedEffect(state.doneVersion) {
        if (state.doneVersion != seenDone) {
            seenDone = state.doneVersion
            temporary = ""
            new = ""
            again = ""
        }
    }
    SubScreen(R.string.link_forgot_password, onBack, modifier) {
        Step(R.string.reset_step1_title) {
            Text(stringResource(R.string.reset_step1_text), style = MaterialTheme.typography.bodyMedium, color = YurtNetTheme.colors.text2)
            PillButton(stringResource(R.string.reset_open_edevlet), { openUrl(context, SettingsLinks.EDEVLET_WIFI_PASSWORD) }, Modifier.fillMaxWidth())
        }
        Step(R.string.reset_step2_title) {
            Text(stringResource(R.string.reset_step2_text), style = MaterialTheme.typography.bodyMedium, color = YurtNetTheme.colors.text2)
            OutlinedTextField(
                value = state.username,
                onValueChange = onUsername,
                label = { Text(stringResource(R.string.field_tc)) },
                singleLine = true,
                // Covered like the passwords (this screen may be shown to others), but the end stays readable to check it.
                visualTransformation = if (show) VisualTransformation.None else LastThree,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                modifier = Modifier.fillMaxWidth(),
            )
            Secret(R.string.reset_temporary, temporary, show) { temporary = it }
            Secret(R.string.field_password_new, new, show) { new = it }
            Secret(R.string.reset_again, again, show) { again = it }
            TextButton(onClick = { show = !show }) {
                Text(stringResource(if (show) R.string.password_hide else R.string.password_show))
            }
            if (state.message != null) {
                val text = stringResource(state.message)
                val good = state.message == R.string.reset_done || state.message == R.string.reset_done_saved
                Text(
                    if (state.detail == null) text else stringResource(R.string.msg_detail_format, text, state.detail),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (good) YurtNetTheme.colors.primaryText else YurtNetTheme.colors.bad,
                )
            }
            PillButton(
                stringResource(if (state.busy) R.string.reset_sending else R.string.reset_submit),
                { if (!state.busy) onSubmit(temporary, new, again) },
                Modifier.fillMaxWidth(),
            )
        }
        PillButton(
            stringResource(R.string.reset_open_page),
            { openUrl(context, SettingsLinks.FORGOT_PASSWORD) },
            Modifier.fillMaxWidth(),
            kind = PillKind.OUTLINE,
        )
    }
}

/** Every digit but the last three as a dot. */
private val LastThree = VisualTransformation { text ->
    val hidden = (text.length - 3).coerceAtLeast(0)
    TransformedText(AnnotatedString("•".repeat(hidden) + text.text.substring(hidden)), OffsetMapping.Identity)
}

@Composable
private fun Step(@StringRes title: Int, content: @Composable () -> Unit) {
    YCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

@Composable
private fun Secret(@StringRes label: Int, value: String, show: Boolean, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(label)) },
        singleLine = true,
        visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = Modifier.fillMaxWidth(),
    )
}
