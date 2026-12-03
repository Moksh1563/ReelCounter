package com.reelcounter.app.ui.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.util.Log
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.reelcounter.app.R
import com.reelcounter.app.data.AppSettings
import com.reelcounter.app.service.PaymentApps
import com.reelcounter.app.service.PaymentPauser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val TAG = "PaymentPauseSettings"

/** Snapshot of what the automatic pause can do on this phone right now. */
private data class PauseAbility(val canWrite: Boolean, val usageAccess: Boolean, val pausedNow: Boolean) {
    companion object {
        fun read(context: Context) = PauseAbility(
            canWrite = PaymentPauser.canWriteSecureSettings(context),
            usageAccess = PaymentPauser.hasUsageAccess(context),
            pausedNow = PaymentPauser.isPaused(context),
        )
    }
}

/**
 * "Automatic pause in payment apps": Reel Counter switches its accessibility service off while a
 * UPI / payment app is open (they refuse to run while one is on) and back on after.
 */
@Composable
internal fun AutoPauseGroup(s: AppSettings, vm: SettingsViewModel) {
    val context = LocalContext.current
    var ability by remember { mutableStateOf(PauseAbility.read(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { ability = PauseAbility.read(context) }
    val detected by produceState(initialValue = -1) {
        value = withContext(Dispatchers.IO) { PaymentApps.find(context.applicationContext).size }
    }
    SettingsGroup(stringResource(R.string.auto_pause_group)) {
        ListItem(
            colors = transparentListItem(),
            leadingContent = { RowIcon(Icons.Rounded.Pause) },
            headlineContent = { Text(stringResource(R.string.auto_pause_title)) },
            supportingContent = { AutoPauseStatus(s.autoPausePayments, ability, detected) },
            trailingContent = {
                Switch(checked = s.autoPausePayments, onCheckedChange = vm::setAutoPausePayments)
            },
        )
        if (s.autoPausePayments && ability.canWrite && !ability.usageAccess) {
            Row(
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.auto_pause_needs_usage),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f).padding(end = 12.dp),
                )
                FilledTonalButton(onClick = { openUsageAccess(context) }) {
                    Text(stringResource(R.string.auto_pause_usage_button))
                }
            }
        }
    }
}

@Composable
private fun AutoPauseStatus(enabled: Boolean, ability: PauseAbility, detected: Int) {
    Column {
        val status = when {
            !enabled -> R.string.auto_pause_off
            ability.canWrite -> R.string.auto_pause_on
            else -> R.string.auto_pause_setup
        }
        Text(stringResource(status))
        if (enabled && ability.pausedNow) Text(stringResource(R.string.auto_pause_paused_now))
        if (detected >= 0) Text(pluralStringResource(R.plurals.auto_pause_detected, detected, detected))
    }
}

private fun openUsageAccess(context: Context) {
    try {
        context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: ActivityNotFoundException) {
        Log.w(TAG, "No usage access settings screen", e)
    }
}
