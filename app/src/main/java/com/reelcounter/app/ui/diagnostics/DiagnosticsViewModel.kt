package com.reelcounter.app.ui.diagnostics

import android.app.Application
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.reelcounter.app.data.ReelRepository
import com.reelcounter.app.data.TrackedApp
import com.reelcounter.app.service.DiagnosticsLog
import com.reelcounter.app.service.ServiceStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** State and actions for [DiagnosticsScreen]. */
class DiagnosticsViewModel(private val app: Application) : ViewModel() {
    private val repo = ReelRepository.get(app)

    /** Mirrors AppSettings.diagnostics. */
    val recording: StateFlow<Boolean> = repo.settings.settings
        .map { it.diagnostics }
        .catch { e ->
            Log.w(TAG, "Reading diagnostics setting failed", e)
            emit(false)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), DiagnosticsLog.enabled)

    val entries: StateFlow<List<DiagnosticsLog.Entry>> = DiagnosticsLog.entries
    val status: StateFlow<DiagnosticsLog.LiveStatus> = DiagnosticsLog.status
    val serviceRunning: StateFlow<Boolean> = ServiceStatus.running
    val liveFeed: StateFlow<TrackedApp?> = ServiceStatus.liveFeed

    private val _busy = MutableStateFlow(false)

    /** True while an export is being written. */
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    /** Saves the setting and applies it to the log at once (the app's collector applies it too). */
    fun setRecording(on: Boolean) {
        viewModelScope.launch {
            try {
                repo.settings.setDiagnostics(on)
                if (on) {
                    DiagnosticsLog.enabled = true
                    DiagnosticsLog.log(DiagnosticsLog.SERVICE, "Recording started")
                } else {
                    DiagnosticsLog.log(DiagnosticsLog.SERVICE, "Recording stopped")
                    DiagnosticsLog.enabled = false
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Saving diagnostics setting failed", e)
            }
        }
    }

    /** Writes the export file; [onDone] receives it, or null on failure. Runs on the main thread. */
    fun export(onDone: (File?) -> Unit) {
        if (_busy.value) return
        _busy.value = true
        viewModelScope.launch {
            val file = try {
                val enabledApps = try {
                    repo.settings.settings.first().enabledApps
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Reading enabled apps failed", e)
                    emptySet()
                }
                withContext(Dispatchers.IO) { DiagnosticsLog.exportFile(app, enabledApps) }
            } catch (e: CancellationException) {
                _busy.value = false
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Diagnostics export failed", e)
                null
            }
            _busy.value = false
            onDone(file)
        }
    }

    fun clear() {
        DiagnosticsLog.clear()
    }

    companion object {
        private const val TAG = "DiagnosticsViewModel"

        fun factory(app: Application): ViewModelProvider.Factory = viewModelFactory {
            initializer { DiagnosticsViewModel(app) }
        }
    }
}
