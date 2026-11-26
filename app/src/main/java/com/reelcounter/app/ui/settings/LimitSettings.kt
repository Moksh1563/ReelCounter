package com.reelcounter.app.ui.settings

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.LocalCafe
import androidx.compose.material.icons.rounded.Snooze
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.reelcounter.app.R
import com.reelcounter.app.data.AppSettings
import com.reelcounter.app.data.TrackedApp

private val APP_LIMIT_OPTIONS = listOf(0, 10, 20, 30, 50)
private val SNOOZE_OPTIONS = listOf(1, 5, 10, 15)
private val BREAK_OPTIONS = listOf(0, 10, 25, 50)
private const val CUSTOM_LIMIT_MAX = 9_999
private const val CUSTOM_LIMIT_DIGITS = 4

/** Chip row under each enabled app in the Apps group: that app's own daily limit. */
@Composable
internal fun AppLimitRow(app: TrackedApp, s: AppSettings, vm: SettingsViewModel) {
    val limit = s.limitFor(app)
    var editing by rememberSaveable(app.name) { mutableStateOf(false) }
    Column(Modifier.padding(start = 72.dp, end = 16.dp, bottom = 8.dp)) {
        Text(
            text = stringResource(R.string.limits_settings_app_limit_title, app.displayName) + ": " +
                if (limit == 0) {
                    stringResource(R.string.limits_settings_app_limit_none)
                } else {
                    stringResource(R.string.limits_settings_app_limit_value, limit)
                },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ChipRow(Modifier) {
            APP_LIMIT_OPTIONS.forEach { v ->
                FilterChip(
                    selected = limit == v,
                    onClick = { vm.setAppLimit(app, v) },
                    label = {
                        Text(
                            if (v == 0) {
                                stringResource(R.string.limits_settings_app_limit_none)
                            } else {
                                stringResource(R.string.limits_settings_app_limit_option, v)
                            },
                        )
                    },
                )
            }
            FilterChip(
                selected = limit !in APP_LIMIT_OPTIONS,
                onClick = { editing = true },
                label = { Text(stringResource(R.string.limits_settings_custom)) },
            )
        }
    }
    if (editing) {
        CustomLimitDialog(
            app = app,
            initial = limit,
            onSave = { v ->
                editing = false
                vm.setAppLimit(app, v)
            },
            onDismiss = { editing = false },
        )
    }
}

/** Time's-up screen switch, snooze length and break reminder; shown inside the limit group. */
@Composable
internal fun TimesUpSettings(s: AppSettings, vm: SettingsViewModel) {
    ListItem(
        colors = transparentListItem(),
        leadingContent = { RowIcon(Icons.Rounded.Block) },
        headlineContent = { Text(stringResource(R.string.limits_settings_enforce_title)) },
        supportingContent = { Text(stringResource(R.string.limits_settings_enforce_summary)) },
        trailingContent = {
            Switch(checked = s.enforceLimits, onCheckedChange = { vm.setEnforceLimits(it) })
        },
    )
    ListItem(
        colors = transparentListItem(),
        leadingContent = { RowIcon(Icons.Rounded.Snooze) },
        headlineContent = { Text(stringResource(R.string.limits_settings_snooze_title)) },
        supportingContent = { Text(stringResource(R.string.limits_settings_snooze_summary)) },
    )
    ChipRow(Modifier.padding(start = 72.dp, end = 16.dp, bottom = 8.dp)) {
        SNOOZE_OPTIONS.forEach { m ->
            FilterChip(
                selected = s.snoozeMinutes == m,
                enabled = s.enforceLimits,
                onClick = { vm.setSnoozeMinutes(m) },
                label = { Text(stringResource(R.string.limits_settings_snooze_option, m)) },
            )
        }
    }
    ListItem(
        colors = transparentListItem(),
        leadingContent = { RowIcon(Icons.Rounded.LocalCafe) },
        headlineContent = { Text(stringResource(R.string.limits_settings_break_title)) },
        supportingContent = { Text(stringResource(R.string.limits_settings_break_summary)) },
    )
    ChipRow(Modifier.padding(start = 72.dp, end = 16.dp, bottom = 8.dp)) {
        BREAK_OPTIONS.forEach { n ->
            FilterChip(
                selected = s.breakEvery == n,
                onClick = { vm.setBreakEvery(n) },
                label = {
                    Text(
                        if (n == 0) {
                            stringResource(R.string.limits_settings_break_off)
                        } else {
                            stringResource(R.string.limits_settings_break_option, n)
                        },
                    )
                },
            )
        }
    }
}

@Composable
private fun ChipRow(modifier: Modifier, content: @Composable () -> Unit) {
    Row(
        modifier = modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

@Composable
private fun CustomLimitDialog(app: TrackedApp, initial: Int, onSave: (Int) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(if (initial > 0) initial.toString() else "") }
    val value = text.toIntOrNull()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.limits_settings_custom_dialog_title, app.displayName)) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { new -> text = new.filter(Char::isDigit).take(CUSTOM_LIMIT_DIGITS) },
                label = { Text(stringResource(R.string.limits_settings_custom_hint)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
        },
        confirmButton = {
            TextButton(
                enabled = value != null,
                onClick = { onSave((value ?: 0).coerceIn(0, CUSTOM_LIMIT_MAX)) },
            ) { Text(stringResource(R.string.limits_settings_custom_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.limits_settings_custom_cancel)) }
        },
    )
}
