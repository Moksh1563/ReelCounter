package com.reelcounter.app.ui.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.reelcounter.app.data.ReelRepository
import com.reelcounter.app.data.TrackedApp
import com.reelcounter.app.ui.components.AppRow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class DayDetailUiState(
    val day: String,
    val loading: Boolean = true,
    val count: Int = 0,
    val durationMs: Long = 0L,
    val sessions: Int = 0,
    val firstViewMs: Long? = null,
    val lastViewMs: Long? = null,
    /** Per-app reels and watch time, most reels first. */
    val rows: List<AppRow> = emptyList(),
    /** 24 entries, reels per hour. */
    val hourly: List<Int> = List(24) { 0 },
    val dailyLimit: Int = 0,
)

private data class DayTotals(
    val count: Int,
    val durationMs: Long,
    val sessions: Int,
    val first: Long?,
    val last: Long?,
)

class DayDetailViewModel(repo: ReelRepository, val day: String) : ViewModel() {

    private val totals = combine(
        repo.countForDay(day),
        repo.durationForDay(day),
        repo.sessionCountForDay(day),
        repo.firstViewForDay(day),
        repo.lastViewForDay(day),
    ) { count, duration, sessions, first, last -> DayTotals(count, duration, sessions, first, last) }

    val state: StateFlow<DayDetailUiState> = combine(
        totals,
        repo.perAppForDay(day),
        repo.durationPerAppForDay(day),
        repo.hourlyForDay(day),
        repo.settings.settings,
    ) { t, perApp, perAppDuration, hourlyRows, settings ->
        val counts = perApp.mapNotNull { r -> TrackedApp.fromName(r.app)?.let { it to r.count } }.toMap()
        val durations = perAppDuration.mapNotNull { r -> TrackedApp.fromName(r.app)?.let { it to r.durationMs } }.toMap()
        val rows = (counts.keys + durations.keys)
            .map { app -> AppRow(app, counts[app] ?: 0, durations[app] ?: 0L) }
            .sortedWith(compareByDescending<AppRow> { it.count }.thenByDescending { it.durationMs })
        val hourly = IntArray(24)
        for (h in hourlyRows) if (h.hour in 0..23) hourly[h.hour] += h.count
        DayDetailUiState(
            day = day,
            loading = false,
            count = t.count,
            durationMs = t.durationMs,
            sessions = t.sessions,
            firstViewMs = t.first,
            lastViewMs = t.last,
            rows = rows,
            hourly = hourly.toList(),
            dailyLimit = settings.dailyLimit,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DayDetailUiState(day = day))

    companion object {
        fun factory(repo: ReelRepository, day: String): ViewModelProvider.Factory = viewModelFactory {
            initializer { DayDetailViewModel(repo, day) }
        }
    }
}
