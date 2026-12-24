package io.github.yyusufak.yurtnet.ui.leave

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.yyusufak.yurtnet.R
import io.github.yyusufak.yurtnet.core.LeaveDates
import io.github.yyusufak.yurtnet.core.LeaveMode
import io.github.yyusufak.yurtnet.data.LeaveProfile
import io.github.yyusufak.yurtnet.ui.components.GroupCard
import io.github.yyusufak.yurtnet.ui.components.PillButton
import io.github.yyusufak.yurtnet.ui.components.PillKind
import io.github.yyusufak.yurtnet.ui.components.RowDivider
import io.github.yyusufak.yurtnet.ui.components.SectionLabel
import io.github.yyusufak.yurtnet.ui.components.SubScreen
import io.github.yyusufak.yurtnet.ui.components.YCard
import io.github.yyusufak.yurtnet.ui.theme.YurtNetTheme

private const val NAME_MAX = 24
private const val NOTE_MAX = 200
private const val ADDRESS_MAX = 250

/** New profile ([profile] null) or a saved one: name, address at GSB, phone, note and the usual dates. */
@Composable
internal fun LeaveEditor(
    profile: LeaveProfile?,
    state: LeaveUiState,
    onSave: (LeaveProfile) -> Unit,
    onDelete: (String) -> Unit,
    onLoadCities: () -> Unit,
    onAddAddress: (cityId: String, text: String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val firstName = stringResource(R.string.leave_profile_first_name)
    val firstNote = stringResource(R.string.leave_profile_first_note)
    val addresses = state.addresses.orEmpty()
    // The first profile is nearly always "home", and a second one shares the phone of the first.
    var name by rememberSaveable { mutableStateOf(profile?.name ?: if (state.profiles.isEmpty()) firstName else "") }
    var addressId by rememberSaveable { mutableStateOf(profile?.addressId ?: addresses.singleOrNull()?.id) }
    var phone by rememberSaveable { mutableStateOf(profile?.phone ?: state.profiles.firstOrNull()?.phone ?: "") }
    var note by rememberSaveable { mutableStateOf(profile?.note ?: if (state.profiles.isEmpty()) firstNote else "") }
    var mode by rememberSaveable { mutableStateOf(profile?.mode ?: LeaveMode.WEEKEND) }
    var days by rememberSaveable { mutableIntStateOf(profile?.days ?: LeaveDates.MIN_DAYS) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var tried by rememberSaveable { mutableStateOf(false) }
    var askDelete by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(state.newAddressId) {
        if (state.newAddressId != null) {
            addressId = state.newAddressId
            adding = false
        }
    }
    BackHandler(onBack = onClose)

    val address = addresses.firstOrNull { it.id == addressId }
    val cleanPhone = phoneOrNull(phone)
    val complete = name.isNotBlank() && address != null && cleanPhone != null && note.isNotBlank()

    SubScreen(if (profile == null) R.string.leave_profile_new else R.string.leave_profile_edit, onClose, modifier) {
        Field(R.string.leave_profile_name, name, tried && name.isBlank(), NAME_MAX) { name = it }

        SectionLabel(stringResource(R.string.leave_profile_address))
        GroupCard {
            if (state.addresses == null) Hint(R.string.leave_addresses_missing)
            else if (addresses.isEmpty()) Hint(R.string.leave_addresses_none)
            addresses.forEachIndexed { i, a ->
                if (i > 0) RowDivider()
                Row(
                    Modifier
                        .fillMaxWidth()
                        .selectable(selected = a.id == addressId, role = Role.RadioButton) { addressId = a.id }
                        .heightIn(min = 56.dp)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    RadioButton(selected = a.id == addressId, onClick = null)
                    Text(a.text, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        if (adding) {
            NewAddress(state, onLoadCities, onAddAddress) { adding = false }
        } else {
            PillButton(stringResource(R.string.leave_address_new), { adding = true }, Modifier.fillMaxWidth(), kind = PillKind.OUTLINE)
        }
        if (tried && address == null) Problem(R.string.leave_need_address)

        Field(R.string.leave_profile_phone, phone, tried && cleanPhone == null, 20, KeyboardType.Phone) { phone = it }
        if (tried && cleanPhone == null) Problem(R.string.leave_need_phone)
        Field(R.string.leave_profile_note, note, tried && note.isBlank(), NOTE_MAX) { note = it }

        SectionLabel(stringResource(R.string.leave_profile_dates))
        LeaveModeChoice(mode) { mode = it }
        if (mode == LeaveMode.DAYS) DayStepper(days) { days = it }
        Text(
            stringResource(R.string.leave_profile_dates_hint),
            Modifier.padding(horizontal = 4.dp),
            style = MaterialTheme.typography.bodySmall,
            color = YurtNetTheme.colors.text3,
        )

        PillButton(
            stringResource(R.string.leave_profile_save),
            {
                tried = true
                if (complete && address != null && cleanPhone != null) {
                    onSave(LeaveProfile(profile?.id.orEmpty(), name.trim(), address.id, address.text, cleanPhone, note.trim(), mode, days))
                    onClose()
                }
            },
            Modifier.fillMaxWidth(),
            height = 52.dp,
        )
        if (profile != null) {
            PillButton(stringResource(R.string.leave_profile_delete), { askDelete = true }, Modifier.fillMaxWidth(), kind = PillKind.DANGER)
        }
    }
    if (askDelete && profile != null) {
        AlertDialog(
            onDismissRequest = { askDelete = false },
            title = { Text(stringResource(R.string.leave_profile_delete)) },
            text = { Text(stringResource(R.string.leave_profile_delete_text, profile.name)) },
            confirmButton = {
                TextButton(onClick = { onDelete(profile.id); onClose() }) {
                    Text(stringResource(R.string.profile_delete), color = YurtNetTheme.colors.bad)
                }
            },
            dismissButton = { TextButton(onClick = { askDelete = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

/** Registers an address at GSB BİZ. The service offers no way to delete one, so the text says where it goes. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NewAddress(state: LeaveUiState, onLoadCities: () -> Unit, onAdd: (String, String) -> Unit, onCancel: () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    var cityId by rememberSaveable { mutableStateOf<String?>(null) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { onLoadCities() }
    val city = state.cities.firstOrNull { it.id == cityId }
    YCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.leave_address_new), style = MaterialTheme.typography.titleSmall)
            PillButton(
                city?.name ?: stringResource(R.string.leave_address_city),
                { if (state.cities.isEmpty()) onLoadCities() else choosing = true },
                Modifier.fillMaxWidth(),
                kind = PillKind.OUTLINE,
            )
            Field(R.string.leave_address_text, text, false, ADDRESS_MAX) { text = it }
            Text(stringResource(R.string.leave_address_hint), style = MaterialTheme.typography.bodySmall, color = YurtNetTheme.colors.text2)
            if (state.message != null && !state.message.good) MessageLine(state.message)
            PillButton(
                stringResource(if (state.busy) R.string.leave_sending else R.string.leave_address_save),
                { if (city != null && text.isNotBlank()) onAdd(city.id, text) },
                Modifier.fillMaxWidth(),
                enabled = !state.busy && city != null && text.isNotBlank(),
                kind = PillKind.TONAL,
            )
            TextButton(onClick = onCancel, Modifier.align(Alignment.CenterHorizontally)) { Text(stringResource(R.string.action_cancel)) }
        }
    }
    if (choosing) {
        ModalBottomSheet(
            onDismissRequest = { choosing = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            LazyColumn(Modifier.fillMaxWidth()) {
                items(state.cities, key = { it.id }) {
                    Text(
                        it.name,
                        Modifier.fillMaxWidth().clickable { cityId = it.id; choosing = false }.padding(horizontal = 24.dp, vertical = 14.dp),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }
        }
    }
}

@Composable
private fun Field(label: Int, value: String, error: Boolean, max: Int, keyboard: KeyboardType = KeyboardType.Text, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { onChange(it.take(max)) },
        label = { Text(stringResource(label)) },
        isError = error,
        singleLine = max <= NAME_MAX,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard, capitalization = KeyboardCapitalization.Sentences),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun ColumnScope.Hint(text: Int) =
    Text(stringResource(text), Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium, color = YurtNetTheme.colors.text2)

@Composable
private fun Problem(text: Int) =
    Text(stringResource(text), Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = YurtNetTheme.colors.bad)
