package com.reelcounter.app.ui.today

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.reelcounter.app.data.AppCount
import com.reelcounter.app.data.AppDuration
import com.reelcounter.app.data.Days
import com.reelcounter.app.data.HourCount
import com.reelcounter.app.data.ReelRepository
import com.reelcounter.app.data.TrackedApp
import com.reelcounter.app.ui.components.AppRow
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn

data class TodayUiState(
    val loading: Boolean = true,
    val day: String = Days.today(),
    val count: Int = 0,
    val durationMs: Long = 0L,
    val sessions: Int = 0,
    val firstViewAt: Long? = null,
    val lastViewAt: Long? = null,
    val rows: List<AppRow> = emptyList(),
    /** 24 entries, index = hour of day. */
    val hourly: List<Int> = List(24) { 0 },
    val yesterdayCount: Int = 0,
    /** Mean reels per day over the 7 days before [day]. */
    val weekAverage: Float = 0f,
    /** How many of those 7 days have any data. */
    val weekDaysWithData: Int = 0,
    /** 0 = no limit. */
    val dailyLimit: Int = 0,
) {
    /** Average seconds spent per reel, or null when unknown. */
    val avgSecondsPerReel: Long?
        get() = if (count > 0 && durationMs > 0L) durationMs / 1000L / count else null

    val peakHour: Int?
        get() {
            val max = hourly.maxOrNull() ?: 0
            return if (max > 0) hourly.indexOf(max) else null
        }
}

@OptIn(ExperimentalCoroutinesApi::class)
class TodayViewModel(private val repo: ReelRepository) : ViewModel() {

    /** Emits the current day key, re-checked every 30s so the screen rolls over at midnight. */
    private val dayTicker: Flow<String> = flow {
        while (true) {
            emit(Days.today())
            delay(30_000L)
        }
    }.distinctUntilChanged()

    val state: StateFlow<TodayUiState> = dayTicker
        .flatMapLatest { day -> observeDay(day) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), TodayUiState())

    private data class Core(
        val count: Int,
        val durationMs: Long,
        val sessions: Int,
        val first: Long?,
        val last: Long?,
    )

    private data class Breakdown(val rows: List<AppRow>, val hourly: List<Int>)

    private data class History(val yesterday: Int, val weekAverage: Float, val weekDaysWithData: Int)

    private fun observeDay(day: String): Flow<TodayUiState> {
        val date = Days.parse(day)
        val yesterday = Days.keyOf(date.minusDays(1))
        val weekFrom = Days.keyOf(date.minusDays(7))

        val core = combine(
            repo.countForDay(day),
            repo.durationForDay(day),
            repo.sessionCountForDay(day),
            repo.firstViewForDay(day),
            repo.lastViewForDay(day),
        ) { count, duration, sessions, first, last ->
            Core(count, duration, sessions, first, last)
        }

        val breakdown = combine(
            repo.perAppForDay(day),
            repo.durationPerAppForDay(day),
            repo.hourlyForDay(day),
        ) { counts, durations, hourly ->
            Breakdown(mergeRows(counts, durations), toHourly(hourly))
        }

        val history = combine(
            repo.countForDay(yesterday),
            repo.dailyCounts(weekFrom, yesterday),
        ) { y, week ->
            History(
                yesterday = y,
                weekAverage = week.sumOf { it.count } / 7f,
                weekDaysWithData = week.count { it.count > 0 },
            )
        }

        return combine(core, breakdown, history, repo.settings.settings) { c, b, h, s ->
            TodayUiState(
                loading = false,
                day = day,
                count = c.count,
                durationMs = c.durationMs,
                sessions = c.sessions,
                firstViewAt = c.first,
                lastViewAt = c.last,
                rows = b.rows,
                hourly = b.hourly,
                yesterdayCount = h.yesterday,
                weekAverage = h.weekAverage,
                weekDaysWithData = h.weekDaysWithData,
                dailyLimit = s.dailyLimit,
            )
        }
    }

    companion object {
        fun factory(repo: ReelRepository): ViewModelProvider.Factory = viewModelFactory {
            initializer { TodayViewModel(repo) }
        }

        internal fun mergeRows(counts: List<AppCount>, durations: List<AppDuration>): List<AppRow> {
            val countMap = counts.associate { it.app to it.count }
            val durMap = durations.associate { it.app to it.durationMs }
            return (countMap.keys + durMap.keys)
                .mapNotNull { name ->
                    val app = TrackedApp.fromName(name) ?: return@mapNotNull null
                    AppRow(app, countMap[name] ?: 0, durMap[name] ?: 0L)
                }
                .filter { it.count > 0 || it.durationMs > 0L }
                .sortedWith(compareByDescending<AppRow> { it.count }.thenByDescending { it.durationMs })
        }

        internal fun toHourly(rows: List<HourCount>): List<Int> {
            val out = IntArray(24)
            rows.forEach { if (it.hour in 0..23) out[it.hour] += it.count }
            return out.toList()
        }
    }
}
