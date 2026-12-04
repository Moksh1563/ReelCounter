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
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reelcounter.app.R
import com.reelcounter.app.data.AppSettings
import com.reelcounter.app.service.PaymentPauser
import com.reelcounter.app.service.WatcherState
import com.reelcounter.app.service.WatcherStatus

private const val TAG = "WatcherSettings"
private const val UI_PREFS = "watcher_ui"
private const val KEY_RESTART_TIP_SEEN = "restart_tip_seen"

/** The two adb-only permissions the watcher needs, read on every resume. */
private data class WatcherAbility(val canWrite: Boolean, val usageAccess: Boolean) {
    companion object {
        fun read(context: Context) = WatcherAbility(
            canWrite = PaymentPauser.canWriteSecureSettings(context),
            usageAccess = PaymentPauser.hasUsageAccess(context),
        )
    }
}

/**
 * "Only on in Instagram & YouTube": switch, status and (once) the Google Pay restart tip. Shown at
 * the top of the "Payment apps" group.
 */
@Composable
internal fun WatcherItem(s: AppSettings, vm: SettingsViewModel) {
    val context = LocalContext.current
    var ability by remember { mutableStateOf(WatcherAbility.read(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { ability = WatcherAbility.read(context) }
    val watcher by WatcherStatus.state.collectAsStateWithLifecycle()
    val on = s.onlyInTrackedApps

    ListItem(
        colors = transparentListItem(),
        leadingContent = { RowIcon(Icons.Rounded.Shield) },
        headlineContent = { Text(stringResource(R.string.watcher_title)) },
        supportingContent = {
            Column {
                Text(stringResource(R.string.watcher_desc))
                Text(stringResource(watcherStatusText(on, ability, watcher)))
            }
        },
        trailingContent = { Switch(checked = on, onCheckedChange = vm::setOnlyInTrackedApps) },
    )
    if (on && ability.canWrite && !ability.usageAccess) {
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.watcher_needs_usage),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f).padding(end = 12.dp),
            )
            FilledTonalButton(onClick = { openUsageAccessSettings(context) }) {
                Text(stringResource(R.string.watcher_usage_button))
            }
        }
    }
    if (on) RestartTipOnce(context)
}

private fun watcherStatusText(on: Boolean, ability: WatcherAbility, watcher: WatcherState): Int = when {
    !on -> R.string.watcher_off
    !ability.canWrite -> R.string.watcher_needs_setup
    !ability.usageAccess -> R.string.watcher_needs_usage
    watcher.running && !watcher.needsSetup -> R.string.watcher_running
    else -> R.string.watcher_starting
}

/** Google Pay keeps its block until the phone restarts; say so once, until "Got it". */
@Composable
private fun RestartTipOnce(context: Context) {
    val prefs = remember { context.applicationContext.getSharedPreferences(UI_PREFS, Context.MODE_PRIVATE) }
    var seen by remember { mutableStateOf(prefs.getBoolean(KEY_RESTART_TIP_SEEN, false)) }
    if (seen) return
    Column(modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp)) {
        Text(
            text = stringResource(R.string.watcher_restart_tip),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onClick = {
            prefs.edit { putBoolean(KEY_RESTART_TIP_SEEN, true) }
            seen = true
        }) {
            Text(stringResource(R.string.watcher_restart_ok))
        }
    }
}

internal fun openUsageAccessSettings(context: Context) {
    try {
        context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: ActivityNotFoundException) {
        Log.w(TAG, "No usage access settings screen", e)
    }
}
