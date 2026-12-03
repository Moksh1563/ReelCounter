package com.reelcounter.app.ui.settings

import android.Manifest
import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPicture
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Summarize
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.reelcounter.app.R
import com.reelcounter.app.data.AppSettings
import com.reelcounter.app.data.OverlayMode
import com.reelcounter.app.data.TrackedApp
import com.reelcounter.app.service.ServiceStatus
import com.reelcounter.app.ui.components.ScreenHeader
import com.reelcounter.app.ui.formatHour
import com.reelcounter.app.ui.uiColor
import kotlin.math.roundToInt

private const val LIMIT_MAX = 500
private const val LIMIT_STEP = 10
private val MILESTONES = listOf(0, 10, 25, 50)

/** Settings tab. [onOpenDiagnostics] opens the diagnostics screen. */
@Composable
fun SettingsScreen(onOpenDiagnostics: () -> Unit = {}) {
    val context = LocalContext.current
    val vm: SettingsViewModel = viewModel(
        factory = SettingsViewModel.factory(context.applicationContext as Application),
    )
    val settings by vm.settings.collectAsStateWithLifecycle()
    val totalCount by vm.totalCount.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val running by ServiceStatus.running.collectAsStateWithLifecycle()

    var serviceEnabled by remember { mutableStateOf(ServiceStatus.isEnabled(context)) }
    var notificationsGranted by remember { mutableStateOf(hasNotificationPermission(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        serviceEnabled = ServiceStatus.isEnabled(context)
        notificationsGranted = hasNotificationPermission(context)
    }
    var askedForNotifications by rememberSaveable { mutableStateOf(false) }
    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        notificationsGranted = granted
        askedForNotifications = true
    }

    var confirmClear by remember { mutableStateOf(false) }
    val chooserTitle = stringResource(R.string.ui_settings_export_chooser)
    val exportFailed = stringResource(R.string.ui_settings_export_failed)
    val cleared = stringResource(R.string.ui_settings_cleared)
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.import(uri) { msg -> Toast.makeText(context, msg, Toast.LENGTH_LONG).show() }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "header") { ScreenHeader(title = stringResource(R.string.ui_settings_title)) }

        // ---- Permissions
        item(key = "permissions") {
            SettingsGroup(stringResource(R.string.ui_settings_group_permissions)) {
                val on = serviceEnabled || running
                ListItem(
                    colors = transparentListItem(),
                    leadingContent = { RowIcon(Icons.Rounded.AccessibilityNew) },
                    headlineContent = { Text(stringResource(R.string.ui_settings_accessibility)) },
                    supportingContent = {
                        Text(
                            stringResource(
                                if (on) R.string.ui_settings_accessibility_on else R.string.ui_settings_accessibility_off,
                            ),
                        )
                    },
                    trailingContent = {
                        if (on) {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        } else {
                            FilledTonalButton(onClick = { openAccessibility(context) }) {
                                Text(stringResource(R.string.ui_settings_enable))
                            }
                        }
                    },
                    modifier = Modifier.clickable { openAccessibility(context) },
                )
                PauseForPaymentsRow(serviceRunning = running)
                ListItem(
                    colors = transparentListItem(),
                    leadingContent = { RowIcon(Icons.Rounded.Notifications) },
                    headlineContent = { Text(stringResource(R.string.ui_settings_notifications)) },
                    supportingContent = {
                        Text(
                            stringResource(
                                if (notificationsGranted) {
                                    R.string.ui_settings_notifications_on
                                } else {
                                    R.string.ui_settings_notifications_off
                                },
                            ),
                        )
                    },
                    trailingContent = {
                        if (notificationsGranted) {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        } else {
                            FilledTonalButton(onClick = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !askedForNotifications) {
                                    notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    openNotificationSettings(context)
                                }
                            }) {
                                Text(stringResource(R.string.ui_settings_allow))
                            }
                        }
                    },
                )
            }
        }

        val s = settings
        if (s == null) {
            item(key = "loading") {
                Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
        } else {
            item(key = "limit") { LimitGroup(s, vm) }
            item(key = "apps") { AppsGroup(s, vm) }
            item(key = "overlay") { OverlayGroup(s, vm) }
            item(key = "alerts") { AlertsGroup(s, vm) }
        }

        // ---- Data
        item(key = "data") {
            SettingsGroup(stringResource(R.string.ui_settings_group_data)) {
                ListItem(
                    colors = transparentListItem(),
                    leadingContent = { RowIcon(Icons.Rounded.Share) },
                    headlineContent = { Text(stringResource(R.string.ui_settings_export)) },
                    supportingContent = { Text(stringResource(R.string.ui_settings_export_desc, totalCount)) },
                    trailingContent = {
                        if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    },
                    modifier = Modifier.clickable(enabled = !busy) {
                        vm.export { file ->
                            if (file == null) {
                                Toast.makeText(context, exportFailed, Toast.LENGTH_SHORT).show()
                            } else {
                                try {
                                    context.startActivity(CsvExporter.shareIntent(context, file, chooserTitle))
                                } catch (e: Exception) {
                                    Toast.makeText(context, exportFailed, Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    },
                )
                ListItem(
                    colors = transparentListItem(),
                    leadingContent = { RowIcon(Icons.Rounded.FileUpload) },
                    headlineContent = { Text(stringResource(R.string.import_settings_title)) },
                    supportingContent = { Text(stringResource(R.string.import_settings_desc)) },
                    modifier = Modifier.clickable(enabled = !busy) {
                        importLauncher.launch(arrayOf("text/csv", "text/comma-separated-values", "text/plain", "*/*"))
                    },
                )
                ListItem(
                    colors = transparentListItem(),
                    leadingContent = { RowIcon(Icons.Rounded.BugReport) },
                    headlineContent = { Text(stringResource(R.string.diagnostics_title)) },
                    supportingContent = { Text(stringResource(R.string.diagnostics_settings_row_desc)) },
                    modifier = Modifier.clickable(onClick = onOpenDiagnostics),
                )
                ListItem(
                    colors = transparentListItem(),
                    leadingContent = { RowIcon(Icons.Rounded.DeleteForever, MaterialTheme.colorScheme.error) },
                    headlineContent = {
                        Text(stringResource(R.string.ui_settings_clear), color = MaterialTheme.colorScheme.error)
                    },
                    supportingContent = { Text(stringResource(R.string.ui_settings_clear_desc)) },
                    modifier = Modifier.clickable(enabled = !busy) { confirmClear = true },
                )
            }
        }

        // ---- About
        item(key = "about") {
            SettingsGroup(stringResource(R.string.ui_settings_group_about)) {
                ListItem(
                    colors = transparentListItem(),
                    leadingContent = { RowIcon(Icons.Rounded.Lock) },
                    headlineContent = { Text(stringResource(R.string.ui_settings_privacy_title)) },
                    supportingContent = { Text(stringResource(R.string.ui_settings_privacy_body)) },
                )
                val version = remember(context) { appVersion(context) }
                Text(
                    text = stringResource(R.string.ui_settings_version, version),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                )
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            icon = { Icon(Icons.Rounded.DeleteForever, contentDescription = null) },
            title = { Text(stringResource(R.string.ui_settings_clear_confirm_title)) },
            text = { Text(stringResource(R.string.ui_settings_clear_confirm_body, totalCount)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    vm.clearAll { Toast.makeText(context, cleared, Toast.LENGTH_SHORT).show() }
                }) {
                    Text(stringResource(R.string.ui_settings_clear_confirm), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) {
                    Text(stringResource(R.string.ui_cancel))
                }
            },
        )
    }
}

// ---------------------------------------------------------------- Groups

/** One-tap pause for UPI / bank apps that refuse to run while any accessibility service is on. */
@Composable
private fun PauseForPaymentsRow(serviceRunning: Boolean) {
    if (!serviceRunning) return // nothing to pause
    val context = LocalContext.current
    val pausedMsg = stringResource(R.string.pause_done)
    ListItem(
        colors = transparentListItem(),
        leadingContent = { RowIcon(Icons.Rounded.Pause) },
        headlineContent = { Text(stringResource(R.string.pause_settings_title)) },
        supportingContent = { Text(stringResource(R.string.pause_settings_desc)) },
        trailingContent = {
            FilledTonalButton(onClick = {
                if (ServiceStatus.pauseTracking()) {
                    Toast.makeText(context, pausedMsg, Toast.LENGTH_LONG).show()
                }
            }) {
                Text(stringResource(R.string.pause_settings_button))
            }
        },
    )
}

@Composable
private fun LimitGroup(s: AppSettings, vm: SettingsViewModel) {
    SettingsGroup(stringResource(R.string.ui_settings_group_limit)) {
        // Local value while dragging; committed on release.
        var slider by remember(s.dailyLimit) {
            mutableFloatStateOf(s.dailyLimit.coerceIn(0, LIMIT_MAX).toFloat())
        }
        val shown = (slider / LIMIT_STEP).roundToInt() * LIMIT_STEP
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RowIcon(Icons.Rounded.Timer)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.ui_settings_daily_limit),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.ui_settings_daily_limit_desc),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = if (shown == 0) stringResource(R.string.ui_off) else shown.toString(),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Slider(
                value = slider,
                onValueChange = { slider = it },
                onValueChangeFinished = {
                    val v = (slider / LIMIT_STEP).roundToInt() * LIMIT_STEP
                    if (v != s.dailyLimit) vm.setDailyLimit(v)
                },
                valueRange = 0f..LIMIT_MAX.toFloat(),
                steps = LIMIT_MAX / LIMIT_STEP - 1,
            )
        }
        TimesUpSettings(s, vm)
    }
}

@Composable
private fun AppsGroup(s: AppSettings, vm: SettingsViewModel) {
    SettingsGroup(stringResource(R.string.ui_settings_group_apps)) {
        TrackedApp.entries.forEach { app ->
            val checked = app.name in s.enabledApps
            ListItem(
                colors = transparentListItem(),
                leadingContent = {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(app.uiColor().copy(alpha = 0.18f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier
                                .size(12.dp)
                                .clip(CircleShape)
                                .background(app.uiColor()),
                        )
                    }
                },
                headlineContent = { Text(app.displayName) },
                supportingContent = { Text(app.feedName) },
                trailingContent = {
                    Switch(checked = checked, onCheckedChange = { vm.setAppEnabled(app, it) })
                },
                modifier = Modifier.clickable { vm.setAppEnabled(app, !checked) },
            )
            if (checked) AppLimitRow(app, s, vm)
        }
    }
}

@Composable
private fun OverlayGroup(s: AppSettings, vm: SettingsViewModel) {
    SettingsGroup(stringResource(R.string.ui_settings_group_overlay)) {
        ListItem(
            colors = transparentListItem(),
            leadingContent = { RowIcon(Icons.Rounded.PictureInPicture) },
            headlineContent = { Text(stringResource(R.string.ui_settings_overlay)) },
            supportingContent = { Text(stringResource(R.string.ui_settings_overlay_desc)) },
        )
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 72.dp, end = 16.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(
                OverlayMode.OFF to R.string.ui_off,
                OverlayMode.IN_FEED to R.string.ui_settings_overlay_in_feed,
                OverlayMode.ALWAYS to R.string.ui_settings_overlay_always,
            ).forEach { (mode, label) ->
                FilterChip(
                    selected = s.overlayMode == mode,
                    onClick = { vm.setOverlayMode(mode) },
                    label = { Text(stringResource(label)) },
                )
            }
        }
    }
}

@Composable
private fun AlertsGroup(s: AppSettings, vm: SettingsViewModel) {
    SettingsGroup(stringResource(R.string.ui_settings_group_alerts)) {
        val limitOn = s.dailyLimit > 0
        ListItem(
            colors = transparentListItem(),
            leadingContent = { RowIcon(Icons.Rounded.NotificationsActive) },
            headlineContent = { Text(stringResource(R.string.ui_settings_limit_alert)) },
            supportingContent = {
                Text(
                    if (limitOn) {
                        stringResource(R.string.ui_settings_limit_alert_desc, s.dailyLimit)
                    } else {
                        stringResource(R.string.ui_settings_limit_alert_no_limit)
                    },
                )
            },
            trailingContent = {
                Switch(
                    checked = s.limitAlerts && limitOn,
                    enabled = limitOn,
                    onCheckedChange = { vm.setLimitAlerts(it) },
                )
            },
        )
        ListItem(
            colors = transparentListItem(),
            leadingContent = { RowIcon(Icons.Rounded.Summarize) },
            headlineContent = { Text(stringResource(R.string.ui_settings_daily_summary)) },
            supportingContent = { Text(stringResource(R.string.ui_settings_daily_summary_desc)) },
            trailingContent = {
                Switch(checked = s.dailySummary, onCheckedChange = { vm.setDailySummary(it) })
            },
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 72.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.ui_settings_summary_time),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            HourDropdown(
                hour = s.summaryHour,
                enabled = s.dailySummary,
                onSelect = { vm.setSummaryHour(it) },
            )
        }
        ListItem(
            colors = transparentListItem(),
            leadingContent = { RowIcon(Icons.Rounded.DateRange) },
            headlineContent = { Text(stringResource(R.string.ui_settings_weekly_report)) },
            supportingContent = { Text(stringResource(R.string.ui_settings_weekly_report_desc)) },
            trailingContent = {
                Switch(checked = s.weeklyReport, onCheckedChange = { vm.setWeeklyReport(it) })
            },
        )
        ListItem(
            colors = transparentListItem(),
            leadingContent = { RowIcon(Icons.Rounded.EmojiEvents) },
            headlineContent = { Text(stringResource(R.string.ui_settings_milestone)) },
            supportingContent = { Text(stringResource(R.string.ui_settings_milestone_desc)) },
        )
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 72.dp, end = 16.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MILESTONES.forEach { m ->
                FilterChip(
                    selected = s.milestoneEvery == m,
                    onClick = { vm.setMilestoneEvery(m) },
                    label = {
                        Text(if (m == 0) stringResource(R.string.ui_off) else stringResource(R.string.ui_settings_every_n, m))
                    },
                )
            }
        }
    }
}

@Composable
private fun HourDropdown(hour: Int, enabled: Boolean, onSelect: (Int) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { expanded = true }, enabled = enabled) {
            Text(formatHour(hour))
            Icon(Icons.Rounded.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            (0..23).forEach { h ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = formatHour(h),
                            color = if (h == hour) MaterialTheme.colorScheme.primary else Color.Unspecified,
                        )
                    },
                    onClick = {
                        expanded = false
                        if (h != hour) onSelect(h)
                    },
                )
            }
        }
    }
}

// ---------------------------------------------------------------- Building blocks

@Composable
internal fun SettingsGroup(title: String, content: @Composable () -> Unit) {
    Column {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 8.dp, top = 8.dp, bottom = 8.dp),
        )
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        ) {
            Column(Modifier.padding(vertical = 4.dp)) { content() }
        }
    }
}

@Composable
internal fun RowIcon(icon: ImageVector, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
}

@Composable
internal fun transparentListItem() = ListItemDefaults.colors(containerColor = Color.Transparent)

// ---------------------------------------------------------------- Helpers

private fun hasNotificationPermission(context: Context): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
    PackageManager.PERMISSION_GRANTED

private fun openAccessibility(context: Context) {
    startSafely(context, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
}

private fun openNotificationSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    startSafely(context, intent)
}

private fun startSafely(context: Context, intent: Intent) {
    try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: ActivityNotFoundException) {
        // Ignore: nothing to open on this device.
    }
}

private fun appVersion(context: Context): String = try {
    context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "1.0"
} catch (e: Exception) {
    "1.0"
}
