package com.reelcounter.app.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import com.reelcounter.app.service.AppWatcher
import com.reelcounter.app.ui.theme.ReelCounterTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            ReelCounterTheme {
                AppNav()
            }
        }
    }

    /** Cheap: starts or stops the "Only on in Instagram & YouTube" watcher (e.g. after setup). */
    override fun onResume() {
        super.onResume()
        lifecycleScope.launch { AppWatcher.sync(applicationContext) }
    }
}
