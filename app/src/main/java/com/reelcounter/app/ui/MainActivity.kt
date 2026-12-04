package com.reelcounter.app.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.reelcounter.app.dist.DistFeatures
import com.reelcounter.app.ui.disclosure.rememberAccessibilityConsent
import com.reelcounter.app.ui.theme.ReelCounterTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    /** Opened by the Quick Settings tile to show the accessibility disclosure first. */
    private var askConsent by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) askConsent = intent.wantsDisclosure()
        setContent {
            ReelCounterTheme {
                AppNav()
                rememberAccessibilityConsent(askNow = askConsent, onAskNowHandled = { askConsent = false })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.wantsDisclosure()) askConsent = true
    }

    /** Cheap: starts or stops the "Only on in Instagram & YouTube" watcher (sideload build). */
    override fun onResume() {
        super.onResume()
        lifecycleScope.launch { DistFeatures.syncWatcher(applicationContext) }
    }

    private fun Intent.wantsDisclosure() = getBooleanExtra(EXTRA_DISCLOSURE, false)

    companion object {
        private const val EXTRA_DISCLOSURE = "com.reelcounter.app.extra.DISCLOSURE"

        /** Opens the app and shows the accessibility disclosure (Agree opens Accessibility settings). */
        fun disclosureIntent(context: Context): Intent = Intent(context, MainActivity::class.java)
            .putExtra(EXTRA_DISCLOSURE, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
}
