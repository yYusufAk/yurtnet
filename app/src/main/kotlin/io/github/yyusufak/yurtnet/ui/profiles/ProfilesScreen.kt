package io.github.yyusufak.yurtnet.ui.profiles

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import io.github.yyusufak.yurtnet.R
import io.github.yyusufak.yurtnet.ui.theme.YurtNetTheme

private const val TC_LENGTH = 11

@Composable
fun ProfilesScreen(
    state: ProfilesUiState,
    onAdd: (alias: String, tc: String, password: String) -> Unit,
    onRemove: (String) -> Unit,
    onSwitch: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var pendingDelete by remember { mutableStateOf<ProfileItem?>(null) }
    Column(
        modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)),
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text(stringResource(R.string.nav_back)) }
            Text(stringResource(R.string.nav_profiles), style = MaterialTheme.typography.titleLarge)
        }
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (state.message != null) Banner(state.message, state.messageDetail)
            if (state.loadFailed) {
                Text(
                    stringResource(R.string.msg_profiles_load_failed),
                    style = MaterialTheme.typography.bodySmall,
                    color = YurtNetTheme.colors.warn,
                )
            }
            if (state.loaded && state.profiles.isEmpty()) {
                Text(stringResource(R.string.profiles_empty), style = MaterialTheme.typography.bodyMedium)
            }
            if (state.profiles.isNotEmpty()) {
                Text(stringResource(R.string.profiles_hint), style = MaterialTheme.typography.bodySmall)
            }
            state.profiles.forEach { item ->
                ProfileRow(
                    item = item,
                    selected = item.id == state.selectedId,
                    wrongPassword = item.id == state.wrongCredentialsProfileId,
                    busy = state.busy,
                    onSwitch = { onSwitch(item.id) },
                    onDelete = { pendingDelete = item },
                )
            }
            AddForm(state.formError, state.formVersion, onAdd)
        }
    }
    pendingDelete?.let { item ->
        val unnamed = stringResource(R.string.profile_unnamed)
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringResource(R.string.profile_delete_title)) },
            text = { Text(stringResource(R.string.profile_delete_message, item.alias.ifBlank { unnamed })) },
            confirmButton = {
                TextButton(onClick = { onRemove(item.id); pendingDelete = null }) {
                    Text(stringResource(R.string.profile_delete), color = YurtNetTheme.colors.bad)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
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

@Composable
private fun ProfileRow(
    item: ProfileItem,
    selected: Boolean,
    wrongPassword: Boolean,
    busy: Boolean,
    onSwitch: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = YurtNetTheme.colors
    val unnamed = stringResource(R.string.profile_unnamed)
    Card(
        onClick = onSwitch,
        enabled = !busy,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = if (selected) BorderStroke(2.dp, colors.ok) else null,
        shape = RoundedCornerShape(14.dp),
    ) {
        Row(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (selected) {
                        Icon(Icons.Filled.Check, contentDescription = stringResource(R.string.profile_selected), Modifier.size(18.dp), tint = colors.ok)
                    }
                    Text(item.alias.ifBlank { unnamed }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                }
                Text(item.maskedTc, style = MaterialTheme.typography.bodyMedium)
                if (wrongPassword) {
                    Text(stringResource(R.string.msg_wrong_password), style = MaterialTheme.typography.bodySmall, color = colors.bad)
                }
            }
            TextButton(onClick = onDelete, enabled = !busy) {
                Text(stringResource(R.string.profile_delete), color = if (busy) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f) else colors.bad)
            }
        }
    }
}

@Composable
private fun AddForm(@StringRes formError: Int?, formVersion: Int, onAdd: (String, String, String) -> Unit) {
    var alias by rememberSaveable { mutableStateOf("") }
    // TC and password are not saveable on purpose: credentials never go into saved instance state.
    var tc by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var lastVersion by rememberSaveable { mutableStateOf(formVersion) }
    LaunchedEffect(formVersion) {
        if (formVersion != lastVersion) {
            lastVersion = formVersion
            alias = ""
            tc = ""
            password = ""
            showPassword = false
        }
    }
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.profile_add_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            OutlinedTextField(
                value = alias,
                onValueChange = { alias = it },
                label = { Text(stringResource(R.string.field_alias)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = tc,
                onValueChange = { input -> tc = input.filter { it in '0'..'9' }.take(TC_LENGTH) },
                label = { Text(stringResource(R.string.field_tc)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text(stringResource(R.string.field_password)) },
                singleLine = true,
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = {
                    TextButton(onClick = { showPassword = !showPassword }) {
                        Text(stringResource(if (showPassword) R.string.password_hide else R.string.password_show))
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            if (formError != null) {
                Text(stringResource(formError), style = MaterialTheme.typography.bodySmall, color = YurtNetTheme.colors.bad)
            }
            Button(
                onClick = { onAdd(alias, tc, password) },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
            ) { Text(stringResource(R.string.profile_add)) }
        }
    }
}
