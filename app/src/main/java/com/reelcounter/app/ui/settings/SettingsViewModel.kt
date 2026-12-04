package com.reelcounter.app.ui.settings

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.reelcounter.app.R
import com.reelcounter.app.data.AppSettings
import com.reelcounter.app.data.ReelRepository
import com.reelcounter.app.data.TrackedApp
import com.reelcounter.app.dist.DistFeatures
import com.reelcounter.app.notify.SummaryScheduler
import com.reelcounter.app.notify.WeeklyScheduler
import com.reelcounter.app.widget.ReelWidget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

class SettingsViewModel(private val app: Application) : ViewModel() {
    private val repo = ReelRepository.get(app)

    /** null until DataStore has loaded once. */
    val settings: StateFlow<AppSettings?> = repo.settings.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), null)

    val totalCount: StateFlow<Int> = repo.totalCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), 0)

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    fun setDailyLimit(value: Int) {
        viewModelScope.launch {
            repo.settings.setDailyLimit(value)
            ReelWidget.refresh(app)
        }
    }

    fun setAppEnabled(trackedApp: TrackedApp, enabled: Boolean) {
        viewModelScope.launch { repo.settings.setAppEnabled(trackedApp, enabled) }
    }

    fun setLimitAlerts(enabled: Boolean) {
        viewModelScope.launch { repo.settings.setLimitAlerts(enabled) }
    }

    fun setDailySummary(enabled: Boolean) {
        viewModelScope.launch {
            repo.settings.setDailySummary(enabled)
            SummaryScheduler.reschedule(app)
        }
    }

    fun setSummaryHour(hour: Int) {
        viewModelScope.launch {
            repo.settings.setSummaryHour(hour)
            SummaryScheduler.reschedule(app)
        }
    }

    fun setMilestoneEvery(every: Int) {
        viewModelScope.launch { repo.settings.setMilestoneEvery(every) }
    }

    /** Per-app daily limit; 0 removes it. */
    fun setAppLimit(trackedApp: TrackedApp, limit: Int) {
        viewModelScope.launch { repo.settings.setAppLimit(trackedApp, limit) }
    }

    /** Turns the full-screen time's-up cover on or off; the running service reacts to the change. */
    fun setEnforceLimits(enabled: Boolean) {
        viewModelScope.launch { repo.settings.setEnforceLimits(enabled) }
    }

    /** Minutes granted by the time's-up screen's snooze button. */
    fun setSnoozeMinutes(minutes: Int) {
        viewModelScope.launch { repo.settings.setSnoozeMinutes(minutes) }
    }

    /** Suggest a break after this many reels in a row; 0 turns it off. */
    fun setBreakEvery(every: Int) {
        viewModelScope.launch { repo.settings.setBreakEvery(every) }
    }

    fun setAutoPausePayments(enabled: Boolean) {
        viewModelScope.launch { repo.settings.setAutoPausePayments(enabled) }
    }

    /** "Only on in Instagram & YouTube": starts or stops the watcher to match. */
    fun setOnlyInTrackedApps(enabled: Boolean) {
        viewModelScope.launch {
            repo.settings.setOnlyInTrackedApps(enabled)
            DistFeatures.syncWatcher(app)
        }
    }

    fun setWeeklyReport(enabled: Boolean) {
        viewModelScope.launch {
            repo.settings.setWeeklyReport(enabled)
            WeeklyScheduler.reschedule(app)
        }
    }

    /** One of [com.reelcounter.app.data.OverlayMode]; the running service reacts to the change. */
    fun setOverlayMode(mode: Int) {
        viewModelScope.launch { repo.settings.setOverlayMode(mode) }
    }

    /** Exports to CSV; [onDone] receives the file, or null on failure. */
    fun export(onDone: (File?) -> Unit) {
        if (_busy.value) return
        viewModelScope.launch {
            _busy.value = true
            val file = try {
                CsvExporter.export(app)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Export failed", e)
                null
            }
            _busy.value = false
            onDone(file)
        }
    }

    /** Imports a CSV export; [onDone] receives a user-facing message. */
    fun import(uri: Uri, onDone: (String) -> Unit) {
        if (_busy.value) return
        viewModelScope.launch {
            _busy.value = true
            val message = try {
                val result = CsvImporter.import(app, uri)
                ReelWidget.refresh(app)
                CsvImporter.summary(app, result)
            } catch (e: CancellationException) {
                throw e
            } catch (e: IllegalArgumentException) {
                Log.w(TAG, "Import rejected: not an export", e)
                app.getString(R.string.import_not_export)
            } catch (e: Exception) {
                Log.w(TAG, "Import failed", e)
                app.getString(R.string.import_failed)
            } finally {
                _busy.value = false
            }
            onDone(message)
        }
    }

    fun clearAll(onDone: () -> Unit) {
        viewModelScope.launch {
            _busy.value = true
            repo.clearAll()
            ReelWidget.refresh(app)
            _busy.value = false
            onDone()
        }
    }

    companion object {
        private const val TAG = "SettingsViewModel"

        fun factory(app: Application): ViewModelProvider.Factory = viewModelFactory {
            initializer { SettingsViewModel(app) }
        }
    }
}
