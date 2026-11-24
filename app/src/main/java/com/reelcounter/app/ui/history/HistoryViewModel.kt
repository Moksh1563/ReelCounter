package com.reelcounter.app.ui.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.reelcounter.app.data.DayCount
import com.reelcounter.app.data.Days
import com.reelcounter.app.data.ReelRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import java.time.YearMonth
import java.time.format.DateTimeFormatter

data class HistoryMonth(
    /** yyyy-MM, unique. */
    val key: String,
    /** e.g. "November 2026". */
    val label: String,
    val total: Int,
    /** Newest first. */
    val days: List<DayCount>,
)

data class HistoryUiState(
    val loading: Boolean = true,
    val months: List<HistoryMonth> = emptyList(),
    val maxCount: Int = 0,
    val dailyLimit: Int = 0,
)

class HistoryViewModel(repo: ReelRepository) : ViewModel() {

    val state: StateFlow<HistoryUiState> =
        combine(repo.allDays(), repo.settings.settings) { days, settings ->
            val monthLabel = DateTimeFormatter.ofPattern("MMMM yyyy")
            val months = days
                .groupBy { YearMonth.from(Days.parse(it.day)) }
                .map { (ym, list) ->
                    HistoryMonth(
                        key = ym.toString(),
                        label = ym.format(monthLabel),
                        total = list.sumOf { it.count },
                        days = list,
                    )
                }
            HistoryUiState(
                loading = false,
                months = months,
                maxCount = days.maxOfOrNull { it.count } ?: 0,
                dailyLimit = settings.dailyLimit,
            )
        }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), HistoryUiState())

    companion object {
        fun factory(repo: ReelRepository): ViewModelProvider.Factory = viewModelFactory {
            initializer { HistoryViewModel(repo) }
        }
    }
}
