package com.reelcounter.app.ui.reports

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.reelcounter.app.data.AppCount
import com.reelcounter.app.data.AppSettings
import com.reelcounter.app.data.DayAppCount
import com.reelcounter.app.data.DayCount
import com.reelcounter.app.data.DayDuration
import com.reelcounter.app.data.Days
import com.reelcounter.app.data.HourCount
import com.reelcounter.app.data.ReelRepository
import com.reelcounter.app.data.TrackedApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn

enum class ReportRange(val days: Int) {
    WEEK(7),
    MONTH(30),
    QUARTER(90),
}

data class ReportsUiState(
    val range: ReportRange = ReportRange.WEEK,
    val loading: Boolean = true,
    /** Every day in the range, oldest first. */
    val days: List<String> = emptyList(),
    /** Total reels per entry of [days]. */
    val dailyTotals: List<Int> = emptyList(),
    /** Per-app reels per entry of [days]. */
    val dailyPerApp: List<Map<TrackedApp, Int>> = emptyList(),
    /** Per-app reels over the whole range, most first. */
    val perApp: List<Pair<TrackedApp, Int>> = emptyList(),
    /** 24 entries, reels per hour of day over the whole range. */
    val hourly: List<Int> = List(24) { 0 },
    val totalCount: Int = 0,
    val totalDurationMs: Long = 0L,
    val previousTotal: Int = 0,
    val dailyLimit: Int = 0,
    val insights: List<Insight> = emptyList(),
)

private data class RangeRows(
    val dailyPerApp: List<DayAppCount>,
    val perApp: List<AppCount>,
    val hourly: List<HourCount>,
    val durations: List<DayDuration>,
)

class ReportsViewModel(private val repo: ReelRepository) : ViewModel() {

    private val range = MutableStateFlow(ReportRange.WEEK)
    val selectedRange: StateFlow<ReportRange> = range.asStateFlow()

    fun select(r: ReportRange) {
        range.value = r
    }

    /** Emits the current day key, re-checking every minute so the window rolls over at midnight. */
    private val todayTicker = flow {
        while (true) {
            emit(Days.today())
            delay(60_000)
        }
    }.distinctUntilChanged()

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<ReportsUiState> = combine(range, todayTicker) { r, today -> r to today }
        .flatMapLatest { (r, today) ->
            val (from, to) = Days.lastNDays(r.days)
            val fromDate = Days.parse(from)
            val prevTo = Days.keyOf(fromDate.minusDays(1))
            val prevFrom = Days.keyOf(fromDate.minusDays(r.days.toLong()))
            val rows = combine(
                repo.dailyPerApp(from, to),
                repo.perAppForRange(from, to),
                repo.hourlyForRange(from, to),
                repo.dailyDurations(from, to),
            ) { a, b, c, d -> RangeRows(a, b, c, d) }
            combine(
                rows,
                repo.dailyCounts(prevFrom, prevTo),
                repo.allDays(),
                repo.settings.settings,
            ) { raw, prev, all, settings -> build(r, from, to, today, raw, prev, all, settings) }
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ReportsUiState())

    private fun build(
        r: ReportRange,
        from: String,
        to: String,
        today: String,
        raw: RangeRows,
        prev: List<DayCount>,
        all: List<DayCount>,
        settings: AppSettings,
    ): ReportsUiState {
        val days = Days.range(from, to)
        val perDay = HashMap<String, MutableMap<TrackedApp, Int>>()
        for (row in raw.dailyPerApp) {
            val app = TrackedApp.fromName(row.app) ?: continue
            perDay.getOrPut(row.day) { mutableMapOf() }[app] = row.count
        }
        val dailyPerApp: List<Map<TrackedApp, Int>> = days.map { perDay[it] ?: emptyMap() }
        val totals = dailyPerApp.map { it.values.sum() }

        val perApp = raw.perApp.mapNotNull { row ->
            TrackedApp.fromName(row.app)?.let { it to row.count }
        }
        val hourlyArr = IntArray(24)
        for (h in raw.hourly) if (h.hour in 0..23) hourlyArr[h.hour] += h.count
        val hourly = hourlyArr.toList()

        val totalDuration = raw.durations.sumOf { it.durationMs }
        val previousTotal = prev.sumOf { it.count }
        val limit = settings.dailyLimit

        val insights = Insights.compute(
            InsightInput(
                days = days,
                totals = totals,
                today = today,
                dailyLimit = limit,
                previousTotal = previousTotal,
                perApp = perApp,
                hourly = hourly,
                totalDurationMs = totalDuration,
                allDayCounts = all.associate { it.day to it.count },
            )
        )

        return ReportsUiState(
            range = r,
            loading = false,
            days = days,
            dailyTotals = totals,
            dailyPerApp = dailyPerApp,
            perApp = perApp,
            hourly = hourly,
            totalCount = totals.sum(),
            totalDurationMs = totalDuration,
            previousTotal = previousTotal,
            dailyLimit = limit,
            insights = insights,
        )
    }

    companion object {
        fun factory(repo: ReelRepository): ViewModelProvider.Factory = viewModelFactory {
            initializer { ReportsViewModel(repo) }
        }
    }
}
