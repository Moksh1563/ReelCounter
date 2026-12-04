package com.reelcounter.app.ui.disclosure

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reelcounter.app.R
import com.reelcounter.app.data.ReelRepository
import com.reelcounter.app.ui.today.openAppInfo
import java.io.IOException
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Asks before Accessibility settings open: [request] opens them at once once the user has agreed
 * to the disclosure, and shows the disclosure otherwise. Get one from [rememberAccessibilityConsent].
 */
@Stable
class AccessibilityConsentRequest internal constructor(
    private val consented: State<Boolean?>,
    private val onAsk: () -> Unit,
    private val context: Context,
) {
    fun request() {
        // Unknown (settings still loading) counts as "not agreed": ask rather than skip the disclosure.
        if (consented.value == true) openAccessibilitySettings(context) else onAsk()
    }
}

/**
 * Hosts the disclosure dialog in the calling screen. Agreeing saves the consent and then opens
 * Accessibility settings; "No thanks" only closes it. [askNow] shows it straight away (e.g. when
 * the Quick Settings tile sent the user here); [onAskNowHandled] is called when it closes.
 */
@Composable
fun rememberAccessibilityConsent(askNow: Boolean = false, onAskNowHandled: () -> Unit = {}): AccessibilityConsentRequest {
    val context = LocalContext.current
    val repo = remember { ReelRepository.get(context.applicationContext) }
    val consentFlow = remember(repo) { repo.settings.settings.map<_, Boolean?> { it.accessibilityConsent } }
    val consented = consentFlow.collectAsStateWithLifecycle(initialValue = null)
    var showing by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    if (showing || askNow) {
        val close = {
            showing = false
            if (askNow) onAskNowHandled()
        }
        AccessibilityDisclosureDialog(
            onAgree = {
                close()
                scope.launch {
                    try {
                        repo.settings.setAccessibilityConsent(true)
                    } catch (e: IOException) {
                        // Not saved: the disclosure shows again next time, which is the safe side.
                        Log.w(TAG, "Saving consent failed", e)
                    }
                    openAccessibilitySettings(context)
                }
            },
            onDecline = close,
        )
    }
    return remember(consented, context) { AccessibilityConsentRequest(consented, { showing = true }, context) }
}

/** Full-screen prominent disclosure with an explicit "Agree" and a "No thanks". */
@Composable
fun AccessibilityDisclosureDialog(onAgree: () -> Unit, onDecline: () -> Unit) {
    Dialog(
        onDismissRequest = onDecline,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false),
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
                DisclosureBody(Modifier.weight(1f))
                HorizontalDivider()
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedButton(onClick = onDecline, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.disclosure_decline))
                    }
                    Button(onClick = onAgree, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.disclosure_agree))
                    }
                }
            }
        }
    }
}

@Composable
private fun DisclosureBody(modifier: Modifier) {
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Rounded.AccessibilityNew,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(32.dp),
            )
            Spacer(Modifier.width(12.dp))
            Text(stringResource(R.string.disclosure_title), style = MaterialTheme.typography.headlineSmall)
        }
        BodyText(stringResource(R.string.disclosure_intro))
        Heading(stringResource(R.string.disclosure_access_heading))
        Bullet(stringResource(R.string.disclosure_access_screens))
        Bullet(stringResource(R.string.disclosure_access_text))
        Bullet(stringResource(R.string.disclosure_access_packages))
        Bullet(stringResource(R.string.disclosure_access_overlay))
        Bullet(stringResource(R.string.disclosure_other_apps))
        Heading(stringResource(R.string.disclosure_why_heading))
        BodyText(stringResource(R.string.disclosure_why_body))
        Heading(stringResource(R.string.disclosure_sharing_heading))
        BodyText(stringResource(R.string.disclosure_sharing_body))
        Text(
            text = stringResource(R.string.disclosure_not_a11y_tool),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
        )
        BodyText(stringResource(R.string.disclosure_how))
    }
}

@Composable
private fun Heading(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun BodyText(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun Bullet(text: String) {
    Row {
        Text("•", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(end = 8.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

/** Opens Accessibility settings (App info if there is no such screen). Only after consent. */
internal fun openAccessibilitySettings(context: Context) {
    val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        Log.w(TAG, "No accessibility settings screen; opening App info", e)
        openAppInfo(context)
    }
}

private const val TAG = "Disclosure"
