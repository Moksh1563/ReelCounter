package com.reelcounter.app.ui.goals

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.reelcounter.app.data.Days
import com.reelcounter.app.data.ReelRepository
import com.reelcounter.app.data.StreakSummary
import com.reelcounter.app.data.Streaks
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn

/**
 * State for [GoalsCard].
 *
 * @property hasData false until at least one day has been counted.
 * @property lastSevenKeys day keys for [StreakSummary.lastSevenDays], oldest first.
 * @property dailyLimit 0 means no limit ("under" = no reels).
 */
data class GoalsUiState(
    val loading: Boolean = true,
    val hasData: Boolean = false,
    val summary: StreakSummary = StreakSummary.EMPTY,
    val lastSevenKeys: List<String> = emptyList(),
    val dailyLimit: Int = 0,
)

/** Derives streaks and badges from all recorded days and the daily limit. */
class GoalsViewModel(private val repo: ReelRepository) : ViewModel() {

    /** Current day key, re-checked every 30s so streaks roll over at midnight. */
    private val dayTicker: Flow<String> = flow {
        while (true) {
            emit(Days.today())
            delay(TICK_MS)
        }
    }.distinctUntilChanged()

    val state: StateFlow<GoalsUiState> = combine(
        repo.allDays(),
        repo.settings.settings,
        dayTicker,
    ) { days, settings, today ->
        val date = Days.parse(today)
        GoalsUiState(
            loading = false,
            hasData = days.isNotEmpty(),
            summary = Streaks.summarize(days, settings.dailyLimit, today),
            lastSevenKeys = Days.range(Days.keyOf(date.minusDays(6)), today),
            dailyLimit = settings.dailyLimit.coerceAtLeast(0),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), GoalsUiState())

    companion object {
        private const val TICK_MS = 30_000L

        fun factory(repo: ReelRepository): ViewModelProvider.Factory = viewModelFactory {
            initializer { GoalsViewModel(repo) }
        }
    }
}
