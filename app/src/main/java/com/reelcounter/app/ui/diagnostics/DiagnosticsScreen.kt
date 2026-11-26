package com.reelcounter.app.ui.diagnostics

import android.app.Application
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.util.Log
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.reelcounter.app.R
import com.reelcounter.app.data.TrackedApp
import com.reelcounter.app.service.DiagnosticsFormat
import com.reelcounter.app.service.DiagnosticsLog
import com.reelcounter.app.ui.components.SectionHeader
import java.io.File
import java.time.ZoneId

private const val TAG = "DiagnosticsScreen"

private val HOW_TO_STEPS = listOf(
    R.string.diagnostics_howto_1,
    R.string.diagnostics_howto_2,
    R.string.diagnostics_howto_3,
    R.string.diagnostics_howto_4,
    R.string.diagnostics_howto_5,
    R.string.diagnostics_howto_6,
)

/** Lets the user check detection on their phone and share a structure-only debug log. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagnosticsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val vm: DiagnosticsViewModel = viewModel(
        factory = DiagnosticsViewModel.factory(context.applicationContext as Application)
    )
    val recording by vm.recording.collectAsStateWithLifecycle()
    val entries by vm.entries.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    val running by vm.serviceRunning.collectAsStateWithLifecycle()
    val liveFeed by vm.liveFeed.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()

    val chooserTitle = stringResource(R.string.diagnostics_share_chooser)
    val subject = stringResource(R.string.diagnostics_share_subject)
    val shareFailed = stringResource(R.string.diagnostics_share_failed)
    val cleared = stringResource(R.string.diagnostics_cleared)
    val newestFirst = entries.asReversed()
    val zone = ZoneId.systemDefault()

    // The app's outer Scaffold already pads for system bars, so this one adds no insets.
    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.diagnostics_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.diagnostics_back),
                        )
                    }
                },
                windowInsets = WindowInsets(0, 0, 0, 0),
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "about") { AboutCard() }
            item(key = "record") { RecordCard(recording, vm::setRecording) }
            item(key = "status") {
                StatusCard(status = status, running = running || status.serviceRunning, liveFeed = liveFeed)
            }
            item(key = "howto") { HowToCard() }
            item(key = "actions") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(
                        onClick = {
                            vm.export { file ->
                                if (file == null || !share(context, file, chooserTitle, subject)) {
                                    Toast.makeText(context, shareFailed, Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                        enabled = !busy,
                        modifier = Modifier.weight(1f),
                    ) {
                        if (busy) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.diagnostics_share))
                    }
                    OutlinedButton(
                        onClick = {
                            vm.clear()
                            Toast.makeText(context, cleared, Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.diagnostics_clear))
                    }
                }
            }
            item(key = "entries-header") {
                SectionHeader(stringResource(R.string.diagnostics_entries_title, entries.size))
            }
            if (newestFirst.isEmpty()) {
                item(key = "entries-empty") {
                    Text(
                        text = stringResource(R.string.diagnostics_entries_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                itemsIndexed(newestFirst, key = { index, e -> "${e.time}-$index" }) { _, entry ->
                    EntryRow(entry, zone)
                }
            }
        }
    }
}

@Composable
private fun DiagnosticsCard(content: @Composable () -> Unit) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            content()
        }
    }
}

@Composable
private fun AboutCard() {
    DiagnosticsCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Shield, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Text(
                text = stringResource(R.string.diagnostics_about_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        Text(
            text = stringResource(R.string.diagnostics_about_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun RecordCard(recording: Boolean, onChange: (Boolean) -> Unit) {
    DiagnosticsCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.diagnostics_record),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.diagnostics_record_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(12.dp))
            Switch(checked = recording, onCheckedChange = onChange)
        }
    }
}

@Composable
private fun StatusCard(status: DiagnosticsLog.LiveStatus, running: Boolean, liveFeed: TrackedApp?) {
    DiagnosticsCard {
        Text(
            text = stringResource(R.string.diagnostics_status_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        StatusRow(
            stringResource(R.string.diagnostics_status_service),
            stringResource(if (running) R.string.diagnostics_status_running else R.string.diagnostics_status_stopped),
        )
        StatusRow(
            stringResource(R.string.diagnostics_status_feed),
            if (liveFeed == null) {
                stringResource(R.string.diagnostics_status_none)
            } else {
                stringResource(R.string.diagnostics_feed_value, liveFeed.displayName, liveFeed.feedName)
            },
        )
        StatusRow(stringResource(R.string.diagnostics_status_front), status.frontApp ?: "-")
        StatusRow(stringResource(R.string.diagnostics_status_state), status.feedState)
        StatusRow(stringResource(R.string.diagnostics_status_landing), status.lastLanding)
        StatusRow(stringResource(R.string.diagnostics_status_fingerprint), status.lastFingerprint)
        StatusRow(stringResource(R.string.diagnostics_status_today), status.countedToday.toString())
    }
}

@Composable
private fun StatusRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun HowToCard() {
    DiagnosticsCard {
        Text(
            text = stringResource(R.string.diagnostics_howto_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        HOW_TO_STEPS.forEachIndexed { index, res ->
            Text(
                text = stringResource(R.string.diagnostics_howto_step, index + 1, stringResource(res)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun EntryRow(entry: DiagnosticsLog.Entry, zone: ZoneId) {
    Text(
        text = "${DiagnosticsFormat.shortTime(entry.time, zone)} [${entry.category}] ${entry.message}",
        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 11.sp),
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.fillMaxWidth(),
    )
}

/** Starts a share chooser for [file]; false when no activity could be started. */
private fun share(context: Context, file: File, chooserTitle: String, subject: String): Boolean = try {
    val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, subject)
        clipData = ClipData.newRawUri(file.name, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(
        Intent.createChooser(send, chooserTitle).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    )
    true
} catch (e: Exception) {
    Log.w(TAG, "Sharing diagnostics log failed", e)
    false
}
